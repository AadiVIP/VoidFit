package com.voidstack.fitness.healthconnect

import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.data.HealthConnectSettings
import com.voidstack.fitness.data.SettingsPreferences
import com.voidstack.fitness.database.dao.DiaryDao
import com.voidstack.fitness.database.dao.ProfileDao
import com.voidstack.fitness.database.dao.SyncMetadataDao
import com.voidstack.fitness.database.dao.TrackingDao
import com.voidstack.fitness.database.entity.ExerciseLogEntity
import com.voidstack.fitness.database.entity.WeightLogEntity
import com.voidstack.fitness.database.mapper.ExerciseLogModel
import com.voidstack.fitness.database.mapper.ExerciseMapper
import com.voidstack.fitness.database.mapper.UserSettingsMapper
import com.voidstack.fitness.domain.calc.EnergyCalculator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import java.time.Instant
import java.time.ZoneId

data class HealthConnectSyncReport(
    val atMillis: Long,
    val sdkStatus: HealthConnectSdkStatus,
    val enabled: Boolean,
    val pushedNutrition: Int = 0,
    val pushedWater: Int = 0,
    val pushedBody: Int = 0,
    val importedWorkouts: Int = 0,
    val importedStepDays: Int = 0,
    val importedWeights: Int = 0,
    val deletions: Int = 0,
    val ignoredSelf: Int = 0,
    val ignoredOverlap: Int = 0,
    val errors: List<String> = emptyList(),
    val skippedReason: String? = null,
) {
    val pushed: Int get() = pushedNutrition + pushedWater + pushedBody
    val imported: Int get() = importedWorkouts + importedStepDays + importedWeights
    val didAnything: Boolean get() = pushed > 0 || imported > 0 || deletions > 0
}

/**
 * The bidirectional sync brain.
 *
 * Writes are deterministic: a local row always maps to the same
 * `clientRecordId`, so re-running a push after a crash updates the same Health
 * Connect record instead of duplicating it. Reads are deduplicated by external
 * record id and by time overlap, and delta tokens are persisted per group with a
 * bounded-lookback recovery path.
 */
