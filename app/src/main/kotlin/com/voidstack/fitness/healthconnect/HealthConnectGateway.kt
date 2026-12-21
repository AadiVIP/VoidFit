package com.voidstack.fitness.healthconnect

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.changes.Change
import androidx.health.connect.client.changes.DeletionChange
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BasalMetabolicRateRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import kotlin.reflect.KClass

/** The three states the Health Connect SDK reports on a given device. */
enum class HealthConnectSdkStatus {
    AVAILABLE,
    UPDATE_REQUIRED,
    UNAVAILABLE,
}

/** Where a deleted local row lives in Health Connect. */
enum class HealthConnectRecordKind {
    NUTRITION,
    HYDRATION,
    WEIGHT,
    BODY_FAT,
}

/** The two delta-token groups, kept separate so one expired token cannot stall the other. */
enum class HealthChangeGroup {
    FITNESS,
    BODY,
}

data class HealthChangePage(
    val changes: List<HealthChange>,
    val nextToken: String?,
    val expired: Boolean,
    val hasMore: Boolean = false,
)

sealed interface HealthChange {
    data class Upsert(val record: Record) : HealthChange
    data class Delete(val recordId: String) : HealthChange
}

/** Latest smart-scale values read straight from Health Connect for onboarding. */
data class LatestBodyMetrics(
    val weightKg: Double? = null,
    val bodyFatPercent: Double? = null,
    val heightCm: Double? = null,
) {
    val isEmpty: Boolean
        get() = weightKg == null && bodyFatPercent == null && heightCm == null
}

/**
 * Everything the sync manager needs from Health Connect, behind one seam.
 *
 * The implementation is a thin wrapper over the SDK; the manager, planner and
 * ViewModel never touch `HealthConnectClient` directly. That is what lets the
 * deduplication, token recovery and deletion rules run as JVM tests with a fake
 * gateway instead of a physical phone.
 */
interface HealthConnectGateway {

    suspend fun sdkStatus(): HealthConnectSdkStatus

    suspend fun grantedPermissions(): Set<String>

    suspend fun insertRecords(records: List<Record>): List<String>

    suspend fun deleteRecords(kind: HealthConnectRecordKind, clientRecordIds: List<String>)

    suspend fun readExercises(from: Instant, to: Instant): List<ExerciseSessionRecord>

    suspend fun readActiveCalories(from: Instant, to: Instant): List<ActiveCaloriesBurnedRecord>

    suspend fun readTotalCalories(from: Instant, to: Instant): List<TotalCaloriesBurnedRecord>

    suspend fun readSteps(from: Instant, to: Instant): List<StepsRecord>

    suspend fun readWeights(from: Instant, to: Instant): List<WeightRecord>

    suspend fun readBodyFat(from: Instant, to: Instant): List<BodyFatRecord>

    /** Most recent height record in centimetres, or null when none is readable. */
    suspend fun readLatestHeight(): Double?

    /**
     * Latest smart-scale weight (with a body-fat reading paired within twelve
     * hours) and the latest height. A type that was not granted comes back null
     * rather than throwing, so partial grants still work.
     */
    suspend fun readLatestBodyMetrics(): LatestBodyMetrics

    /**
     * A fresh token with no history, used after a bounded lookback.
     *
     * [permissions] scopes the token to the record types the user actually
     * granted. Requesting a token across ungranted types makes the platform
     * throw, which would leave the app stuck re-scanning 30 days on every run.
     */
    suspend fun initialChangeToken(
        group: HealthChangeGroup,
        permissions: Set<String>,
    ): String?

    suspend fun changes(token: String, group: HealthChangeGroup): HealthChangePage
}

/** Permission strings, in one place, so UI and manager cannot disagree. */
object HealthConnectPermissions {

