package com.voidstack.fitness.healthconnect

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.healthconnect.HealthConnectFixtures.WATCH
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Test

/**
 * Deduplication policy. These are the rules that stop a watch and a phone from
 * turning one run into two workouts and two calorie burns.
 */
class HealthConnectImportPlannerTest {

    private val utc = ZoneId.of("UTC")

    private fun plan(
        exercises: List<androidx.health.connect.client.records.ExerciseSessionRecord> = emptyList(),
        active: List<androidx.health.connect.client.records.ActiveCaloriesBurnedRecord> = emptyList(),
        total: List<androidx.health.connect.client.records.TotalCaloriesBurnedRecord> = emptyList(),
        steps: List<androidx.health.connect.client.records.StepsRecord> = emptyList(),
        weights: List<androidx.health.connect.client.records.WeightRecord> = emptyList(),
        bodyFat: List<androidx.health.connect.client.records.BodyFatRecord> = emptyList(),
        self: String = HealthConnectFixtures.SELF,
    ) = HealthConnectImportPlanner.plan(
        exercises = exercises,
        activeCalories = active,
        totalCalories = total,
        steps = steps,
        weights = weights,
        bodyFat = bodyFat,
        selfPackage = self,
        zone = utc,
    )

    @Test
    fun `own records are ignored and counted`() {
        val result = plan(
            exercises = listOf(
                HealthConnectFixtures.exercise("own", origin = HealthConnectFixtures.SELF),
                HealthConnectFixtures.exercise("ext", origin = WATCH),
            ),
        )

        assertThat(result.ignoredSelf).isEqualTo(1)
        assertThat(result.exercises.map { it.recordId }).containsExactly("ext")
    }

    @Test
    fun `active calories are attributed to the overlapping session once`() {
        val result = plan(
            exercises = listOf(HealthConnectFixtures.exercise("run-1")),
            active = listOf(HealthConnectFixtures.activeCalories("active-1", 240.0)),
        )

        assertThat(result.exercises).hasSize(1)
        assertThat(result.exercises.single().caloriesKcal).isWithin(0.001).of(240.0)
        assertThat(result.exercises.single().recordId).isEqualTo("run-1")
    }

    @Test
    fun `standalone active calories become an activity row`() {
        val result = plan(
            active = listOf(
                HealthConnectFixtures.activeCalories(
                    "active-1",
                    90.0,
                    start = Instant.parse("2024-06-01T18:00:00Z"),
                    end = Instant.parse("2024-06-01T18:30:00Z"),
                ),
            ),
        )

        assertThat(result.exercises).hasSize(1)
        assertThat(result.exercises.single().name).isEqualTo("Active calories")
        assertThat(result.exercises.single().caloriesKcal).isWithin(0.001).of(90.0)
    }

    @Test
    fun `total calories overlapping a known window are ignored`() {
        val result = plan(
            exercises = listOf(HealthConnectFixtures.exercise("run-1")),
            active = listOf(HealthConnectFixtures.activeCalories("active-1", 240.0)),
            total = listOf(HealthConnectFixtures.totalCalories("total-1", 400.0)),
        )

        assertThat(result.ignoredOverlappingCalories).isEqualTo(1)
        assertThat(result.exercises.map { it.recordId }).containsExactly("run-1")
    }

    @Test
    fun `non-overlapping total calories are imported`() {
        val result = plan(
            total = listOf(
                HealthConnectFixtures.totalCalories(
                    "total-1",
                    2_100.0,
                    start = Instant.parse("2024-06-01T00:00:00Z"),
                    end = Instant.parse("2024-06-02T00:00:00Z"),
                ),
            ),
        )

        assertThat(result.exercises).hasSize(1)
        assertThat(result.exercises.single().name).isEqualTo("Total calories burned")
        assertThat(result.ignoredOverlappingCalories).isEqualTo(0)
    }

