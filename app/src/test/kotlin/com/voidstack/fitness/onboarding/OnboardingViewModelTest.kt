package com.voidstack.fitness.onboarding

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.data.UserSettingsRepository
import com.voidstack.fitness.database.mapper.DashboardPreset
import com.voidstack.fitness.database.mapper.ThemeMode
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.domain.calc.MacroMode
import com.voidstack.fitness.domain.model.ActivityLevel
import com.voidstack.fitness.domain.model.BmrFormula
import com.voidstack.fitness.domain.model.GoalType
import com.voidstack.fitness.domain.model.Sex
import com.voidstack.fitness.domain.model.UserProfile
import com.voidstack.fitness.testing.FakeSettingsPreferences
import com.voidstack.fitness.testing.FixedClock
import com.voidstack.fitness.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coJustRun
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

/** Onboarding draft rules, prefill for editing, and the final save. */
class OnboardingViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val clock = FixedClock(millis = 1_733_011_200_000) // 2024-12-01T00:00Z

    private fun viewModel(
        repository: UserSettingsRepository,
        preferences: FakeSettingsPreferences = FakeSettingsPreferences(),
    ) = OnboardingViewModel(repository, preferences, clock)

    private fun defaults(): UserSettings = UserSettings.defaults()

    @Test
    fun `goal selection moves the weekly rate to a safe default`() {
        val repo = mockk<UserSettingsRepository>()
        coEvery { repo.current() } returns defaults()
        val vm = viewModel(repo)

        vm.setGoalType(GoalType.LOSE)
        assertThat(vm.state.value.weeklyRateKg).isEqualTo(-0.5)

        vm.setGoalType(GoalType.GAIN)
        assertThat(vm.state.value.weeklyRateKg).isEqualTo(0.25)

        vm.setGoalType(GoalType.MAINTAIN)
        assertThat(vm.state.value.weeklyRateKg).isEqualTo(0.0)
    }

    @Test
    fun `moving one macro percentage keeps the split at one hundred`() {
        val repo = mockk<UserSettingsRepository>()
        coEvery { repo.current() } returns defaults()
        val vm = viewModel(repo)

        vm.setMacroPercent(MacroAxis.PROTEIN, 40.0)

        val state = vm.state.value
        assertThat(state.proteinPct).isEqualTo(40.0)
        assertThat(state.percentSum).isWithin(0.001).of(100.0)
        // The untouched carbs:fat ratio (40:30) is preserved inside the 60% left.
        assertThat(state.carbsPct / (state.carbsPct + state.fatPct))
            .isWithin(0.001).of(4.0 / 7.0)
    }

    @Test
    fun `about-you setters clamp values into the supported range`() {
        val repo = mockk<UserSettingsRepository>()
        coEvery { repo.current() } returns defaults()
        val vm = viewModel(repo)

        vm.goTo(OnboardingStep.ABOUT_YOU)
        assertThat(vm.state.value.canAdvance()).isTrue()

        vm.setAge(9)
        assertThat(vm.state.value.ageYears).isEqualTo(13)

        vm.setAge(200)
        assertThat(vm.state.value.ageYears).isEqualTo(120)

        vm.setHeightCm(40.0)
        assertThat(vm.state.value.heightCm).isEqualTo(80.0)

        vm.setWeightKg(500.0)
        assertThat(vm.state.value.weightKg).isEqualTo(400.0)
        assertThat(vm.state.value.canAdvance()).isTrue()
    }

    @Test
    fun `water goal is clamped to the supported range`() {
        val repo = mockk<UserSettingsRepository>()
        coEvery { repo.current() } returns defaults()
        val vm = viewModel(repo)

        vm.setWaterGoal(100)
        assertThat(vm.state.value.waterGoalMl).isEqualTo(250)

        vm.setWaterGoal(99_999)
        assertThat(vm.state.value.waterGoalMl).isEqualTo(8000)
    }

    @Test
    fun `editing an existing profile prefills the wizard`() = runTest {
        val existing = defaults().copy(
            profile = UserProfile(
                sex = Sex.FEMALE,
                ageYears = 41,
                heightCm = 168.0,
                weightKg = 64.0,
                activityLevel = ActivityLevel.VERY_ACTIVE,
                preferredFormula = BmrFormula.KATCH_MCARDLE,
            ),
            onboardingCompleted = true,
            waterGoalMl = 3100,
            netCarbsMode = true,
        )
        val repo = mockk<UserSettingsRepository>()
        coEvery { repo.current() } returns existing

        val vm = viewModel(repo)
        advanceUntilIdle()

        val state = vm.state.value
        assertThat(state.ageYears).isEqualTo(41)
        assertThat(state.heightCm).isEqualTo(168.0)
        assertThat(state.weightKg).isEqualTo(64.0)
        assertThat(state.activityLevel).isEqualTo(ActivityLevel.VERY_ACTIVE)
        assertThat(state.waterGoalMl).isEqualTo(3100)
        assertThat(state.netCarbsMode).isTrue()
        assertThat(state.step).isEqualTo(OnboardingStep.WELCOME)
    }

    @Test
    fun `finish persists the draft and marks onboarding complete`() = runTest {
        val existing = defaults().copy(
            dashboardPreset = DashboardPreset.CARB_CONSCIOUS,
            themeMode = ThemeMode.DARK,
        )
        val repo = mockk<UserSettingsRepository>()
        coEvery { repo.current() } returns existing
        val saved = slot<UserSettings>()
        coJustRun { repo.completeOnboarding(capture(saved), any()) }
        val preferences = FakeSettingsPreferences()
        val vm = viewModel(repo, preferences)

        vm.setSex(Sex.MALE)
        vm.setAge(35)
        vm.setHeightCm(181.0)
        vm.setWeightKg(92.0)
        vm.setActivity(ActivityLevel.MODERATELY_ACTIVE)
        vm.setGoalType(GoalType.LOSE)
        vm.setWeeklyRate(-0.75)
        vm.setNetCarbs(true)
        vm.setWaterGoal(2800)
        vm.finish()
        advanceUntilIdle()

        assertThat(vm.completed.value).isTrue()
        assertThat(vm.state.value.saving).isFalse()
        assertThat(preferences.current.onboardingCompleted).isTrue()

        val written = saved.captured
        assertThat(written.profile.sex).isEqualTo(Sex.MALE)
        assertThat(written.profile.ageYears).isEqualTo(35)
        assertThat(written.profile.heightCm).isEqualTo(181.0)
        assertThat(written.profile.weightKg).isEqualTo(92.0)
        assertThat(written.goalType).isEqualTo(GoalType.LOSE)
        assertThat(written.weeklyRateKg).isWithin(0.0001).of(-0.75)
        assertThat(written.netCarbsMode).isTrue()
        assertThat(written.waterGoalMl).isEqualTo(2800)
        assertThat(written.onboardingCompleted).isTrue()
        // Settings the wizard does not own must not be reset.
        assertThat(written.dashboardPreset).isEqualTo(DashboardPreset.CARB_CONSCIOUS)
        assertThat(written.themeMode).isEqualTo(ThemeMode.DARK)
    }

    @Test
    fun `grams mode stores exactly the entered grams`() = runTest {
        val repo = mockk<UserSettingsRepository>()
        coEvery { repo.current() } returns defaults()
        val saved = slot<UserSettings>()
        coJustRun { repo.completeOnboarding(capture(saved), any()) }
        val vm = viewModel(repo)

        vm.setMacroMode(MacroMode.GRAMS)
        vm.setProteinGrams(170.0)
        vm.setCarbsGrams(180.0)
        vm.setFatGrams(55.0)
        vm.finish()
        advanceUntilIdle()

        assertThat(saved.captured.macroMode).isEqualTo(MacroMode.GRAMS)
        assertThat(saved.captured.proteinGrams).isEqualTo(170.0)
        assertThat(saved.captured.carbsGrams).isEqualTo(180.0)
        assertThat(saved.captured.fatGrams).isEqualTo(55.0)
    }

    @Test
    fun `percentage mode clears stale gram values`() = runTest {
        val repo = mockk<UserSettingsRepository>()
        coEvery { repo.current() } returns defaults().copy(
            proteinGrams = 150.0,
            carbsGrams = 200.0,
            fatGrams = 60.0,
        )
        val saved = slot<UserSettings>()
        coJustRun { repo.completeOnboarding(capture(saved), any()) }
        val vm = viewModel(repo)

        vm.setMacroMode(MacroMode.PERCENTAGE)
        vm.finish()
        advanceUntilIdle()

        assertThat(saved.captured.proteinGrams).isNull()
        assertThat(saved.captured.carbsGrams).isNull()
        assertThat(saved.captured.fatGrams).isNull()
    }

    @Test
    fun `a failed save keeps the wizard open with an error`() = runTest {
        val repo = mockk<UserSettingsRepository>()
        coEvery { repo.current() } returns defaults()
        coEvery { repo.completeOnboarding(any(), any()) } throws IllegalStateException("disk full")
        val vm = viewModel(repo)

        vm.finish()
        advanceUntilIdle()

        assertThat(vm.completed.value).isFalse()
        assertThat(vm.state.value.saving).isFalse()
        assertThat(vm.state.value.error).isEqualTo("disk full")
    }
}
