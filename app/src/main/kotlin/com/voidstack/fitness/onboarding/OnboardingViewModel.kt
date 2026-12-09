package com.voidstack.fitness.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.data.SettingsPreferences
import com.voidstack.fitness.data.UserSettingsRepository
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.domain.calc.ExerciseCreditMode
import com.voidstack.fitness.domain.calc.GoalCalculator
import com.voidstack.fitness.domain.calc.GoalPlan
import com.voidstack.fitness.domain.calc.GoalRequest
import com.voidstack.fitness.domain.calc.MacroCalculator
import com.voidstack.fitness.domain.calc.MacroMode
import com.voidstack.fitness.domain.calc.MacroSplit
import com.voidstack.fitness.domain.calc.MacroTargets
import com.voidstack.fitness.domain.calc.WeeklyRate
import com.voidstack.fitness.domain.model.ActivityLevel
import com.voidstack.fitness.domain.model.BmrFormula
import com.voidstack.fitness.domain.model.GoalType
import com.voidstack.fitness.domain.model.Sex
import com.voidstack.fitness.domain.model.UnitSystem
import com.voidstack.fitness.domain.model.UserProfile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import javax.inject.Inject

/** The wizard's ordered steps. */
enum class OnboardingStep {
    WELCOME,
    ABOUT_YOU,
    ACTIVITY,
    GOAL,
    MACROS,
    REVIEW,
    ;

    val index: Int get() = ordinal

    companion object {
        val ALL = entries
        val count = entries.size
    }
}

/**
 * The wizard's full editable draft.
 *
 * Kept as flat fields rather than a nested profile + goal + macro triplet so the
 * UI can bind each control to one piece of state and the validation can reason
 * about "is everything needed for this step present" without unpacking objects.
 */
data class OnboardingState(
    val step: OnboardingStep = OnboardingStep.WELCOME,

    // About you
    val sex: Sex = Sex.UNSPECIFIED,
    val ageYears: Int = 30,
    val heightCm: Double = 170.0,
    val weightKg: Double = 70.0,
    val bodyFatPercent: Double? = null,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val activityLevel: ActivityLevel = ActivityLevel.LIGHTLY_ACTIVE,
    val formula: BmrFormula = BmrFormula.MIFFLIN_ST_JEOR,

    // Goal
    val goalType: GoalType = GoalType.MAINTAIN,
    val weeklyRateKg: Double = 0.0,
    val targetWeightKg: Double? = null,
    val targetDate: LocalDate? = null,
    val useTargetDate: Boolean = false,
    val customCalories: Int? = null,

    // Macros
    val macroMode: MacroMode = MacroMode.PERCENTAGE,
    val proteinPct: Double = 30.0,
    val carbsPct: Double = 40.0,
    val fatPct: Double = 30.0,
    val proteinGrams: Double = 150.0,
    val carbsGrams: Double = 200.0,
    val fatGrams: Double = 60.0,
    val netCarbsMode: Boolean = false,

    // Preferences
    val exerciseCreditMode: ExerciseCreditMode = ExerciseCreditMode.HALF,
    val waterGoalMl: Int = 2000,

    val saving: Boolean = false,
    val error: String? = null,
) {
    /** Live plan preview, recomputed whenever a relevant field changes. */
    val previewProfile: UserProfile
        get() = UserProfile(
            sex = sex,
            ageYears = ageYears,
            heightCm = heightCm,
            weightKg = weightKg,
            bodyFatPercent = bodyFatPercent,
            activityLevel = activityLevel,
            preferredFormula = formula,
            unitSystem = unitSystem,
        )

    val previewRequest: GoalRequest
        get() = GoalRequest(
            goalType = goalType,
            weeklyRate = WeeklyRate(weeklyRateKg),
            targetWeightKg = targetWeightKg.takeIf { useTargetDate },
            targetDate = targetDate.takeIf { useTargetDate },
            customCalories = customCalories,
        )

    /** Macro split normalised from the three percentage fields. */
    val macroSplit: MacroSplit
        get() {
            val p = proteinPct.coerceAtLeast(0.0)
            val c = carbsPct.coerceAtLeast(0.0)
            val f = fatPct.coerceAtLeast(0.0)
            val sum = p + c + f
            return if (sum <= 0.0) MacroSplit.BALANCED
            else MacroSplit(p / sum, c / sum, f / sum)
        }

    val percentSum: Double get() = proteinPct + carbsPct + fatPct

    /** Validation gate per step; the Continue button disables when false. */
    fun canAdvance(): Boolean = when (step) {
        OnboardingStep.WELCOME -> true
        OnboardingStep.ABOUT_YOU ->
            ageYears in 13..120 && heightCm in 80.0..260.0 && weightKg in 25.0..400.0
        OnboardingStep.ACTIVITY -> true
        OnboardingStep.GOAL -> when {
            goalType == GoalType.MAINTAIN -> true
            customCalories != null -> true
            useTargetDate -> targetWeightKg != null && targetDate != null
            else -> true
        }
        OnboardingStep.MACROS -> if (macroMode == MacroMode.PERCENTAGE) {
            percentSum > 0.0
        } else {
            proteinGrams > 0 && carbsGrams > 0 && fatGrams > 0
        }
        OnboardingStep.REVIEW -> true
    }
}

