package com.voidstack.fitness.data

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.domain.model.ActivityLevel
import com.voidstack.fitness.domain.model.Sex
import com.voidstack.fitness.domain.model.UnitSystem
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The single profile row through the repository.
 *
 * "No row" must mean coherent defaults, never null and never a crash, because
 * every screen renders from this before onboarding has run.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UserSettingsRepositoryTest {

    private lateinit var db: VoidFitDatabase
    private lateinit var repository: UserSettingsRepository

    @Before
    fun setUp() {
        db = DatabaseProvider.createInMemory(ApplicationProvider.getApplicationContext())
        repository = UserSettingsRepository(db.profileDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `a missing row reads as defaults`() = runTest {
        val current = repository.current()

        assertThat(current.onboardingCompleted).isFalse()
        assertThat(current.waterGoalMl).isEqualTo(2000)
        assertThat(current.profile.unitSystem).isEqualTo(UnitSystem.METRIC)
        assertThat(current.macroSplit.protein).isWithin(0.001).of(0.30)
    }

    @Test
    fun `save and read round trip every field`() = runTest {
        val settings = UserSettings.defaults().copy(
            profile = UserSettings.defaults().profile.copy(
                sex = Sex.FEMALE,
                ageYears = 34,
                heightCm = 165.0,
                weightKg = 61.5,
                activityLevel = ActivityLevel.MODERATELY_ACTIVE,
            ),
            goalType = com.voidstack.fitness.domain.model.GoalType.LOSE,
            weeklyRateKg = -0.5,
            waterGoalMl = 2750,
            netCarbsMode = true,
            customCalorieTarget = 1800,
        )

        repository.save(settings, now = 1_000L)
        val read = repository.current()

        assertThat(read.profile.sex).isEqualTo(Sex.FEMALE)
        assertThat(read.profile.ageYears).isEqualTo(34)
        assertThat(read.profile.weightKg).isWithin(0.001).of(61.5)
        assertThat(read.goalType).isEqualTo(com.voidstack.fitness.domain.model.GoalType.LOSE)
        assertThat(read.weeklyRateKg).isWithin(0.001).of(-0.5)
        assertThat(read.waterGoalMl).isEqualTo(2750)
        assertThat(read.netCarbsMode).isTrue()
        assertThat(read.customCalorieTarget).isEqualTo(1800)
    }

    @Test
    fun `completeOnboarding flips the persisted flag`() = runTest {
        repository.completeOnboarding(UserSettings.defaults(), now = 2_000L)

        assertThat(repository.current().onboardingCompleted).isTrue()
    }

    @Test
    fun `createdAt survives a re-save`() = runTest {
        repository.save(UserSettings.defaults().copy(waterGoalMl = 1500), now = 5_000L)
        val firstCreatedAt = db.profileDao().get()!!.createdAt

        repository.save(UserSettings.defaults().copy(waterGoalMl = 3000), now = 9_000L)
        val secondCreatedAt = db.profileDao().get()!!.createdAt

        assertThat(firstCreatedAt).isEqualTo(5_000L)
        assertThat(secondCreatedAt).isEqualTo(5_000L)
        assertThat(repository.current().waterGoalMl).isEqualTo(3000)
    }
}
