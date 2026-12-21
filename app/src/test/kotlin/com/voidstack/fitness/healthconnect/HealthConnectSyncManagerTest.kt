package com.voidstack.fitness.healthconnect

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.data.AppPreferences
import com.voidstack.fitness.data.HealthConnectSettings
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.database.dao.SyncMetadataDao
import com.voidstack.fitness.database.entity.UserProfileEntity
import com.voidstack.fitness.healthconnect.HealthConnectFixtures.diaryEntry
import com.voidstack.fitness.healthconnect.HealthConnectFixtures.exercise
import com.voidstack.fitness.healthconnect.HealthConnectFixtures.steps
import com.voidstack.fitness.healthconnect.HealthConnectFixtures.water
import com.voidstack.fitness.healthconnect.HealthConnectFixtures.weight
import com.voidstack.fitness.healthconnect.HealthConnectFixtures.weightLog
import com.voidstack.fitness.testing.FakeSettingsPreferences
import com.voidstack.fitness.testing.FixedClock
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * End-to-end sync policy against a real in-memory database and a scripted
 * gateway: deterministic pushes, delta reads, deletion propagation, token
 * recovery and permission degradation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HealthConnectSyncManagerTest {

    private lateinit var db: VoidFitDatabase
    private lateinit var gateway: FakeHealthConnectGateway
    private lateinit var preferences: FakeSettingsPreferences
    private lateinit var manager: HealthConnectSyncManager

    private val clock = FixedClock(millis = 1_717_243_200_000) // 2024-06-01T12:00Z
    private val zone = ZoneId.of("UTC")
    private val today = LocalDate(2024, 6, 1)
    private val epochDay = today.toEpochDays().toLong()

    @Before
    fun setUp() {
        db = DatabaseProvider.createInMemory(ApplicationProvider.getApplicationContext())
        gateway = FakeHealthConnectGateway()
        preferences = FakeSettingsPreferences(
            AppPreferences(healthConnect = HealthConnectSettings(enabled = true)),
        )
        manager = HealthConnectSyncManager(
            gateway = gateway,
            preferences = preferences,
            diaryDao = db.diaryDao(),
            trackingDao = db.trackingDao(),
            profileDao = db.profileDao(),
            syncMetadataDao = db.syncMetadataDao(),
            clock = clock,
            selfPackage = HealthConnectFixtures.SELF,
            zone = zone,
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seedToken(
        group: HealthChangeGroup,
        token: String,
        vararg permissions: String,
    ) {
        val tokenKey = when (group) {
            HealthChangeGroup.FITNESS -> SyncMetadataDao.KEY_HC_TOKEN_FITNESS
            HealthChangeGroup.BODY -> SyncMetadataDao.KEY_HC_TOKEN_BODY
        }
        val signatureKey = when (group) {
            HealthChangeGroup.FITNESS -> SyncMetadataDao.KEY_HC_TOKEN_FITNESS_TYPES
            HealthChangeGroup.BODY -> SyncMetadataDao.KEY_HC_TOKEN_BODY_TYPES
        }
        db.syncMetadataDao().set(tokenKey, token, clock.nowMillis())
        db.syncMetadataDao().set(
            signatureKey,
            permissions.sorted().joinToString(","),
            clock.nowMillis(),
        )
    }

    private suspend fun seedProfile() {
        db.profileDao().upsert(
            UserProfileEntity(
                sex = "MALE",
                ageYears = 30,
                heightCm = 180.0,
                weightKg = 80.0,
                activityLevel = "LIGHTLY_ACTIVE",
                updatedAt = 1_717_200_000_000L,
                createdAt = 1_717_000_000_000L,
            ),
        )
    }

    @Test
    fun `disabled sync does nothing and says so`() = runTest {
        preferences.setHealthConnect(HealthConnectSettings(enabled = false))

        val report = manager.syncNow()

        assertThat(report.enabled).isFalse()
        assertThat(report.skippedReason).contains("off")
        assertThat(gateway.inserted).isEmpty()
        assertThat(gateway.readCalls).isEqualTo(0)
    }

    @Test
    fun `unavailable sdk is reported without crashing`() = runTest {
        gateway.status = HealthConnectSdkStatus.UNAVAILABLE

        val report = manager.syncNow()

        assertThat(report.sdkStatus).isEqualTo(HealthConnectSdkStatus.UNAVAILABLE)
        assertThat(report.skippedReason).contains("not available")
        assertThat(gateway.inserted).isEmpty()
    }

    @Test
    fun `update-required sdk is distinguished from missing`() = runTest {
        gateway.status = HealthConnectSdkStatus.UPDATE_REQUIRED

        val report = manager.syncNow()

        assertThat(report.skippedReason).contains("update")
    }

    @Test
    fun `push writes every local row with deterministic client ids`() = runTest {
        seedProfile()
        db.diaryDao().upsert(diaryEntry())
        db.trackingDao().upsertWater(water())
        db.trackingDao().upsertWeight(weightLog())

        val report = manager.syncNow()

        val clientIds = gateway.inserted.mapNotNull { it.metadata.clientRecordId }
        assertThat(clientIds).containsAtLeast(
            "diary_entry-1",
            "water_water-1",
            "weight_weight-1",
            "bodyfat_weight-1",
            "height_profile",
            "bmr_profile",
        )
        assertThat(clientIds).hasSize(6)
        assertThat(report.pushedNutrition).isEqualTo(1)
        assertThat(report.pushedWater).isEqualTo(1)
        assertThat(report.pushedBody).isEqualTo(4)
        assertThat(report.errors).isEmpty()
    }

    @Test
    fun `push respects granular write toggles`() = runTest {
        preferences.setHealthConnect(
            HealthConnectSettings(
                enabled = true,
                syncNutrition = false,
                syncWater = false,
                syncBody = false,
            ),
        )
        seedProfile()
        db.diaryDao().upsert(diaryEntry())
        db.trackingDao().upsertWater(water())
        db.trackingDao().upsertWeight(weightLog())

        val report = manager.syncNow()

        assertThat(gateway.inserted).isEmpty()
        assertThat(report.pushed).isEqualTo(0)
    }

    @Test
    fun `lookback imports workouts, active calories and deduplicated steps`() = runTest {
        gateway.exercises = listOf(exercise("run-1", title = "Tempo run"))
        gateway.activeCalories = listOf(
            HealthConnectFixtures.activeCalories("active-1", 300.0),
        )
        gateway.steps = listOf(
            steps("phone-1", 2_000, origin = "com.example.phone"),
            steps("watch-1", 4_000),
            steps("watch-2", 1_000),
        )

        val report = manager.syncNow()

        val rows = db.trackingDao().exerciseFor(epochDay)
        val run = rows.single { it.clientRecordId == "run-1" }
        assertThat(run.name).isEqualTo("Tempo run")
        assertThat(run.caloriesKcal).isWithin(0.001).of(300.0)
        assertThat(run.calorieSource).isEqualTo("HEALTH_CONNECT")

        val stepRow = db.trackingDao().stepsFor(epochDay)!!
        assertThat(stepRow.type).isEqualTo("STEPS")
        assertThat(stepRow.minutes).isEqualTo(5_000.0)
        assertThat(report.importedWorkouts).isEqualTo(1)
        assertThat(report.importedStepDays).isEqualTo(1)
        assertThat(db.syncMetadataDao().value(SyncMetadataDao.KEY_HC_TOKEN_FITNESS))
            .isEqualTo("fresh-fitness-token")
    }

    @Test
    fun `self-origin records never become local rows`() = runTest {
        gateway.exercises = listOf(
            exercise("own-run", origin = HealthConnectFixtures.SELF),
        )
        gateway.steps = listOf(
            steps("own-steps", 9_000, origin = HealthConnectFixtures.SELF),
        )

        val report = manager.syncNow()

        assertThat(db.trackingDao().exerciseFor(epochDay)).isEmpty()
        assertThat(report.importedWorkouts).isEqualTo(0)
        assertThat(report.ignoredSelf).isEqualTo(2)
    }

    @Test
    fun `synthetic steps row does not suppress a workout on the same day`() = runTest {
        db.trackingDao().upsertExercise(
            com.voidstack.fitness.database.mapper.ExerciseMapper.stepsEntity(
                id = "hc_steps_$epochDay",
                date = today,
                timestamp = clock.nowMillis(),
                steps = 5_000,
                caloriesKcal = 120.0,
                now = clock.nowMillis(),
            ),
        )
        seedToken(
            HealthChangeGroup.FITNESS,
            "fitness-token-1",
            HealthConnectPermissions.READ_EXERCISE,
            HealthConnectPermissions.READ_ACTIVE_CALORIES,
            HealthConnectPermissions.READ_TOTAL_CALORIES,
            HealthConnectPermissions.READ_STEPS,
        )
        gateway.enqueue(
            HealthChangeGroup.FITNESS,
            HealthChangePage(
                changes = listOf(
                    HealthChange.Upsert(
                        exercise(
                            "run-1",
                            title = "Tempo run",
                            // After the steps row timestamp, so its absurd
                            // implied duration would swallow this workout.
                            start = java.time.Instant.parse("2024-06-01T13:00:00Z"),
                            end = java.time.Instant.parse("2024-06-01T13:30:00Z"),
                        ),
                    ),
                ),
                nextToken = "fitness-token-2",
                expired = false,
            ),
        )

        manager.syncNow()

        val rows = db.trackingDao().exerciseFor(epochDay)
        assertThat(rows.any { it.clientRecordId == "run-1" }).isTrue()
        assertThat(rows.count { it.type == "STEPS" }).isEqualTo(1)
    }

    @Test
    fun `latest imported scale weight updates the profile used for targets and cardio`() = runTest {
        seedProfile()
        seedToken(
            HealthChangeGroup.BODY,
            "body-token-1",
            HealthConnectPermissions.READ_WEIGHT,
            HealthConnectPermissions.READ_BODY_FAT,
        )
        gateway.enqueue(
            HealthChangeGroup.BODY,
            HealthChangePage(
                changes = listOf(
                    HealthChange.Upsert(weight("scale-1", 77.2)),
                    HealthChange.Upsert(HealthConnectFixtures.bodyFat("scale-bf", 19.5)),
                ),
                nextToken = "body-token-2",
                expired = false,
            ),
        )

        manager.syncNow()

        val profile = db.profileDao().get()!!
        assertThat(profile.weightKg).isWithin(0.001).of(77.2)
        assertThat(profile.bodyFatPercent).isWithin(0.001).of(19.5)
    }

    @Test
    fun `older backfilled weight does not overwrite a newer profile weight`() = runTest {
        seedProfile()
        // A newer manual weigh-in already exists two days after the imported day.
        db.trackingDao().upsertWeight(
            com.voidstack.fitness.database.entity.WeightLogEntity(
                id = "manual-newer",
                epochDay = epochDay + 2,
                timestamp = clock.nowMillis(),
                weightKg = 75.0,
            ),
        )
        seedToken(
            HealthChangeGroup.BODY,
            "body-token-1",
            HealthConnectPermissions.READ_WEIGHT,
        )
        gateway.enqueue(
            HealthChangeGroup.BODY,
            HealthChangePage(
                changes = listOf(HealthChange.Upsert(weight("old-scale", 77.2))),
                nextToken = "body-token-2",
                expired = false,
            ),
        )

        manager.syncNow()

        assertThat(db.profileDao().get()!!.weightKg).isWithin(0.001).of(80.0)
    }

    @Test
    fun `delta token imports an upsert and stores the next token`() = runTest {
        seedToken(
            HealthChangeGroup.BODY,
            "body-token-1",
            HealthConnectPermissions.READ_WEIGHT,
            HealthConnectPermissions.READ_BODY_FAT,
        )
        gateway.enqueue(
            HealthChangeGroup.BODY,
            HealthChangePage(
                changes = listOf(HealthChange.Upsert(weight("w1", 81.0))),
                nextToken = "body-token-2",
                expired = false,
            ),
        )

        val report = manager.syncNow()

        val stored = db.trackingDao().weightFor(epochDay)!!
        assertThat(stored.clientRecordId).isEqualTo("w1")
        assertThat(stored.weightKg).isWithin(0.001).of(81.0)
        assertThat(db.syncMetadataDao().value(SyncMetadataDao.KEY_HC_TOKEN_BODY))
            .isEqualTo("body-token-2")
        assertThat(report.importedWeights).isEqualTo(1)
        assertThat(gateway.changeCalls).contains(HealthChangeGroup.BODY to "body-token-1")
    }

    @Test
    fun `deletion change removes the imported row`() = runTest {
        seedToken(
            HealthChangeGroup.BODY,
            "body-token-1",
            HealthConnectPermissions.READ_WEIGHT,
            HealthConnectPermissions.READ_BODY_FAT,
        )
        db.trackingDao().upsertWeight(
            com.voidstack.fitness.database.entity.WeightLogEntity(
                id = "hc_w1",
                epochDay = epochDay,
                timestamp = clock.nowMillis(),
                weightKg = 81.0,
                clientRecordId = "w1",
            ),
        )
        gateway.enqueue(
            HealthChangeGroup.BODY,
            HealthChangePage(
                changes = listOf(HealthChange.Delete("w1")),
                nextToken = "body-token-3",
                expired = false,
            ),
        )

        val report = manager.syncNow()

        assertThat(db.trackingDao().weightFor(epochDay)).isNull()
        assertThat(report.deletions).isEqualTo(1)
        assertThat(db.syncMetadataDao().value(SyncMetadataDao.KEY_HC_TOKEN_BODY))
            .isEqualTo("body-token-3")
    }

    @Test
    fun `expired token falls back to a bounded lookback and refreshes the token`() = runTest {
        seedToken(
            HealthChangeGroup.BODY,
            "stale-token",
            HealthConnectPermissions.READ_WEIGHT,
            HealthConnectPermissions.READ_BODY_FAT,
        )
        gateway.enqueue(
            HealthChangeGroup.BODY,
            HealthChangePage(emptyList(), null, expired = true),
        )
        gateway.weights = listOf(weight("w7", 79.5))

        manager.syncNow()

        assertThat(db.trackingDao().weightFor(epochDay)!!.clientRecordId).isEqualTo("w7")
        assertThat(db.syncMetadataDao().value(SyncMetadataDao.KEY_HC_TOKEN_BODY))
            .isEqualTo("fresh-body-token")
    }

    @Test
    fun `newly granted types trigger a backfill instead of a stale token`() = runTest {
        // The token was created when only weight was granted; body fat is new.
        seedToken(
            HealthChangeGroup.BODY,
            "body-token-1",
            HealthConnectPermissions.READ_WEIGHT,
        )
        gateway.enqueue(
            HealthChangeGroup.BODY,
            HealthChangePage(
                listOf(HealthChange.Upsert(weight("delta", 70.0))),
                "body-token-2",
                false,
            ),
        )
        gateway.weights = listOf(weight("w9", 79.5))

        manager.syncNow()

        // The token was discarded, so the delta page was never consumed.
        assertThat(gateway.changeCalls).isEmpty()
        assertThat(db.trackingDao().weightFor(epochDay)!!.clientRecordId).isEqualTo("w9")
        assertThat(db.syncMetadataDao().value(SyncMetadataDao.KEY_HC_TOKEN_BODY))
            .isEqualTo("fresh-body-token")
        assertThat(db.syncMetadataDao().value(SyncMetadataDao.KEY_HC_TOKEN_BODY_TYPES))
            .isEqualTo(
                listOf(
                    HealthConnectPermissions.READ_BODY_FAT,
                    HealthConnectPermissions.READ_WEIGHT,
                ).sorted().joinToString(","),
            )
    }

    @Test
    fun `background sync without background permission skips the pull`() = runTest {
        gateway.permissions = HealthConnectPermissions.ALL_PERMISSIONS
        gateway.exercises = listOf(exercise("run-background"))

        val report = manager.syncNow(background = true)

        assertThat(report.skippedReason).contains("Background read permission")
        assertThat(gateway.readCalls).isEqualTo(0)
        assertThat(gateway.changeCalls).isEmpty()
        assertThat(db.trackingDao().exerciseFor(epochDay)).isEmpty()
    }

    @Test
    fun `security exceptions become report errors instead of crashes`() = runTest {
        gateway.throwOnInsert = SecurityException("write denied")
        gateway.exercises = listOf(exercise("run-1"))
        gateway.throwOnRead = SecurityException("read denied")
        db.diaryDao().upsert(diaryEntry())

        val report = manager.syncNow()

        assertThat(report.errors.any { it.contains("write denied") }).isTrue()
        assertThat(report.errors.any { it.contains("Health Connect write failed") }).isTrue()
    }

    @Test
    fun `delta read failures are surfaced and leave the token untouched`() = runTest {
        seedToken(
            HealthChangeGroup.FITNESS,
            "fitness-token-1",
            HealthConnectPermissions.READ_EXERCISE,
            HealthConnectPermissions.READ_ACTIVE_CALORIES,
            HealthConnectPermissions.READ_TOTAL_CALORIES,
            HealthConnectPermissions.READ_STEPS,
        )
        gateway.throwOnChanges = SecurityException("changes denied")

        val report = manager.syncNow()

        assertThat(report.errors.any { it.contains("delta read") }).isTrue()
        assertThat(db.syncMetadataDao().value(SyncMetadataDao.KEY_HC_TOKEN_FITNESS))
            .isEqualTo("fitness-token-1")
    }

    @Test
    fun `missing read permission degrades one group only`() = runTest {
        gateway.permissions = HealthConnectPermissions.ALL_PERMISSIONS -
            HealthConnectPermissions.READ_STEPS
        gateway.steps = listOf(steps("step-1", 2_000))
        seedToken(
            HealthChangeGroup.BODY,
            "body-token-1",
            HealthConnectPermissions.READ_WEIGHT,
            HealthConnectPermissions.READ_BODY_FAT,
        )
        gateway.enqueue(
            HealthChangeGroup.BODY,
            HealthChangePage(
                listOf(HealthChange.Upsert(weight("w1", 80.0))),
                "body-token-2",
                false,
            ),
        )

        val report = manager.syncNow()

        // The body group still imports even though steps cannot be read.
        assertThat(db.trackingDao().weightFor(epochDay)!!.clientRecordId).isEqualTo("w1")
        assertThat(report.skippedReason).isNull()
        assertThat(db.trackingDao().stepsFor(epochDay)).isNull()
    }

    @Test
    fun `deleteLocal forwards deterministic ids only when permitted`() = runTest {
        val deleted = manager.deleteLocal(
            HealthConnectRecordKind.NUTRITION,
            listOf("diary_entry-1"),
        )

        assertThat(deleted).isTrue()
        assertThat(gateway.deletions).contains(
            HealthConnectRecordKind.NUTRITION to listOf("diary_entry-1"),
        )

        gateway.permissions = emptySet()
        assertThat(
            manager.deleteLocal(HealthConnectRecordKind.HYDRATION, listOf("water_1")),
        ).isFalse()
    }

    @Test
    fun `report is persisted for the sync centre`() = runTest {
        seedProfile()
        db.diaryDao().upsert(diaryEntry())

        val report = manager.syncNow()

        assertThat(db.syncMetadataDao().value(SyncMetadataDao.KEY_HC_LAST_SYNC_AT))
            .isEqualTo(clock.nowMillis().toString())
        assertThat(db.syncMetadataDao().value(SyncMetadataDao.KEY_HC_LAST_PUSHED))
            .isEqualTo(report.pushed.toString())
    }
}