    /** The SDK keeps the family constants internal; these stay public to the app. */
    val READ_NUTRITION: String = HealthPermission.getReadPermission(NutritionRecord::class)
    val READ_HYDRATION: String = HealthPermission.getReadPermission(HydrationRecord::class)
    val READ_WEIGHT: String = HealthPermission.getReadPermission(WeightRecord::class)
    val READ_BODY_FAT: String = HealthPermission.getReadPermission(BodyFatRecord::class)
    val READ_HEIGHT: String = HealthPermission.getReadPermission(HeightRecord::class)
    val READ_BMR: String = HealthPermission.getReadPermission(BasalMetabolicRateRecord::class)
    val READ_EXERCISE: String = HealthPermission.getReadPermission(ExerciseSessionRecord::class)
    val READ_ACTIVE_CALORIES: String =
        HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class)
    val READ_TOTAL_CALORIES: String =
        HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class)
    val READ_STEPS: String = HealthPermission.getReadPermission(StepsRecord::class)

    val NUTRITION_WRITE: String = HealthPermission.getWritePermission(NutritionRecord::class)
    val HYDRATION_WRITE: String = HealthPermission.getWritePermission(HydrationRecord::class)
    val WEIGHT_WRITE: String = HealthPermission.getWritePermission(WeightRecord::class)
    val BODY_FAT_WRITE: String = HealthPermission.getWritePermission(BodyFatRecord::class)
    val HEIGHT_WRITE: String = HealthPermission.getWritePermission(HeightRecord::class)
    val BMR_WRITE: String = HealthPermission.getWritePermission(BasalMetabolicRateRecord::class)

    const val BACKGROUND_READ: String =
        "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"

    val READ_PERMISSIONS: Set<String> = setOf(
        READ_NUTRITION,
        READ_HYDRATION,
        READ_WEIGHT,
        READ_BODY_FAT,
        READ_HEIGHT,
        READ_BMR,
        READ_EXERCISE,
        READ_ACTIVE_CALORIES,
        READ_TOTAL_CALORIES,
        READ_STEPS,
    )

    val WRITE_PERMISSIONS: Set<String> = setOf(
        NUTRITION_WRITE,
        HYDRATION_WRITE,
        WEIGHT_WRITE,
        BODY_FAT_WRITE,
        HEIGHT_WRITE,
        BMR_WRITE,
    )

    val ALL_PERMISSIONS: Set<String> = READ_PERMISSIONS + WRITE_PERMISSIONS
}

/**
 * Real gateway.
 *
 * The client is created lazily and only when the SDK reports AVAILABLE: on a
 * device without Health Connect the class must never be constructed, so every
 * entry point answers `UNAVAILABLE` first.
 */
class AndroidHealthConnectGateway(private val context: Context) : HealthConnectGateway {

    private var cached: HealthConnectClient? = null

