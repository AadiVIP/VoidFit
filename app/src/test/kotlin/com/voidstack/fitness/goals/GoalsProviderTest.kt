package com.voidstack.fitness.goals

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.data.AppPreferences
import com.voidstack.fitness.data.UserSettingsRepository
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.database.mapper.DayGoalOverride
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.domain.model.ActivityLevel
import com.voidstack.fitness.domain.model.Sex
import com.voidstack.fitness.domain.model.UserProfile
import com.voidstack.fitness.testing.FakeSettingsPreferences
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The live read side of goals: one date, a date range, and overrides.
 *
 * These matter because the dashboard, diary and progress tab all ask different
 * questions of the same data. If [GoalsProvider] answers them inconsistently,
 * two screens show two budgets on the same day.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class GoalsProviderTest {

    private lateinit var db: VoidFitDatabase
    private lateinit var repository: UserSettingsRepository
    private lateinit var preferences: FakeSettingsPreferences
    private lateinit var provider: GoalsProvider

    private val monday = LocalDate(2024, 12, 2)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = DatabaseProvider.createInMemory(context)
        repository = UserSettingsRepository(db.profileDao())
        preferences = FakeSettingsPreferences()
        provider = GoalsProvider(repository, db.profileDao(), preferences)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seed(customCalories: Int = 2000) {
        repository.save(
            UserSettings.defaults().copy(
                profile = UserProfile(
                    sex = Sex.MALE,
                    ageYears = 30,
                    heightCm = 178.0,
                    weightKg = 80.0,
                    activityLevel = ActivityLevel.MODERATELY_ACTIVE,
                ),
                customCalorieTarget = customCalories,
            ),
        )
    }

    @Test
    fun `targetsNow follows the saved profile`() = runTest {
        seed()
        assertThat(provider.targetsNow(monday).caloriesKcal).isEqualTo(2000.0)
    }

    @Test
    fun `a day override wins and clearing it restores the base`() = runTest {
        seed()

        provider.setDayOverride(
            DayGoalOverride(
                id = "ovr",
                date = monday,
                caloriesKcal = 1700.0,
                proteinG = 130.0,
                carbsG = null,
                fatG = null,
                note = "rest day",
                createdAt = 0,
            ),
        )
        val overridden = provider.targetsNow(monday)
        assertThat(overridden.caloriesKcal).isEqualTo(1700.0)
        assertThat(overridden.proteinG).isEqualTo(130.0)
        assertThat(provider.dayOverride(monday)?.note).isEqualTo("rest day")

        provider.clearDayOverride(monday)
        assertThat(provider.targetsNow(monday).caloriesKcal).isEqualTo(2000.0)
        assertThat(provider.dayOverride(monday)).isNull()
    }

    @Test
    fun `an override for one date does not leak into another`() = runTest {
        seed()
        provider.setDayOverride(
            DayGoalOverride(
                id = "ovr",
                date = monday,
                caloriesKcal = 1500.0,
                proteinG = null,
                carbsG = null,
                fatG = null,
                note = null,
                createdAt = 0,
            ),
        )

        assertThat(provider.targetsNow(monday).caloriesKcal).isEqualTo(1500.0)
        assertThat(provider.targetsNow(monday.plusDays(1)).caloriesKcal).isEqualTo(2000.0)
    }

    @Test
    fun `targetsRange is inclusive and reads each override exactly once`() = runTest {
        seed()
        provider.setDayOverride(
            DayGoalOverride(
                id = "ovr",
                date = monday.plusDays(3),
                caloriesKcal = 1600.0,
                proteinG = null,
                carbsG = null,
                fatG = null,
                note = null,
                createdAt = 0,
            ),
        )

        val range = provider.targetsRange(monday, monday.plusDays(6))

        assertThat(range).hasSize(7)
        assertThat(range.keys.first()).isEqualTo(monday)
        assertThat(range.keys.last()).isEqualTo(monday.plusDays(6))
        assertThat(range[monday.plusDays(3)]!!.caloriesKcal).isEqualTo(1600.0)
        assertThat(range[monday]!!.caloriesKcal).isEqualTo(2000.0)
    }

    @Test
    fun `weekday cycling preserves the weekly total across a range`() = runTest {
        seed()
        preferences.setWeekdayMultipliers(mapOf(DayOfWeek.WEDNESDAY to 0.8))

        val range = provider.targetsRange(monday, monday.plusDays(6))
        val average = range.values.map { it.caloriesKcal }.average()
        val wednesday = range[monday.plusDays(2)]!!.caloriesKcal
        val tuesday = range[monday.plusDays(1)]!!.caloriesKcal

        assertThat(average).isWithin(0.001).of(2000.0)
        assertThat(wednesday).isLessThan(2000.0)
        assertThat(tuesday).isGreaterThan(2000.0)
    }

    @Test
    fun `quick setters persist without touching the rest of the profile`() = runTest {
        seed()

        provider.saveWaterGoal(3000)
        provider.saveNetCarbs(true)
        val settings = repository.current()

        assertThat(settings.waterGoalMl).isEqualTo(3000)
        assertThat(settings.netCarbsMode).isTrue()
        assertThat(settings.customCalorieTarget).isEqualTo(2000)
        assertThat(settings.profile.sex).isEqualTo(Sex.MALE)
        assertThat(provider.targetsNow(monday).waterGoalMl).isEqualTo(3000)
    }

    @Test
    fun `water goal setter clamps nonsense`() = runTest {
        seed()
        provider.saveWaterGoal(-5)
        assertThat(repository.current().waterGoalMl).isEqualTo(250)
    }
}

private fun LocalDate.plusDays(days: Int): LocalDate =
    LocalDate.fromEpochDays(toEpochDays() + days)