/** Everything the review step shows. */
data class OnboardingPreview(
    val plan: GoalPlan,
    val macros: MacroTargets,
    val bmi: Double,
    val bmiLabel: String,
    val formulaUsed: BmrFormula,
    val macrosFromGrams: Boolean,
)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val settingsRepository: UserSettingsRepository,
    private val preferences: SettingsPreferences,
    private val clock: AppClock,
) : ViewModel() {

    private val _state = MutableStateFlow(OnboardingState())
    val state: StateFlow<OnboardingState> = _state.asStateFlow()

    private val _completed = MutableStateFlow(false)
    val completed: StateFlow<Boolean> = _completed.asStateFlow()

    init {
        // Re-running onboarding from Settings prefills whatever the user already
        // entered, so it reads as an edit rather than a reset.
        viewModelScope.launch {
            val existing = settingsRepository.current()
            if (existing.onboardingCompleted) {
                _state.value = existing.toState()
            }
        }
    }

    // ------------------------------------------------------------- stepping

    fun next() {
        val current = _state.value
        if (!current.canAdvance()) return
        val nextIndex = (current.step.index + 1).coerceAtMost(OnboardingStep.count - 1)
        _state.update { it.copy(step = OnboardingStep.ALL[nextIndex], error = null) }
    }

    fun back() {
        val current = _state.value
        val prevIndex = (current.step.index - 1).coerceAtLeast(0)
        _state.update { it.copy(step = OnboardingStep.ALL[prevIndex], error = null) }
    }

    fun goTo(step: OnboardingStep) {
        _state.update { it.copy(step = step, error = null) }
    }

    // -------------------------------------------------------------- editing

    fun setSex(value: Sex) = _state.update { it.copy(sex = value) }

    fun setAge(value: Int) = _state.update { it.copy(ageYears = value.coerceIn(13, 120)) }

    fun setHeightCm(value: Double) = _state.update { it.copy(heightCm = value.coerceIn(80.0, 260.0)) }

    fun setWeightKg(value: Double) = _state.update { it.copy(weightKg = value.coerceIn(25.0, 400.0)) }

    fun setBodyFat(value: Double?) = _state.update {
        it.copy(bodyFatPercent = value?.takeIf { bf -> bf > 0.0 && bf < 70.0 })
    }

    fun setUnitSystem(value: UnitSystem) = _state.update { it.copy(unitSystem = value) }

    fun setActivity(value: ActivityLevel) = _state.update { it.copy(activityLevel = value) }

    fun setFormula(value: BmrFormula) = _state.update { it.copy(formula = value) }

    fun setGoalType(value: GoalType) = _state.update {
        val rate = when {
            value == GoalType.MAINTAIN -> 0.0
            value == GoalType.LOSE && it.weeklyRateKg >= 0 -> -0.5
            value == GoalType.GAIN && it.weeklyRateKg <= 0 -> 0.25
            else -> it.weeklyRateKg
        }
        it.copy(goalType = value, weeklyRateKg = rate)
    }

    fun setWeeklyRate(value: Double) = _state.update {
        it.copy(weeklyRateKg = value, useTargetDate = false, customCalories = null)
    }

    fun setTargetWeight(value: Double?) = _state.update { it.copy(targetWeightKg = value) }

    fun setTargetDate(value: LocalDate?) = _state.update { it.copy(targetDate = value) }

    fun setUseTargetDate(enabled: Boolean) = _state.update {
        it.copy(
            useTargetDate = enabled,
            customCalories = if (enabled) null else it.customCalories,
        )
    }

    fun setCustomCalories(value: Int?) = _state.update {
        it.copy(customCalories = value?.takeIf { c -> c > 0 }, useTargetDate = false)
    }

    fun setMacroMode(value: MacroMode) = _state.update { it.copy(macroMode = value) }

    /** Adjusts one percentage and rebalances the other two to keep the sum at 100. */
    fun setMacroPercent(which: MacroAxis, value: Double) {
        _state.update { current ->
            val clamped = value.coerceIn(0.0, 100.0)
            val remaining = 100.0 - clamped
            val (p, c) = when (which) {
                MacroAxis.PROTEIN -> current.carbsPct to current.fatPct
                MacroAxis.CARBS -> current.proteinPct to current.fatPct
                MacroAxis.FAT -> current.proteinPct to current.carbsPct
            }
            val otherSum = p + c
            val newP: Double
            val newC: Double
            if (otherSum <= 0.0) {
                newP = remaining / 2.0
                newC = remaining / 2.0
            } else {
                newP = remaining * (p / otherSum)
                newC = remaining * (c / otherSum)
            }
            when (which) {
                MacroAxis.PROTEIN -> current.copy(
                    proteinPct = clamped, carbsPct = newP, fatPct = newC,
                )
                MacroAxis.CARBS -> current.copy(
                    proteinPct = newP, carbsPct = clamped, fatPct = newC,
                )
                MacroAxis.FAT -> current.copy(
                    proteinPct = newP, carbsPct = newC, fatPct = clamped,
                )
            }
        }
    }

    fun applySplit(split: MacroSplit) = _state.update {
        it.copy(
            proteinPct = split.protein * 100.0,
            carbsPct = split.carbs * 100.0,
            fatPct = split.fat * 100.0,
        )
    }

    fun setProteinGrams(value: Double) = _state.update { it.copy(proteinGrams = value.coerceAtLeast(0.0)) }
    fun setCarbsGrams(value: Double) = _state.update { it.copy(carbsGrams = value.coerceAtLeast(0.0)) }
    fun setFatGrams(value: Double) = _state.update { it.copy(fatGrams = value.coerceAtLeast(0.0)) }

    fun setNetCarbs(enabled: Boolean) = _state.update { it.copy(netCarbsMode = enabled) }

    fun setExerciseCredit(mode: ExerciseCreditMode) = _state.update {
        it.copy(exerciseCreditMode = mode)
    }

    fun setWaterGoal(ml: Int) = _state.update { it.copy(waterGoalMl = ml.coerceIn(250, 8000)) }

    // ------------------------------------------------------------- preview

    fun preview(): OnboardingPreview {
        val s = _state.value
        val today = clock.today()
        val plan = GoalCalculator.compute(s.previewProfile, s.previewRequest, today)
        val fromGrams = s.macroMode == MacroMode.GRAMS
        val macros = if (fromGrams) {
            runCatching {
                MacroCalculator.fromGrams(s.proteinGrams, s.carbsGrams, s.fatGrams)
            }.getOrElse {
                MacroCalculator.fromPercentages(plan.targetKcal, s.macroSplit)
            }
        } else {
            MacroCalculator.fromPercentages(plan.targetKcal, s.macroSplit)
        }
        val bmi = com.voidstack.fitness.domain.calc.EnergyCalculator.bmi(s.weightKg, s.heightCm)
        return OnboardingPreview(
            plan = plan,
            macros = macros,
            bmi = bmi,
            bmiLabel = bmiLabel(bmi),
            formulaUsed = s.previewProfile.effectiveFormula(),
            macrosFromGrams = fromGrams,
        )
    }

    private fun bmiLabel(bmi: Double): String = when {
        bmi < 18.5 -> "Underweight"
        bmi < 25.0 -> "Healthy"
        bmi < 30.0 -> "Overweight"
        else -> "Obese"
    }

    // -------------------------------------------------------------- finish

    fun finish() {
        val s = _state.value
        if (s.saving) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                val settings = toSettings(s, existing = settingsRepository.current())
                settingsRepository.completeOnboarding(settings, clock.nowMillis())
                preferences.setOnboardingCompleted(true)
                // The theme toggle in More reads DataStore, so seed it from the
                // profile the wizard just wrote; otherwise a restored profile and
                // a fresh DataStore would disagree on first launch.
                preferences.bumpProfileRevision()
                _state.update { it.copy(saving = false) }
                _completed.value = true
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, error = e.message ?: "Could not save") }
            }
        }
    }

    /** Maps the draft onto the persisted settings, keeping non-onboarding fields. */
    fun toSettings(s: OnboardingState, existing: UserSettings): UserSettings = existing.copy(
        profile = s.previewProfile,
        goalType = s.goalType,
        weeklyRateKg = s.weeklyRateKg,
        targetWeightKg = if (s.useTargetDate) s.targetWeightKg else null,
        targetDate = if (s.useTargetDate) s.targetDate else null,
        customCalorieTarget = s.customCalories,
        macroMode = s.macroMode,
        macroSplit = s.macroSplit,
        proteinGrams = if (s.macroMode == MacroMode.GRAMS) s.proteinGrams else null,
        carbsGrams = if (s.macroMode == MacroMode.GRAMS) s.carbsGrams else null,
        fatGrams = if (s.macroMode == MacroMode.GRAMS) s.fatGrams else null,
        netCarbsMode = s.netCarbsMode,
        exerciseCreditMode = s.exerciseCreditMode,
        waterGoalMl = s.waterGoalMl,
        onboardingCompleted = true,
    )

    /** Reverse mapping for the edit path. */
    fun UserSettings.toState(): OnboardingState = OnboardingState(
        step = OnboardingStep.WELCOME,
        sex = profile.sex,
        ageYears = profile.ageYears,
        heightCm = profile.heightCm,
        weightKg = profile.weightKg,
        bodyFatPercent = profile.bodyFatPercent,
        unitSystem = profile.unitSystem,
        activityLevel = profile.activityLevel,
        formula = profile.preferredFormula,
        goalType = goalType,
        weeklyRateKg = weeklyRateKg,
        targetWeightKg = targetWeightKg,
        targetDate = targetDate,
        useTargetDate = targetWeightKg != null && targetDate != null,
        customCalories = customCalorieTarget,
        macroMode = macroMode,
        proteinPct = macroSplit.protein * 100.0,
        carbsPct = macroSplit.carbs * 100.0,
        fatPct = macroSplit.fat * 100.0,
        proteinGrams = proteinGrams ?: 150.0,
        carbsGrams = carbsGrams ?: 200.0,
        fatGrams = fatGrams ?: 60.0,
        netCarbsMode = netCarbsMode,
        exerciseCreditMode = exerciseCreditMode,
        waterGoalMl = waterGoalMl,
    )
}

/** Which macro a slider is editing. */
enum class MacroAxis { PROTEIN, CARBS, FAT }
