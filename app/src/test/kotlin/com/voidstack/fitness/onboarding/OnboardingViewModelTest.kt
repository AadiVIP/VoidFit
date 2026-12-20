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
import com.voidstack.fitness.domain.model.UnitSystem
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

    private fun repoWithDefaults(): UserSettingsRepository {
        val repo = mockk<UserSettingsRepository>()
        coEvery { repo.current() } returns defaults()
        return repo
    }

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
    fun `clearing age to empty then typing 1 then 18 never snaps back`() {
        val vm = viewModel(repoWithDefaults())
        vm.goTo(OnboardingStep.ABOUT_YOU)

        vm.setAgeInput("")
        assertThat(vm.state.value.ageInput).isEmpty()
        assertThat(vm.state.value.ageYears).isNull()
        assertThat(vm.state.value.ageError).isNotNull()
        assertThat(vm.state.value.canAdvance()).isFalse()

        // "1" is out of range, but it is what the user typed on the way to "18".
        vm.setAgeInput("1")
        assertThat(vm.state.value.ageInput).isEqualTo("1")
        assertThat(vm.state.value.ageYears).isEqualTo(1)
        assertThat(vm.state.value.ageError).isNotNull()
        assertThat(vm.state.value.canAdvance()).isFalse()

        vm.setAgeInput("18")
        assertThat(vm.state.value.ageInput).isEqualTo("18")
        assertThat(vm.state.value.ageYears).isEqualTo(18)
        assertThat(vm.state.value.ageError).isNull()
        assertThat(vm.state.value.canAdvance()).isTrue()
    }

    @Test
    fun `inserting a digit into age keeps 183 rather than clamping to 120`() {
        val vm = viewModel(repoWithDefaults())
        vm.goTo(OnboardingStep.ABOUT_YOU)

        vm.setAgeInput("13")
        vm.setAgeInput("183")

        val state = vm.state.value
        assertThat(state.ageInput).isEqualTo("183")
        assertThat(state.ageYears).isEqualTo(183)
        assertThat(state.ageError).isNotNull()
        assertThat(state.canAdvance()).isFalse()
    }

    @Test
    fun `age input filters non-digits and caps at three characters`() {
        val vm = viewModel(repoWithDefaults())
        vm.goTo(OnboardingStep.ABOUT_YOU)

        vm.setAgeInput("1a8")
        assertThat(vm.state.value.ageInput).isEqualTo("18")

        vm.setAgeInput("1834")
        assertThat(vm.state.value.ageInput).isEqualTo("183")
    }

    @Test
    fun `height and weight drafts are never rewritten mid-typing`() {
        val vm = viewModel(repoWithDefaults())
        vm.goTo(OnboardingStep.ABOUT_YOU)

        vm.setHeightInput("")
        assertThat(vm.state.value.heightInput).isEmpty()
        assertThat(vm.state.value.heightError).isNotNull()
        assertThat(vm.state.value.canAdvance()).isFalse()

        vm.setHeightInput("2")
        assertThat(vm.state.value.heightInput).isEqualTo("2")
        assertThat(vm.state.value.heightError).isNotNull()

        vm.setHeightInput("270")
        assertThat(vm.state.value.heightInput).isEqualTo("270")
        assertThat(vm.state.value.heightError).isNotNull()
        assertThat(vm.state.value.canAdvance()).isFalse()

        vm.setHeightInput("175")
        assertThat(vm.state.value.heightError).isNull()

        vm.setWeightInput("")
        assertThat(vm.state.value.weightInput).isEmpty()
        assertThat(vm.state.value.weightError).isNotNull()

        vm.setWeightInput("500")
        assertThat(vm.state.value.weightInput).isEqualTo("500")
        assertThat(vm.state.value.weightKg).isEqualTo(500.0)
        assertThat(vm.state.value.weightError).isNotNull()
        assertThat(vm.state.value.canAdvance()).isFalse()

        // A trailing decimal point is a valid intermediate, not something to eat.
        vm.setWeightInput("70.")
        assertThat(vm.state.value.weightInput).isEqualTo("70.")
        assertThat(vm.state.value.weightKg).isEqualTo(70.0)
        assertThat(vm.state.value.weightError).isNull()
        assertThat(vm.state.value.canAdvance()).isTrue()
    }

    @Test
    fun `optional body fat keeps an out-of-range draft and blocks continue`() {
        val vm = viewModel(repoWithDefaults())
        vm.goTo(OnboardingStep.ABOUT_YOU)

        vm.setBodyFatInput("")
        assertThat(vm.state.value.bodyFatError).isNull()
        assertThat(vm.state.value.canAdvance()).isTrue()

        vm.setBodyFatInput("90")
        assertThat(vm.state.value.bodyFatInput).isEqualTo("90")
        assertThat(vm.state.value.bodyFatError).isNotNull()
        assertThat(vm.state.value.canAdvance()).isFalse()
    }

    @Test
    fun `target weight, custom calories and macro grams do not clamp`() {
        val vm = viewModel(repoWithDefaults())

        vm.goTo(OnboardingStep.GOAL)
        vm.setGoalType(GoalType.LOSE)
        vm.setUseTargetDate(true)
        vm.setTargetWeightInput("5")
        assertThat(vm.state.value.targetWeightInput).isEqualTo("5")
        assertThat(vm.state.value.targetWeightError).isNotNull()
        vm.setTargetWeightInput("80")
        assertThat(vm.state.value.targetWeightError).isNull()

        vm.setUseTargetDate(false)
        vm.setCustomCaloriesInput("99")
        assertThat(vm.state.value.customCaloriesInput).isEqualTo("99")
        assertThat(vm.state.value.customCaloriesError).isNotNull()
        assertThat(vm.state.value.canAdvance()).isFalse()
        vm.setCustomCaloriesInput("2500")
        assertThat(vm.state.value.customCaloriesError).isNull()
        assertThat(vm.state.value.canAdvance()).isTrue()

        vm.goTo(OnboardingStep.MACROS)
        vm.setMacroMode(MacroMode.GRAMS)
        vm.setProteinGramsInput("0")
        assertThat(vm.state.value.proteinGramsInput).isEqualTo("0")
        assertThat(vm.state.value.proteinGramsError).isNotNull()
        assertThat(vm.state.value.canAdvance()).isFalse()
        vm.setCarbsGramsInput("2000")
        assertThat(vm.state.value.carbsGramsInput).isEqualTo("2000")
        assertThat(vm.state.value.carbsGramsError).isNotNull()
        vm.setProteinGramsInput("120")
        vm.setCarbsGramsInput("200")
        vm.setFatGramsInput("60")
        assertThat(vm.state.value.canAdvance()).isTrue()
    }

    @Test
    fun `switching units reformats drafts from the parsed value`() {
        val vm = viewModel(repoWithDefaults())
        vm.goTo(OnboardingStep.ABOUT_YOU)

        vm.setHeightInput("170")
        vm.setWeightInput("70")
        vm.setUnitSystem(UnitSystem.IMPERIAL)

        assertThat(vm.state.value.heightInput).isEqualTo("66.9")
        assertThat(vm.state.value.weightInput).isEqualTo("154.3")
        assertThat(vm.state.value.heightCm!!).isWithin(0.1).of(170.0)
        assertThat(vm.state.value.weightKg!!).isWithin(0.1).of(70.0)

        vm.setWeightInput("160")
        vm.setUnitSystem(UnitSystem.METRIC)
        assertThat(vm.state.value.weightInput).isEqualTo("72.6")
        assertThat(vm.state.value.weightKg!!).isWithin(0.1).of(72.6)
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