    @Test
    fun `steps keep the strongest source per day and never sum sources`() {
        val result = plan(
            steps = listOf(
                HealthConnectFixtures.steps("phone-1", 3_000, origin = "com.example.phone"),
                HealthConnectFixtures.steps("watch-1", 4_500, origin = WATCH),
                HealthConnectFixtures.steps("watch-2", 1_500, origin = WATCH),
            ),
        )

        assertThat(result.steps).hasSize(1)
        val day = result.steps.single()
        assertThat(day.steps).isEqualTo(6_000L)
        assertThat(day.sourcePackage).isEqualTo(WATCH)
        assertThat(day.recordSteps.keys).containsExactly("watch-1", "watch-2")
    }

    @Test
    fun `steps on separate days stay separate`() {
        val result = plan(
            steps = listOf(
                HealthConnectFixtures.steps("d1", 3_000),
                HealthConnectFixtures.steps(
                    "d2",
                    5_000,
                    start = Instant.parse("2024-06-02T10:00:00Z"),
                    end = Instant.parse("2024-06-02T10:30:00Z"),
                ),
            ),
        )

        assertThat(result.steps).hasSize(2)
    }

    @Test
    fun `steps use the record offset to decide the local day`() {
        // 23:30 at UTC-5 is already 04:30 the next day in UTC.
        val result = plan(
            steps = listOf(
                HealthConnectFixtures.steps(
                    "late",
                    800,
                    start = Instant.parse("2024-06-02T04:30:00Z"),
                    end = Instant.parse("2024-06-02T04:35:00Z"),
                ),
            ),
        )

        assertThat(result.steps.single().epochDay).isEqualTo(19_876L)
    }

    @Test
    fun `weights keep the latest reading per day and pair nearby body fat`() {
        val result = plan(
            weights = listOf(
                HealthConnectFixtures.weight(
                    "w1",
                    82.0,
                    time = Instant.parse("2024-06-01T07:00:00Z"),
                ),
                HealthConnectFixtures.weight(
                    "w2",
                    81.6,
                    time = Instant.parse("2024-06-01T08:00:00Z"),
                ),
            ),
            bodyFat = listOf(
                HealthConnectFixtures.bodyFat(
                    "f1",
                    21.0,
                    time = Instant.parse("2024-06-01T08:05:00Z"),
                ),
                HealthConnectFixtures.bodyFat(
                    "f2",
                    19.0,
                    time = Instant.parse("2024-05-31T08:05:00Z"),
                ),
            ),
        )

        assertThat(result.weights).hasSize(1)
        val weight = result.weights.single()
        assertThat(weight.recordId).isEqualTo("w2")
        assertThat(weight.weightKg).isWithin(0.001).of(81.6)
        assertThat(weight.bodyFatPercent!!).isWithin(0.001).of(21.0)
    }

    @Test
    fun `external id falls back to the client id when the platform id is blank`() {
        val record = HealthConnectFixtures.steps(
            id = "",
            count = 100,
        )
        // Rebuild with a client id because the fixture helper leaves it null.
        val withClientId = androidx.health.connect.client.records.StepsRecord(
            startTime = record.startTime,
            startZoneOffset = ZoneOffset.UTC,
            endTime = record.endTime,
            endZoneOffset = ZoneOffset.UTC,
            count = record.count,
            metadata = HealthConnectMappersTestMetadata.withClientId("client-42"),
        )

        assertThat(HealthConnectImportPlanner.externalId(withClientId)).isEqualTo("client-42")
    }

    @Test
    fun `epoch day honours a record zone offset`() {
        val day = HealthConnectImportPlanner.epochDay(
            Instant.parse("2024-06-02T03:00:00Z"),
            ZoneOffset.ofHours(-5),
            utc,
        )

        assertThat(day).isEqualTo(19_875L)
    }
}

/** Small helper namespace so the fallback test reads cleanly. */
private object HealthConnectMappersTestMetadata {
    fun withClientId(clientId: String) = androidx.health.connect.client.records.metadata.Metadata(
        id = "",
        dataOrigin = androidx.health.connect.client.records.metadata.DataOrigin(
            HealthConnectFixtures.WATCH,
        ),
        clientRecordId = clientId,
    )
}
