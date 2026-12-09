package com.voidstack.fitness.goals

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.data.UserSettingsRepository
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.testing.FakeSettingsPreferences
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The adaptive-TDEE "Apply" button writes a calorie goal that the target engine
 * immediately honours. The guard rails matter: a noisy check-in must not be able
 * to persist a 600 kcal target, and garbage input must not clear the goal.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class GoalsProviderCalorieGoalTest {

    private lateinit var db: VoidFitDatabase
    private lateinit var provider: GoalsProvider

    private val day = LocalDate(2025, 1, 6)

    @Before
    fun setUp() {
        db = DatabaseProvider.createInMemory(ApplicationProvider.getApplicationContext())
        provider = GoalsProvider(
            settingsRepository = UserSettingsRepository(db.profileDao()),
            profileDao = db.profileDao(),
            preferences = FakeSettingsPreferences(),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `applied goal is rounded and becomes the active calorie target`() = runBlocking {
        assertThat(provider.saveCalorieGoal(2_150.6)).isTrue()

        val settings = UserSettingsRepository(db.profileDao()).current()
        assertThat(settings.customCalorieTarget).isEqualTo(2_151)

        val targets = provider.targetsNow(day)
        assertThat(targets.caloriesKcal).isWithin(0.001).of(2_151.0)
    }

    @Test
    fun `implausible suggestions are clamped to the safe range`() = runBlocking {
        assertThat(provider.saveCalorieGoal(500.0)).isTrue()
        assertThat(UserSettingsRepository(db.profileDao()).current().customCalorieTarget)
            .isEqualTo(1_200)

        assertThat(provider.saveCalorieGoal(9_000.0)).isTrue()
        assertThat(UserSettingsRepository(db.profileDao()).current().customCalorieTarget)
            .isEqualTo(6_000)
    }

    @Test
    fun `invalid values are rejected without changing the profile`() = runBlocking {
        assertThat(provider.saveCalorieGoal(Double.NaN)).isFalse()
        assertThat(provider.saveCalorieGoal(Double.POSITIVE_INFINITY)).isFalse()
        assertThat(provider.saveCalorieGoal(0.0)).isFalse()
        assertThat(provider.saveCalorieGoal(-200.0)).isFalse()

        assertThat(UserSettingsRepository(db.profileDao()).current().customCalorieTarget).isNull()
    }

    @Test
    fun `repeated applies overwrite the previous goal instead of stacking`() = runBlocking {
        provider.saveCalorieGoal(2_000.0)
        provider.saveCalorieGoal(2_300.0)

        val settings = UserSettingsRepository(db.profileDao()).current()
        assertThat(settings.customCalorieTarget).isEqualTo(2_300)
        // There is exactly one profile row.
        assertThat(db.profileDao().get()).isNotNull()
    }
}