    private fun client(): HealthConnectClient? {
        cached?.let { return it }
        if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) {
            return null
        }
        return runCatching { HealthConnectClient.getOrCreate(context) }
            .getOrNull()
            ?.also { cached = it }
    }

    override suspend fun sdkStatus(): HealthConnectSdkStatus = withContext(Dispatchers.IO) {
        when (HealthConnectClient.getSdkStatus(context)) {
            HealthConnectClient.SDK_AVAILABLE -> HealthConnectSdkStatus.AVAILABLE
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED ->
                HealthConnectSdkStatus.UPDATE_REQUIRED
            else -> HealthConnectSdkStatus.UNAVAILABLE
        }
    }

    override suspend fun grantedPermissions(): Set<String> = withContext(Dispatchers.IO) {
        client()?.permissionController?.getGrantedPermissions().orEmpty()
    }

    override suspend fun insertRecords(records: List<Record>): List<String> =
        withContext(Dispatchers.IO) {
            val client = client() ?: error("Health Connect is unavailable")
            if (records.isEmpty()) emptyList()
            else client.insertRecords(records).recordIdsList
        }

    override suspend fun deleteRecords(
        kind: HealthConnectRecordKind,
        clientRecordIds: List<String>,
    ) = withContext(Dispatchers.IO) {
        if (clientRecordIds.isEmpty()) return@withContext
        val client = client() ?: error("Health Connect is unavailable")
        client.deleteRecords(
            recordClass(kind),
            emptyList(),
            clientRecordIds,
        )
    }

    override suspend fun readExercises(from: Instant, to: Instant): List<ExerciseSessionRecord> =
        readPaged(ExerciseSessionRecord::class, from, to)

    override suspend fun readActiveCalories(
        from: Instant,
        to: Instant,
    ): List<ActiveCaloriesBurnedRecord> =
        readPaged(ActiveCaloriesBurnedRecord::class, from, to)

    override suspend fun readTotalCalories(
        from: Instant,
        to: Instant,
    ): List<TotalCaloriesBurnedRecord> =
        readPaged(TotalCaloriesBurnedRecord::class, from, to)

    override suspend fun readSteps(from: Instant, to: Instant): List<StepsRecord> =
        readPaged(StepsRecord::class, from, to)

    override suspend fun readWeights(from: Instant, to: Instant): List<WeightRecord> =
        readPaged(WeightRecord::class, from, to)

    override suspend fun readBodyFat(from: Instant, to: Instant): List<BodyFatRecord> =
        readPaged(BodyFatRecord::class, from, to)

    override suspend fun readLatestHeight(): Double? = withContext(Dispatchers.IO) {
        val now = Instant.now()
        runCatching {
            readPaged(HeightRecord::class, now.minus(METRICS_LOOKBACK), now)
                .maxByOrNull { it.time }
                ?.height?.inMeters?.times(100.0)
        }.getOrNull()
    }

    override suspend fun readLatestBodyMetrics(): LatestBodyMetrics = withContext(Dispatchers.IO) {
        val now = Instant.now()
        val from = now.minus(METRICS_LOOKBACK)
        // One unreadable or ungranted type must not lose the others: someone who
        // allowed weight but denied body fat still gets their weight imported.
        val weights = runCatching { readPaged(WeightRecord::class, from, now) }
            .getOrDefault(emptyList())
        val bodyFat = runCatching { readPaged(BodyFatRecord::class, from, now) }
            .getOrDefault(emptyList())
        val heights = runCatching { readPaged(HeightRecord::class, from, now) }
            .getOrDefault(emptyList())
        val latest = HealthConnectImportPlanner.latestWeightWithBodyFat(weights, bodyFat)
        LatestBodyMetrics(
            weightKg = latest?.weightKg,
            bodyFatPercent = latest?.bodyFatPercent,
            heightCm = heights.maxByOrNull { it.time }?.height?.inMeters?.times(100.0),
        )
    }

    override suspend fun initialChangeToken(
        group: HealthChangeGroup,
        permissions: Set<String>,
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val types = recordTypes(group, permissions)
            if (types.isEmpty()) return@runCatching null
            client()?.getChangesToken(ChangesTokenRequest(types))
        }.getOrNull()
    }

    override suspend fun changes(
        token: String,
        group: HealthChangeGroup,
    ): HealthChangePage = withContext(Dispatchers.IO) {
        val client = client() ?: error("Health Connect is unavailable")
        val response = client.getChanges(token)
        val mapped = response.changes.mapNotNull { change ->
            when (change) {
                is UpsertionChange -> HealthChange.Upsert(change.record)
                is DeletionChange -> HealthChange.Delete(change.recordId)
                else -> null
            }
        }
        HealthChangePage(
            changes = mapped,
            nextToken = response.nextChangesToken,
            expired = response.changesTokenExpired,
            hasMore = response.hasMore,
        )
    }

    private suspend fun <T : Record> readPaged(
        type: KClass<T>,
        from: Instant,
        to: Instant,
    ): List<T> = withContext(Dispatchers.IO) {
        val client = client() ?: return@withContext emptyList()
        val out = mutableListOf<T>()
        var pageToken: String? = null
        var pages = 0
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = type,
                    timeRangeFilter = TimeRangeFilter.between(from, to),
                    ascendingOrder = true,
                    pageToken = pageToken,
                ),
            )
            out += response.records
            pageToken = response.pageToken
            pages++
        } while (pageToken != null && pages < MAX_PAGES)
        out
    }

    private fun recordClass(kind: HealthConnectRecordKind): KClass<out Record> = when (kind) {
        HealthConnectRecordKind.NUTRITION -> NutritionRecord::class
        HealthConnectRecordKind.HYDRATION -> HydrationRecord::class
        HealthConnectRecordKind.WEIGHT -> WeightRecord::class
        HealthConnectRecordKind.BODY_FAT -> BodyFatRecord::class
    }

    private fun recordTypes(
        group: HealthChangeGroup,
        permissions: Set<String>,
    ): Set<KClass<out Record>> = buildSet {
        when (group) {
            HealthChangeGroup.FITNESS -> {
                if (HealthConnectPermissions.READ_EXERCISE in permissions) {
                    add(ExerciseSessionRecord::class)
                }
                if (HealthConnectPermissions.READ_ACTIVE_CALORIES in permissions) {
                    add(ActiveCaloriesBurnedRecord::class)
                }
                if (HealthConnectPermissions.READ_TOTAL_CALORIES in permissions) {
                    add(TotalCaloriesBurnedRecord::class)
                }
                if (HealthConnectPermissions.READ_STEPS in permissions) {
                    add(StepsRecord::class)
                }
            }
            HealthChangeGroup.BODY -> {
                if (HealthConnectPermissions.READ_WEIGHT in permissions) {
                    add(WeightRecord::class)
                }
                if (HealthConnectPermissions.READ_BODY_FAT in permissions) {
                    add(BodyFatRecord::class)
                }
            }
        }
    }

    private companion object {
        /** A runaway page loop must not hang a worker. */
        const val MAX_PAGES = 50

        /** Onboarding auto-fill looks back ten years; a scale is not older than that. */
        val METRICS_LOOKBACK: java.time.Duration = java.time.Duration.ofDays(365L * 10)
    }
}
