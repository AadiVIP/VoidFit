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
import com.voidstack.fitness.ui.components.NumericInput
import com.voidstack.fitness.ui.components.toDecimalOrNull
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
 * Every numeric field is stored as the *raw string the user typed*. The typed
 * numeric getters parse that string on demand and return null when it is empty
 * or not a number yet, and the `*Error` getters say what is wrong with it. That
 * separation is deliberate: clamping `ageYears` in a setter is what made
 * backspacing "18" snap to "13" and typing "8" inside "13" jump to "120".
 *
 * The only place a value is rewritten is when the user switches units, where the
 * draft is reformatted from the parsed value on purpose.
 */
data class OnboardingState(
    val step: OnboardingStep = OnboardingStep.WELCOME,

    // About you
    val sex: Sex = Sex.UNSPECIFIED,
    val ageInput: String = "30",
    val heightInput: String = "170",
    val weightInput: String = "70",
    val bodyFatInput: String = "",
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val activityLevel: ActivityLevel = ActivityLevel.LIGHTLY_ACTIVE,
    val formula: BmrFormula = BmrFormula.MIFFLIN_ST_JEOR,

    // Goal
    val goalType: GoalType = GoalType.MAINTAIN,
    val weeklyRateKg: Double = 0.0,
    val targetWeightInput: String = "",
    val targetDate: LocalDate? = null,
    val useTargetDate: Boolean = false,
    val customCaloriesInput: String = "",

    // Macros
    val macroMode: MacroMode = MacroMode.PERCENTAGE,
    val proteinPct: Double = 30.0,
    val carbsPct: Double = 40.0,
    val fatPct: Double = 30.0,
    val proteinGramsInput: String = "150",
    val carbsGramsInput: String = "200",
    val fatGramsInput: String = "60",
    val netCarbsMode: Boolean = false,

    // Preferences
    val exerciseCreditMode: ExerciseCreditMode = ExerciseCreditMode.HALF,
    val waterGoalMl: Int = 2000,

    val saving: Boolean = false,
    val error: String? = null,
) {
    // ------------------------------------------------- typed values (parsed)

    val ageYears: Int? get() = ageInput.trim().toIntOrNull()

    /** Height in centimetres, parsed from the display unit (cm or inches). */
    val heightCm: Double? get() = heightInput.toDecimalOrNull()?.let {
        if (unitSystem == UnitSystem.IMPERIAL) it * 2.54 else it
    }

    /** Weight in kilograms, parsed from the display unit (kg or lb). */
    val weightKg: Double? get() = weightInput.toDecimalOrNull()?.let {
        if (unitSystem == UnitSystem.IMPERIAL) it * 0.45359237 else it
    }

    val bodyFatPercent: Double? get() = bodyFatInput.toDecimalOrNull()

    val targetWeightKg: Double? get() = targetWeightInput.toDecimalOrNull()?.let {
        if (unitSystem == UnitSystem.IMPERIAL) it * 0.45359237 else it
    }

    val customCalories: Int? get() = customCaloriesInput.trim().toIntOrNull()

    val proteinGrams: Double? get() = proteinGramsInput.toDecimalOrNull()
    val carbsGrams: Double? get() = carbsGramsInput.toDecimalOrNull()
    val fatGrams: Double? get() = fatGramsInput.toDecimalOrNull()

    // --------------------------------------------------------- validation

    /** Null when the age draft is valid; otherwise a sentence for the field. */
    val ageError: String?
        get() = when {
            ageInput.isBlank() -> "Enter your age"
            ageYears == null -> "Enter a whole number"
            ageYears !in 13..120 -> "Age must be 13–120"
            else -> null
        }

    val heightError: String?
        get() {
            if (heightInput.isBlank()) return "Enter your height"
            val cm = heightCm ?: return "Enter a number"
            if (cm !in 80.0..260.0) {
                return if (unitSystem == UnitSystem.IMPERIAL) "Enter 32–102 in" else "Enter 80–260 cm"
            }
            return null
        }

    val weightError: String?
        get() {
            if (weightInput.isBlank()) return "Enter your weight"
            val kg = weightKg ?: return "Enter a number"
            if (kg !in 25.0..400.0) {
                return if (unitSystem == UnitSystem.IMPERIAL) "Enter 55–882 lb" else "Enter 25–400 kg"
            }
            return null
        }

    /** Body fat is optional: blank is valid and means "not provided". */
    val bodyFatError: String?
        get() {
            if (bodyFatInput.isBlank()) return null
            val bf = bodyFatPercent ?: return "Enter a number"
            if (bf !in 1.0..70.0) return "Enter 1–70%"
            return null
        }

    /** Only applies while a target weight is actually in use. */
    val targetWeightError: String?
        get() {
            if (!useTargetDate) return null
            if (targetWeightInput.isBlank()) return "Enter a target weight"
            val kg = targetWeightKg ?: return "Enter a number"
            if (kg !in 25.0..400.0) {
                return if (unitSystem == UnitSystem.IMPERIAL) "Enter 55–882 lb" else "Enter 25–400 kg"
            }
            return null
        }

    /** Optional: blank means the calculator picks the target. */
    val customCaloriesError: String?
        get() {
            if (customCaloriesInput.isBlank()) return null
            val kcal = customCalories ?: return "Enter a number"
            if (kcal !in 800..10_000) return "Enter 800–10,000 kcal"
            return null
        }

    val proteinGramsError: String? get() = gramError(proteinGramsInput, "protein")
    val carbsGramsError: String? get() = gramError(carbsGramsInput, "carbs")
    val fatGramsError: String? get() = gramError(fatGramsInput, "fat")

    private fun gramError(input: String, name: String): String? {
        if (input.isBlank()) return "Enter $name grams"
        val grams = input.toDecimalOrNull() ?: return "Enter a number"
        if (grams <= 0.0 || grams > 1000.0) return "Enter 1–1000 g"
        return null
    }

    /** Live plan preview, recomputed whenever a relevant field changes. */
    val previewProfile: UserProfile
        get() = UserProfile(
            sex = sex,
            ageYears = ageYears ?: 30,
            heightCm = heightCm ?: 170.0,
            weightKg = weightKg ?: 70.0,
            bodyFatPercent = bodyFatPercent?.takeIf { it in 1.0..70.0 },
            activityLevel = activityLevel,
            preferredFormula = formula,
            unitSystem = unitSystem,
        )

    val previewRequest: GoalRequest
        get() = GoalRequest(
            goalType = goalType,
            weeklyRate = WeeklyRate(weeklyRateKg),
            targetWeightKg = targetWeightKg.takeIf { useTargetDate && targetWeightError == null },
            targetDate = targetDate.takeIf { useTargetDate },
            customCalories = customCalories?.takeIf { customCaloriesError == null },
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
            ageError == null && heightError == null && weightError == null && bodyFatError == null
        OnboardingStep.ACTIVITY -> true
        OnboardingStep.GOAL -> when {
            customCaloriesError != null -> false
            goalType == GoalType.MAINTAIN -> true
            useTargetDate -> targetWeightError == null && targetDate != null
            else -> true
        }
        OnboardingStep.MACROS -> if (macroMode == MacroMode.PERCENTAGE) {
            percentSum > 0.0
        } else {
            proteinGramsError == null && carbsGramsError == null && fatGramsError == null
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

    // ------------------------------------------------------- raw text edits
    //
    // These filter illegal characters and cap length — nothing else. Out-of-range
    // input is kept exactly as typed and surfaces through the *Error getters, so
    // a user can backspace to empty or pass through "1" on the way to "18".

    fun setAgeInput(value: String) = _state.update {
        it.copy(ageInput = NumericInput.filterInteger(value, maxDigits = 3))
    }

    fun setHeightInput(value: String) = _state.update {
        it.copy(heightInput = NumericInput.filterDecimal(value, maxIntegerDigits = 3, maxDecimals = 1))
    }

    fun setWeightInput(value: String) = _state.update {
        it.copy(weightInput = NumericInput.filterDecimal(value, maxIntegerDigits = 3, maxDecimals = 1))
    }

    fun setBodyFatInput(value: String) = _state.update {
        it.copy(bodyFatInput = NumericInput.filterDecimal(value, maxIntegerDigits = 3, maxDecimals = 1))
    }

    fun setTargetWeightInput(value: String) = _state.update {
        it.copy(targetWeightInput = NumericInput.filterDecimal(value, maxIntegerDigits = 3, maxDecimals = 1))
    }

    fun setCustomCaloriesInput(value: String) = _state.update {
        it.copy(
            customCaloriesInput = NumericInput.filterInteger(value, maxDigits = 5),
            useTargetDate = false,
        )
    }

    fun setProteinGramsInput(value: String) = _state.update {
        it.copy(proteinGramsInput = NumericInput.filterDecimal(value, maxIntegerDigits = 4, maxDecimals = 1))
    }

    fun setCarbsGramsInput(value: String) = _state.update {
        it.copy(carbsGramsInput = NumericInput.filterDecimal(value, maxIntegerDigits = 4, maxDecimals = 1))
    }

    fun setFatGramsInput(value: String) = _state.update {
        it.copy(fatGramsInput = NumericInput.filterDecimal(value, maxIntegerDigits = 4, maxDecimals = 1))
    }

    // ----------------------------------------------- typed-value conveniences
    //
    // Used by tests and by the edit-profile prefill path. They seed the raw draft
    // without clamping; validation is still the state's job.

    fun setAge(value: Int) = _state.update { it.copy(ageInput = value.toString()) }

    fun setHeightCm(value: Double) = _state.update { current ->
        current.copy(heightInput = formatHeight(value, current.unitSystem))
    }

    fun setWeightKg(value: Double) = _state.update { current ->
        current.copy(weightInput = formatWeight(value, current.unitSystem))
    }

    fun setBodyFat(value: Double?) = _state.update {
        it.copy(bodyFatInput = value?.let { v -> NumericInput.format(v, 1) }.orEmpty())
    }

    /**
     * Switches the display unit and reformats the height/weight drafts from their
     * parsed values. If a draft is mid-edit and unparseable, the text is left
     * alone — the switch is explicit, not a reason to discard what was typed.
     */
    fun setUnitSystem(value: UnitSystem) = _state.update { current ->
        if (value == current.unitSystem) return@update current
        val cm = current.heightCm
        val kg = current.weightKg
        val targetKg = current.targetWeightKg
        current.copy(
            unitSystem = value,
            heightInput = cm?.let { formatHeight(it, value) } ?: current.heightInput,
            weightInput = kg?.let { formatWeight(it, value) } ?: current.weightInput,
            targetWeightInput = when {
                targetKg != null -> formatWeight(targetKg, value)
                else -> current.targetWeightInput
            },
        )
    }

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
        it.copy(weeklyRateKg = value, useTargetDate = false, customCaloriesInput = "")
    }

    fun setTargetWeight(value: Double?) = _state.update { current ->
        current.copy(
            targetWeightInput = value?.let { formatWeight(it, current.unitSystem) }.orEmpty(),
        )
    }

    fun setTargetDate(value: LocalDate?) = _state.update { it.copy(targetDate = value) }

    fun setUseTargetDate(enabled: Boolean) = _state.update {
        it.copy(
            useTargetDate = enabled,
            customCaloriesInput = if (enabled) "" else it.customCaloriesInput,
        )
    }

    fun setCustomCalories(value: Int?) = _state.update {
        it.copy(customCaloriesInput = value?.toString().orEmpty(), useTargetDate = false)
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

    fun setProteinGrams(value: Double) = _state.update {
        it.copy(proteinGramsInput = NumericInput.format(value, 1))
    }
    fun setCarbsGrams(value: Double) = _state.update {
        it.copy(carbsGramsInput = NumericInput.format(value, 1))
    }
    fun setFatGrams(value: Double) = _state.update {
        it.copy(fatGramsInput = NumericInput.format(value, 1))
    }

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
                MacroCalculator.fromGrams(
                    s.proteinGrams ?: 0.0,
                    s.carbsGrams ?: 0.0,
                    s.fatGrams ?: 0.0,
                )
            }.getOrElse {
                MacroCalculator.fromPercentages(plan.targetKcal, s.macroSplit)
            }
        } else {
            MacroCalculator.fromPercentages(plan.targetKcal, s.macroSplit)
        }
        val bmi = com.voidstack.fitness.domain.calc.EnergyCalculator.bmi(
            s.weightKg ?: 70.0,
            s.heightCm ?: 170.0,
        )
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
        ageInput = profile.ageYears.toString(),
        heightInput = formatHeight(profile.heightCm, profile.unitSystem),
        weightInput = formatWeight(profile.weightKg, profile.unitSystem),
        bodyFatInput = profile.bodyFatPercent?.let { NumericInput.format(it, 1) }.orEmpty(),
        unitSystem = profile.unitSystem,
        activityLevel = profile.activityLevel,
        formula = profile.preferredFormula,
        goalType = goalType,
        weeklyRateKg = weeklyRateKg,
        targetWeightInput = targetWeightKg?.let { formatWeight(it, profile.unitSystem) }.orEmpty(),
        targetDate = targetDate,
        useTargetDate = targetWeightKg != null && targetDate != null,
        customCaloriesInput = customCalorieTarget?.toString().orEmpty(),
        macroMode = macroMode,
        proteinPct = macroSplit.protein * 100.0,
        carbsPct = macroSplit.carbs * 100.0,
        fatPct = macroSplit.fat * 100.0,
        proteinGramsInput = NumericInput.format(proteinGrams ?: 150.0, 1),
        carbsGramsInput = NumericInput.format(carbsGrams ?: 200.0, 1),
        fatGramsInput = NumericInput.format(fatGrams ?: 60.0, 1),
        netCarbsMode = netCarbsMode,
        exerciseCreditMode = exerciseCreditMode,
        waterGoalMl = waterGoalMl,
    )
}

/** Formats a height in cm into the draft string for the active unit system. */
internal fun formatHeight(cm: Double, unitSystem: UnitSystem): String = NumericInput.format(
    if (unitSystem == UnitSystem.IMPERIAL) cm / 2.54 else cm,
    decimals = 1,
)

/** Formats a weight in kg into the draft string for the active unit system. */
internal fun formatWeight(kg: Double, unitSystem: UnitSystem): String = NumericInput.format(
    if (unitSystem == UnitSystem.IMPERIAL) kg / 0.45359237 else kg,
    decimals = 1,
)

/** Which macro a slider is editing. */
enum class MacroAxis { PROTEIN, CARBS, FAT }
