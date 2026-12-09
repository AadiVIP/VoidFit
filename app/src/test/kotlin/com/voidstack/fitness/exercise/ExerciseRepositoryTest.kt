package com.voidstack.fitness.exercise

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.domain.calc.ActivityIntensity
import com.voidstack.fitness.domain.calc.ExerciseCalculator
import com.voidstack.fitness.domain.calc.StrengthExercise
import com.voidstack.fitness.domain.calc.StrengthSession
import com.voidstack.fitness.domain.calc.StrengthSet
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Exercise logging against real SQLite.
 *
 * The interesting failures here are silent: a manual override that loses to the
 * MET formula, a steps row counted as a workout, a strength session stored
 * without its sets. Each test asserts the persisted row, not just the returned
 * model.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExerciseRepositoryTest {

    private lateinit var db: VoidFitDatabase
    private lateinit var repository: ExerciseRepository

    private val day = LocalDate(2025, 1, 6)

    @Before
    fun setUp() {
        db = DatabaseProvider.createInMemory(ApplicationProvider.getApplicationContext())
        repository = ExerciseRepository(db.trackingDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `cardio burn uses the MET formula and the supplied weight`() = runTest {
        val logged = repository.logCardio(
            date = day,
            intensity = ActivityIntensity.RUNNING_10KMH,
            minutes = 30.0,
            weightKg = 82.0,
            now = 1_000L,
        )

        val expected = ExerciseCalculator.cardioBurn(
            com.voidstack.fitness.domain.calc.CardioSession(
                intensity = ActivityIntensity.RUNNING_10KMH,
                minutes = 30.0,
            ),
            82.0,
        )
        assertThat(logged).isNotNull()
        assertThat(logged!!.caloriesKcal).isWithin(0.001).of(expected.caloriesKcal)
        assertThat(logged.calorieSource).isEqualTo("MET")
        assertThat(logged.met).isWithin(0.001).of(ActivityIntensity.RUNNING_10KMH.met)

        val stored = db.trackingDao().exerciseFor(day.toEpochDays().toLong()).single()
        assertThat(stored.caloriesKcal).isWithin(0.001).of(expected.caloriesKcal)
        assertThat(stored.type).isEqualTo("CARDIO")
    }

    @Test
    fun `manual calories override the formula when plausible`() = runTest {
        val logged = repository.logCardio(
            date = day,
            intensity = ActivityIntensity.WALKING_SLOW,
            minutes = 20.0,
            weightKg = 70.0,
            manualCalories = 350.0,
            now = 1_000L,
        )

        assertThat(logged).isNotNull()
        assertThat(logged!!.caloriesKcal).isWithin(0.001).of(350.0)
        assertThat(logged.calorieSource).isEqualTo("MANUAL_OVERRIDE")
    }

    @Test
    fun `implausible manual calories fall back to the formula`() = runTest {
        val logged = repository.logCardio(
            date = day,
            intensity = ActivityIntensity.WALKING_SLOW,
            minutes = 20.0,
            weightKg = 70.0,
            manualCalories = 99_999.0,
            now = 1_000L,
        )

        val expected = ExerciseCalculator.cardioBurn(
            com.voidstack.fitness.domain.calc.CardioSession(
                intensity = ActivityIntensity.WALKING_SLOW,
                minutes = 20.0,
            ),
            70.0,
        )
        assertThat(logged).isNotNull()
        assertThat(logged!!.caloriesKcal).isWithin(0.001).of(expected.caloriesKcal)
        assertThat(logged.calorieSource).isEqualTo("MET")
    }

    @Test
    fun `zero duration and zero weight are rejected`() = runTest {
        assertThat(
            repository.logCardio(day, ActivityIntensity.YOGA, 0.0, 70.0),
        ).isNull()
        assertThat(
            repository.logCardio(day, ActivityIntensity.YOGA, 30.0, 0.0),
        ).isNull()
        assertThat(db.trackingDao().exerciseFor(day.toEpochDays().toLong())).isEmpty()
    }

    @Test
    fun `strength session stores working volume and set details`() = runTest {
        val session = StrengthSession(
            exercises = listOf(
                StrengthExercise(
                    name = "Back squat",
                    sets = listOf(
                        StrengthSet(reps = 5, weightKg = 60.0, isWarmup = true),
                        StrengthSet(reps = 5, weightKg = 100.0),
                        StrengthSet(reps = 5, weightKg = 100.0),
                    ),
                ),
            ),
            minutes = 45.0,
        )

        val logged = repository.logStrength(
            date = day,
            session = session,
            weightKg = 80.0,
            now = 1_000L,
        )

        assertThat(logged).isNotNull()
        // Warm-up sets do not count toward volume: 2 × 5 × 100 kg.
        assertThat(logged!!.totalVolumeKg).isWithin(0.001).of(1_000.0)
        assertThat(logged.strengthDetails).isNotNull()
        assertThat(logged.strengthDetails!!.exercises.single().sets).hasSize(3)
        assertThat(logged.name).isEqualTo("Back squat")

        val stored = db.trackingDao().exerciseFor(day.toEpochDays().toLong()).single()
        assertThat(stored.totalVolumeKg).isWithin(0.001).of(1_000.0)
        assertThat(stored.detailsJson).contains("Back squat")
    }

    @Test
    fun `empty strength session is rejected`() = runTest {
        val empty = StrengthSession(
            exercises = listOf(StrengthExercise(name = "Bench", sets = emptyList())),
            minutes = 30.0,
        )
        assertThat(repository.logStrength(day, empty, 80.0)).isNull()

        val warmupsOnly = StrengthSession(
            exercises = listOf(
                StrengthExercise(
                    name = "Bench",
                    sets = listOf(StrengthSet(reps = 10, weightKg = 20.0, isWarmup = true)),
                ),
            ),
            minutes = 30.0,
        )
        assertThat(repository.logStrength(day, warmupsOnly, 80.0)).isNull()
    }

    @Test
    fun `steps update one row per day and are excluded from calorie burn`() = runTest {
        val epochDay = day.toEpochDays().toLong()
        repository.setSteps(day, steps = 4_000, weightKg = 80.0, now = 1_000L)
        repository.setSteps(day, steps = 6_500, weightKg = 80.0, now = 2_000L)

        val steps = repository.steps(day)
        assertThat(steps).isNotNull()
        assertThat(steps!!.isSteps).isTrue()
        assertThat(steps.stepCount).isEqualTo(6_500L)

        assertThat(db.trackingDao().exerciseFor(epochDay)).hasSize(1)

        repository.logCardio(
            date = day,
            intensity = ActivityIntensity.CYCLING_MODERATE,
            minutes = 25.0,
            weightKg = 80.0,
            now = 3_000L,
        )
        val cardio = db.trackingDao().exerciseFor(epochDay).first { it.type == "CARDIO" }

        // The sum excludes STEPS; only the cycling session contributes.
        val burn = db.trackingDao().exerciseCaloriesFor(epochDay)
        assertThat(burn).isWithin(0.001).of(cardio.caloriesKcal)
    }

    @Test
    fun `zero steps clears the row instead of storing a zero`() = runTest {
        repository.setSteps(day, steps = 5_000, weightKg = 80.0, now = 1_000L)
        assertThat(repository.steps(day)).isNotNull()

        assertThat(repository.setSteps(day, steps = 0, weightKg = 80.0)).isTrue()
        assertThat(repository.steps(day)).isNull()
        assertThat(db.trackingDao().exerciseFor(day.toEpochDays().toLong())).isEmpty()
    }
}