class HealthConnectSyncManager(
    private val gateway: HealthConnectGateway,
    private val preferences: SettingsPreferences,
    private val diaryDao: DiaryDao,
    private val trackingDao: TrackingDao,
    private val profileDao: ProfileDao,
    private val syncMetadataDao: SyncMetadataDao,
    private val clock: AppClock,
    private val selfPackage: String,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {

    private val mutex = Mutex()

    suspend fun sdkStatus(): HealthConnectSdkStatus =
        runCatching { gateway.sdkStatus() }.getOrDefault(HealthConnectSdkStatus.UNAVAILABLE)

    suspend fun grantedPermissions(): Set<String> =
        runCatching { gateway.grantedPermissions() }.getOrDefault(emptySet())

    suspend fun settings(): HealthConnectSettings = preferences.preferences.first().healthConnect

    /** Full foreground sync: push local rows, then pull external changes. */
    suspend fun syncNow(background: Boolean = false): HealthConnectSyncReport = mutex.withLock {
        val now = clock.nowMillis()
        val settings = settings()
        val sdk = sdkStatus()
        if (!settings.enabled) {
            return@withLock HealthConnectSyncReport(
                atMillis = now,
                sdkStatus = sdk,
                enabled = false,
                skippedReason = "Health Connect sync is off.",
            )
        }
        if (sdk != HealthConnectSdkStatus.AVAILABLE) {
            return@withLock HealthConnectSyncReport(
                atMillis = now,
                sdkStatus = sdk,
                enabled = true,
                skippedReason = unavailableMessage(sdk),
            )
        }
        val granted = grantedPermissions()
        val errors = mutableListOf<String>()
        if (granted.isEmpty()) {
            errors += "No Health Connect permissions are granted yet."
        }
        val push = pushInternal(settings, granted, errors, now)
        val pull = if (background && HealthConnectPermissions.BACKGROUND_READ !in granted) {
            PullCounts(
                skippedReason = "Background read permission is not granted; " +
                    "sync continues when the app is open.",
            )
        } else {
            pullInternal(settings, granted, errors, now)
        }
        val report = HealthConnectSyncReport(
            atMillis = now,
            sdkStatus = sdk,
            enabled = true,
            pushedNutrition = push.nutrition,
            pushedWater = push.water,
            pushedBody = push.body,
            importedWorkouts = pull.workouts,
            importedStepDays = pull.stepDays,
            importedWeights = pull.weights,
            deletions = pull.deletions,
            ignoredSelf = pull.ignoredSelf,
            ignoredOverlap = pull.ignoredOverlap,
            errors = errors + pull.skippedReason?.let { listOf(it) }.orEmpty(),
            skippedReason = pull.skippedReason,
        )
        store(report, errors.firstOrNull())
        report
    }

    /** Write-only pass used by the non-blocking local-write hook. */
    suspend fun pushOnly(): HealthConnectSyncReport = mutex.withLock {
        val now = clock.nowMillis()
        val settings = settings()
        val sdk = sdkStatus()
        if (!settings.enabled || sdk != HealthConnectSdkStatus.AVAILABLE) {
            return@withLock HealthConnectSyncReport(
                atMillis = now,
                sdkStatus = sdk,
                enabled = settings.enabled,
                skippedReason = if (!settings.enabled) "Sync is off." else unavailableMessage(sdk),
            )
        }
        val granted = grantedPermissions()
        val errors = mutableListOf<String>()
        val push = pushInternal(settings, granted, errors, now)
        val report = HealthConnectSyncReport(
            atMillis = now,
            sdkStatus = sdk,
            enabled = true,
            pushedNutrition = push.nutrition,
            pushedWater = push.water,
            pushedBody = push.body,
            errors = errors,
        )
        store(report, errors.firstOrNull())
        report
    }

    /**
     * Propagates a local delete to Health Connect.
     *
     * Called after the Room row is already gone, so this can only ever be a
     * best-effort remote cleanup; it must never throw back into the local write.
     */
    suspend fun deleteLocal(kind: HealthConnectRecordKind, clientRecordIds: List<String>): Boolean {
        if (clientRecordIds.isEmpty()) return false
        val settings = settings()
        if (!settings.enabled) return false
        if (sdkStatus() != HealthConnectSdkStatus.AVAILABLE) return false
        val granted = grantedPermissions()
        if (writePermission(kind) !in granted) return false
        return runCatching {
            gateway.deleteRecords(kind, clientRecordIds)
            true
        }.getOrElse { error ->
            runCatching {
                syncMetadataDao.set(
                    SyncMetadataDao.KEY_HC_LAST_ERROR,
                    "Delete failed: ${error.message ?: error::class.simpleName}",
                    clock.nowMillis(),
                )
            }
            false
        }
    }

    // ------------------------------------------------------------------ push

    private suspend fun pushInternal(
        settings: HealthConnectSettings,
        granted: Set<String>,
        errors: MutableList<String>,
        now: Long,
    ): PushCounts {
        var nutrition = 0
        var water = 0
        var body = 0

        if (settings.syncNutrition) {
            if (HealthConnectPermissions.NUTRITION_WRITE in granted) {
                val today = clock.today().toEpochDays().toLong()
                val entries = diaryDao.entriesBetween(today - PUSH_LOOKBACK_DAYS, today + 1)
                val records = entries.map { HealthConnectMappers.nutritionRecord(it, zone) }
                nutrition = insert(records, errors)
            } else {
                errors += "Nutrition write permission is missing; meals were not exported."
            }
        }

        if (settings.syncWater) {
            if (HealthConnectPermissions.HYDRATION_WRITE in granted) {
                val today = clock.today().toEpochDays().toLong()
                val logs = trackingDao.waterLogsBetween(today - PUSH_LOOKBACK_DAYS, today + 1)
                val records = logs.map { HealthConnectMappers.hydrationRecord(it, zone) }
                water = insert(records, errors)
            } else {
                errors += "Hydration write permission is missing; water was not exported."
            }
        }

        if (settings.syncBody) {
            val today = clock.today().toEpochDays().toLong()
            val weights = trackingDao.weightsBetween(today - PUSH_LOOKBACK_DAYS, today + 1)
            if (HealthConnectPermissions.WEIGHT_WRITE in granted) {
                body += insert(
                    weights.map { HealthConnectMappers.weightRecord(it, zone) },
                    errors,
                )
            }
            if (HealthConnectPermissions.BODY_FAT_WRITE in granted) {
                body += insert(
                    weights.mapNotNull { HealthConnectMappers.bodyFatRecord(it, zone) },
                    errors,
                )
            }
            val profile = profileDao.get()
            if (profile != null) {
                val updatedAt = maxOf(profile.updatedAt, profile.createdAt, 1L)
                if (HealthConnectPermissions.HEIGHT_WRITE in granted) {
                    body += insert(
                        listOf(
                            HealthConnectMappers.heightRecord(profile.heightCm, updatedAt, zone),
                        ),
                        errors,
                    )
                }
                if (HealthConnectPermissions.BMR_WRITE in granted) {
                    val user = UserSettingsMapper.toSettings(profile)
                    val bmr = EnergyCalculator.bmr(user.profile)
                    body += insert(
                        listOf(HealthConnectMappers.bmrRecord(bmr, updatedAt, zone)),
                        errors,
                    )
                }
            }
        }

        return PushCounts(nutrition = nutrition, water = water, body = body)
    }

    private suspend fun insert(records: List<androidx.health.connect.client.records.Record>, errors: MutableList<String>): Int {
        if (records.isEmpty()) return 0
        var count = 0
        records.chunked(INSERT_CHUNK).forEach { chunk ->
            runCatching { gateway.insertRecords(chunk) }
                .onSuccess { count += it.size }
                .onFailure { errors += friendly(it, "write") }
        }
        return count
    }

    // ------------------------------------------------------------------ pull

    private suspend fun pullInternal(
        settings: HealthConnectSettings,
        granted: Set<String>,
        errors: MutableList<String>,
        now: Long,
    ): PullCounts {
        var total = PullCounts()
        if (settings.importWorkouts || settings.importSteps) {
            total += pullGroup(
                group = HealthChangeGroup.FITNESS,
                settings = settings,
                granted = granted,
                errors = errors,
                now = now,
            )
        }
        if (settings.importScale) {
            total += pullGroup(
                group = HealthChangeGroup.BODY,
                settings = settings,
                granted = granted,
                errors = errors,
                now = now,
            )
        }
        return total
    }

    private suspend fun pullGroup(
        group: HealthChangeGroup,
        settings: HealthConnectSettings,
        granted: Set<String>,
        errors: MutableList<String>,
        now: Long,
    ): PullCounts {
        val required = requiredReadPermissions(group, settings)
        val usable = required.intersect(granted)
        if (usable.isEmpty()) {
            return PullCounts(
                skippedReason = "Read permission for ${group.name.lowercase()} data is missing.",
            )
        }

        val tokenKey = when (group) {
            HealthChangeGroup.FITNESS -> SyncMetadataDao.KEY_HC_TOKEN_FITNESS
            HealthChangeGroup.BODY -> SyncMetadataDao.KEY_HC_TOKEN_BODY
        }
        val signatureKey = when (group) {
            HealthChangeGroup.FITNESS -> SyncMetadataDao.KEY_HC_TOKEN_FITNESS_TYPES
            HealthChangeGroup.BODY -> SyncMetadataDao.KEY_HC_TOKEN_BODY_TYPES
        }
        // A token is only valid for the record types it was created for. If the
        // user granted another permission or flipped a toggle, the old token
        // would silently skip the newly enabled history.
        val signature = usable.sorted().joinToString(",")
        val existing = if (syncMetadataDao.value(signatureKey) == signature) {
            syncMetadataDao.value(tokenKey)
        } else {
            null
        }
        if (existing == null) {
            val imported = lookback(group, settings, usable, errors, now)
            storeToken(group, tokenKey, signatureKey, signature, usable, now)
            return imported
        }

        var token: String = existing
        var pages = 0
        var nextToken: String? = null
        // Collect the whole delta first: an exercise session and its calorie
        // record can arrive on different pages, and planning them separately
        // would double-count the burn.
        val collected = mutableListOf<HealthChange>()
        while (pages < MAX_CHANGE_PAGES) {
            val page = runCatching { gateway.changes(token, group) }
                .getOrElse { error ->
                    errors += friendly(error, "delta read")
                    return PullCounts()
                }
            if (page.expired) {
                val imported = lookback(group, settings, usable, errors, now)
                storeToken(group, tokenKey, signatureKey, signature, usable, now)
                return imported
            }
            collected += page.changes
            page.nextToken?.let {
                token = it
                nextToken = it
            }
            pages++
            if (!page.hasMore) break
        }
        val imported = applyChanges(collected, settings, errors, now)
        nextToken?.let { runCatching { syncMetadataDao.set(tokenKey, it, now) } }
        return imported
    }

    /** Bounded 30-day rescan used when there is no token or it has expired. */
    private suspend fun lookback(
        group: HealthChangeGroup,
        settings: HealthConnectSettings,
        granted: Set<String>,
        errors: MutableList<String>,
        now: Long,
    ): PullCounts {
        val from = Instant.ofEpochMilli(now - LOOKBACK_DAYS * 86_400_000L)
        val to = Instant.ofEpochMilli(now)
        return when (group) {
            HealthChangeGroup.FITNESS -> {
                val exercises = if (settings.importWorkouts &&
                    HealthConnectPermissions.READ_EXERCISE in granted
                ) {
                    read { gateway.readExercises(from, to) }
                } else {
                    emptyList()
                }
                val active = if (settings.importWorkouts &&
                    HealthConnectPermissions.READ_ACTIVE_CALORIES in granted
                ) {
                    read { gateway.readActiveCalories(from, to) }
                } else {
                    emptyList()
                }
                val total = if (settings.importWorkouts &&
                    HealthConnectPermissions.READ_TOTAL_CALORIES in granted
                ) {
                    read { gateway.readTotalCalories(from, to) }
                } else {
                    emptyList()
                }
                val steps = if (settings.importSteps &&
                    HealthConnectPermissions.READ_STEPS in granted
                ) {
                    read { gateway.readSteps(from, to) }
                } else {
                    emptyList()
                }
                val plan = HealthConnectImportPlanner.plan(
                    exercises = exercises,
                    activeCalories = active,
                    totalCalories = total,
                    steps = steps,
                    weights = emptyList(),
                    bodyFat = emptyList(),
                    selfPackage = selfPackage,
                    zone = zone,
                )
                applyPlan(plan, now, errors)
            }
            HealthChangeGroup.BODY -> {
                val weights = if (HealthConnectPermissions.READ_WEIGHT in granted) {
                    read { gateway.readWeights(from, to) }
                } else {
                    emptyList()
                }
                val bodyFat = if (HealthConnectPermissions.READ_BODY_FAT in granted) {
                    read { gateway.readBodyFat(from, to) }
                } else {
                    emptyList()
                }
                val plan = HealthConnectImportPlanner.plan(
                    exercises = emptyList(),
                    activeCalories = emptyList(),
                    totalCalories = emptyList(),
                    steps = emptyList(),
                    weights = weights,
                    bodyFat = bodyFat,
                    selfPackage = selfPackage,
                    zone = zone,
                )
                applyPlan(plan, now, errors)
            }
        }
    }

    /** Reads are wrapped so one revoked type cannot abort the whole group. */
    private suspend fun <T> read(block: suspend () -> List<T>): List<T> =
        runCatching { block() }.getOrDefault(emptyList())

    private suspend fun applyChanges(
        changes: List<HealthChange>,
        settings: HealthConnectSettings,
        errors: MutableList<String>,
        now: Long,
    ): PullCounts {
        var deletions = 0
        val exercises = mutableListOf<androidx.health.connect.client.records.ExerciseSessionRecord>()
        val active = mutableListOf<androidx.health.connect.client.records.ActiveCaloriesBurnedRecord>()
        val total = mutableListOf<androidx.health.connect.client.records.TotalCaloriesBurnedRecord>()
        val steps = mutableListOf<androidx.health.connect.client.records.StepsRecord>()
        val weights = mutableListOf<androidx.health.connect.client.records.WeightRecord>()
        val bodyFat = mutableListOf<androidx.health.connect.client.records.BodyFatRecord>()

        changes.forEach { change ->
            when (change) {
                is HealthChange.Delete -> {
                    if (applyDeletion(change.recordId, now)) deletions++
                }
                is HealthChange.Upsert -> when (val record = change.record) {
                    is androidx.health.connect.client.records.ExerciseSessionRecord ->
                        if (settings.importWorkouts) exercises += record
                    is androidx.health.connect.client.records.ActiveCaloriesBurnedRecord ->
                        if (settings.importWorkouts) active += record
                    is androidx.health.connect.client.records.TotalCaloriesBurnedRecord ->
                        if (settings.importWorkouts) total += record
                    is androidx.health.connect.client.records.StepsRecord ->
                        if (settings.importSteps) steps += record
                    is androidx.health.connect.client.records.WeightRecord ->
                        if (settings.importScale) weights += record
                    is androidx.health.connect.client.records.BodyFatRecord ->
                        if (settings.importScale) bodyFat += record
                    else -> Unit
                }
            }
        }

        val plan = HealthConnectImportPlanner.plan(
            exercises = exercises,
            activeCalories = active,
            totalCalories = total,
            steps = steps,
            weights = weights,
            bodyFat = bodyFat,
            selfPackage = selfPackage,
            zone = zone,
        )
        return applyPlan(plan, now, errors) + PullCounts(deletions = deletions)
    }

    private suspend fun applyPlan(
        plan: ImportPlan,
        now: Long,
        errors: MutableList<String>,
    ): PullCounts {
        var workouts = 0
        plan.exercises.forEach { imported ->
            if (imported.recordId == "unknown") return@forEach
            val existing = trackingDao.exerciseByClientRecordId(imported.recordId)
            val id = existing?.id ?: "hc_${imported.recordId}"
            val day = HealthConnectImportPlanner.epochDay(
                imported.start,
                null,
                zone,
            )
            val durationMinutes = ((imported.end.toEpochMilli() - imported.start.toEpochMilli())
                .coerceAtLeast(60_000L) / 60_000.0)
            // A different external record covering the same window would add a
            // second burn for one workout (a watch often writes both a session
            // and active calories). The first one wins for that window.
            val overlapping = trackingDao.exerciseFor(day).any { row ->
                // The synthetic steps row stores the count in `minutes`, so its
                // implied duration is days long. It is not a workout window and
                // must never suppress a real session.
                row.type != ExerciseLogModel.TYPE_STEPS &&
                    row.calorieSource == HEALTH_CONNECT_SOURCE &&
                    row.clientRecordId != null &&
                    row.clientRecordId != imported.recordId &&
                    HealthConnectMappers.overlapMillis(
                        java.time.Instant.ofEpochMilli(row.timestamp),
                        java.time.Instant.ofEpochMilli(
                            row.timestamp + (row.minutes * 60_000.0).toLong(),
                        ),
                        imported.start,
                        imported.end,
                    ) > 0L
            }
            if (overlapping) return@forEach
            trackingDao.upsertExercise(
                ExerciseLogEntity(
                    id = id,
                    epochDay = day,
                    timestamp = imported.start.toEpochMilli(),
                    type = "CARDIO",
                    name = imported.name,
                    minutes = durationMinutes,
                    intensity = null,
                    met = null,
                    caloriesKcal = imported.caloriesKcal,
                    calorieSource = HEALTH_CONNECT_SOURCE,
                    detailsJson = null,
                    totalVolumeKg = null,
                    notes = "Imported from ${imported.sourcePackage}",
                    clientRecordId = imported.recordId,
                    createdAt = existing?.createdAt ?: now,
                ),
            )
            workouts++
        }

        var stepDays = 0
        plan.steps.forEach { imported ->
            runCatching {
                writeSteps(imported.epochDay, imported.steps, now)
                // The winning source can change between syncs; drop the old
                // contributions for this day or deletion maths would sum both.
                syncMetadataDao.all()
                    .filter { entry ->
                        entry.key.startsWith(SyncMetadataDao.KEY_HC_STEP_RECORD_PREFIX) &&
                            entry.value.substringBefore(':') == imported.epochDay.toString()
                    }
                    .forEach { syncMetadataDao.delete(it.key) }
                imported.recordSteps.forEach { (recordId, count) ->
                    syncMetadataDao.set(
                        SyncMetadataDao.KEY_HC_STEP_RECORD_PREFIX + recordId,
                        "${imported.epochDay}:$count",
                        now,
                    )
                }
            }.onSuccess { stepDays++ }
                .onFailure { errors += friendly(it, "steps import") }
        }

        var weightCount = 0
        plan.weights.forEach { imported ->
            if (imported.recordId == "unknown") return@forEach
            val existing = trackingDao.weightFor(imported.epochDay)
            if (existing != null && existing.clientRecordId == null) {
                // A manual weigh-in for the day wins over a scale sync.
                return@forEach
            }
            trackingDao.upsertWeight(
                WeightLogEntity(
                    id = existing?.id ?: "hc_w_${imported.recordId}",
                    epochDay = imported.epochDay,
                    timestamp = imported.timestamp.toEpochMilli(),
                    weightKg = imported.weightKg,
                    bodyFatPercent = imported.bodyFatPercent,
                    note = "Imported from ${imported.sourcePackage}",
                    clientRecordId = imported.recordId,
                    createdAt = existing?.createdAt ?: now,
                ),
            )
            weightCount++
        }

        // A synced smart-scale reading that is the newest weight the app knows
        // about updates the profile row too, so BMR/TDEE targets and cardio
        // estimates use the fresh weight without a manual profile edit. An older
        // backfilled record never overwrites a newer manual or synced weigh-in.
        if (plan.weights.isNotEmpty()) {
            val latestImported = plan.weights.maxByOrNull { it.epochDay }
            val latestStored = trackingDao.latestWeight()
            val profile = profileDao.get()
            if (latestImported != null && latestStored != null && profile != null &&
                latestStored.epochDay == latestImported.epochDay &&
                latestStored.clientRecordId == latestImported.recordId
            ) {
                val newBodyFat = latestStored.bodyFatPercent ?: profile.bodyFatPercent
                if (profile.weightKg != latestStored.weightKg ||
                    profile.bodyFatPercent != newBodyFat
                ) {
                    profileDao.upsert(
                        profile.copy(
                            weightKg = latestStored.weightKg,
                            bodyFatPercent = newBodyFat,
                            updatedAt = now,
                        ),
                    )
                }
            }
        }

        return PullCounts(
            workouts = workouts,
            stepDays = stepDays,
            weights = weightCount,
            ignoredSelf = plan.ignoredSelf,
            ignoredOverlap = plan.ignoredOverlappingCalories,
        )
    }

    private suspend fun writeSteps(epochDay: Long, steps: Long, now: Long) {
        val existing = trackingDao.stepsFor(epochDay)
        if (steps <= 0L) {
            trackingDao.deleteStepsFor(epochDay)
            return
        }
        val weight = trackingDao.latestWeight()?.weightKg
            ?: profileDao.get()?.weightKg
            ?: 70.0
        trackingDao.upsertExercise(
            ExerciseMapper.stepsEntity(
                id = existing?.id ?: "hc_steps_$epochDay",
                date = LocalDate.fromEpochDays(epochDay.toInt()),
                timestamp = now,
                steps = steps,
                caloriesKcal = com.voidstack.fitness.domain.calc.ExerciseCalculator
                    .stepsToKcal(steps, weight),
                now = now,
            ),
        )
    }

    private suspend fun applyDeletion(recordId: String, now: Long): Boolean {
        var removed = false
        trackingDao.exerciseByClientRecordId(recordId)?.let {
            trackingDao.deleteExercise(it.id)
            removed = true
        }
        trackingDao.weightByClientRecordId(recordId)?.let {
            trackingDao.deleteWeight(it.id)
            removed = true
        }
        val stepKey = SyncMetadataDao.KEY_HC_STEP_RECORD_PREFIX + recordId
        val stored = syncMetadataDao.value(stepKey)
        if (stored != null) {
            syncMetadataDao.delete(stepKey)
            val day = stored.substringBefore(':').toLongOrNull()
            if (day != null) {
                recomputeSteps(day, now)
                removed = true
            }
        }
        return removed
    }

    /** Sums the surviving external step contributions for one day. */
    private suspend fun recomputeSteps(epochDay: Long, now: Long) {
        val remaining = syncMetadataDao.all()
            .asSequence()
            .filter { it.key.startsWith(SyncMetadataDao.KEY_HC_STEP_RECORD_PREFIX) }
            .mapNotNull { entry ->
                val parts = entry.value.split(':')
                if (parts.size != 2) return@mapNotNull null
                val day = parts[0].toLongOrNull() ?: return@mapNotNull null
                val steps = parts[1].toLongOrNull() ?: return@mapNotNull null
                if (day == epochDay) steps else null
            }
            .sum()
        writeSteps(epochDay, remaining, now)
    }

    private suspend fun storeToken(
        group: HealthChangeGroup,
        tokenKey: String,
        signatureKey: String,
        signature: String,
        permissions: Set<String>,
        now: Long,
    ) {
        val token = runCatching {
            gateway.initialChangeToken(group, permissions)
        }.getOrNull() ?: return
        syncMetadataDao.set(tokenKey, token, now)
        syncMetadataDao.set(signatureKey, signature, now)
    }

    private fun requiredReadPermissions(
        group: HealthChangeGroup,
        settings: HealthConnectSettings,
    ): Set<String> = when (group) {
        HealthChangeGroup.FITNESS -> buildSet {
            if (settings.importWorkouts) {
                add(HealthConnectPermissions.READ_EXERCISE)
                add(HealthConnectPermissions.READ_ACTIVE_CALORIES)
                add(HealthConnectPermissions.READ_TOTAL_CALORIES)
            }
            if (settings.importSteps) add(HealthConnectPermissions.READ_STEPS)
        }
        HealthChangeGroup.BODY -> buildSet {
            if (settings.importScale) {
                add(HealthConnectPermissions.READ_WEIGHT)
                add(HealthConnectPermissions.READ_BODY_FAT)
            }
        }
    }

    private fun writePermission(kind: HealthConnectRecordKind): String = when (kind) {
        HealthConnectRecordKind.NUTRITION -> HealthConnectPermissions.NUTRITION_WRITE
        HealthConnectRecordKind.HYDRATION -> HealthConnectPermissions.HYDRATION_WRITE
        HealthConnectRecordKind.WEIGHT -> HealthConnectPermissions.WEIGHT_WRITE
        HealthConnectRecordKind.BODY_FAT -> HealthConnectPermissions.BODY_FAT_WRITE
    }

    private suspend fun store(report: HealthConnectSyncReport, firstError: String?) {
        runCatching {
            val now = report.atMillis
            syncMetadataDao.set(SyncMetadataDao.KEY_HC_LAST_SYNC_AT, now.toString(), now)
            syncMetadataDao.set(SyncMetadataDao.KEY_LAST_HEALTH_SYNC, now.toString(), now)
            syncMetadataDao.set(SyncMetadataDao.KEY_HC_LAST_SYNC, now.toString(), now)
            syncMetadataDao.set(SyncMetadataDao.KEY_HC_LAST_PUSHED, report.pushed.toString(), now)
            syncMetadataDao.set(
                SyncMetadataDao.KEY_HC_LAST_IMPORTED,
                report.imported.toString(),
                now,
            )
            syncMetadataDao.set(
                SyncMetadataDao.KEY_HC_LAST_DELETED,
                report.deletions.toString(),
                now,
            )
            if (firstError != null) {
                syncMetadataDao.set(SyncMetadataDao.KEY_HC_LAST_ERROR, firstError, now)
            } else {
                syncMetadataDao.delete(SyncMetadataDao.KEY_HC_LAST_ERROR)
            }
        }
    }

    private fun unavailableMessage(status: HealthConnectSdkStatus): String = when (status) {
        HealthConnectSdkStatus.UPDATE_REQUIRED ->
            "Health Connect needs an update before VoidFit can sync."
        HealthConnectSdkStatus.UNAVAILABLE ->
            "Health Connect is not available on this device."
        HealthConnectSdkStatus.AVAILABLE -> ""
    }

    private fun friendly(error: Throwable, action: String): String {
        val detail = error.message?.takeIf { it.isNotBlank() }
            ?: error::class.simpleName
            ?: "unknown error"
        return "Health Connect $action failed: $detail"
    }

    private data class PushCounts(
        val nutrition: Int = 0,
        val water: Int = 0,
        val body: Int = 0,
    )

    private data class PullCounts(
        val workouts: Int = 0,
        val stepDays: Int = 0,
        val weights: Int = 0,
        val deletions: Int = 0,
        val ignoredSelf: Int = 0,
        val ignoredOverlap: Int = 0,
        val skippedReason: String? = null,
    ) {
        operator fun plus(other: PullCounts): PullCounts = PullCounts(
            workouts = workouts + other.workouts,
            stepDays = stepDays + other.stepDays,
            weights = weights + other.weights,
            deletions = deletions + other.deletions,
            ignoredSelf = ignoredSelf + other.ignoredSelf,
            ignoredOverlap = ignoredOverlap + other.ignoredOverlap,
            skippedReason = skippedReason ?: other.skippedReason,
        )
    }

    companion object {
        const val HEALTH_CONNECT_SOURCE = "HEALTH_CONNECT"
        const val LOOKBACK_DAYS = 30L
        private const val PUSH_LOOKBACK_DAYS = 30L
        private const val INSERT_CHUNK = 500
        private const val MAX_CHANGE_PAGES = 100
    }
}
