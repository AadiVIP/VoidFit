package com.voidstack.fitness.diary

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.database.mapper.DayGoalOverride
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.domain.calc.DayTargets
import com.voidstack.fitness.goals.GoalsProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import javax.inject.Inject

/** Per-day goal override state. */
data class DayGoalsState(
    val loaded: Boolean = false,
    val date: LocalDate,
    val baseTargets: DayTargets? = null,
    val settings: UserSettings = UserSettings.defaults(),
    val existOverride: Boolean = false,
    val calories: String = "",
    val protein: String = "",
    val carbs: String = "",
    val fat: String = "",
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: String? = null,
) {
    /** True when the fields differ from the base plan. */
    val isDirty: Boolean
        get() = existOverride ||
            calories.isNotBlank() || protein.isNotBlank() ||
            carbs.isNotBlank() || fat.isNotBlank()

    val caloriesError: String?
        get() {
            if (calories.isBlank()) return null
            val kcal = calories.toDoubleOrNull() ?: return "Enter a number"
            if (kcal !in 500.0..20_000.0) return "Enter 500–20,000 kcal"
            return null
        }

    val proteinError: String? get() = macroError(protein)
    val carbsError: String? get() = macroError(carbs)
    val fatError: String? get() = macroError(fat)

    private fun macroError(raw: String): String? {
        if (raw.isBlank()) return null
        val grams = raw.toDoubleOrNull() ?: return "Enter a number"
        if (grams !in 0.0..2_000.0) return "Enter 0–2,000 g"
        return null
    }

    val canSave: Boolean
        get() = caloriesError == null && proteinError == null && carbsError == null &&
            fatError == null && calories.toDoubleOrNull()?.let { it > 0 } == true
}

/**
 * Per-day goal override.
 *
 * MyFitnessPal's "adjust this day only" workflow: a wedding, a long run, a fast.
 * An override is stored against a specific date — unlike weekday cycling, which
 * lives in preferences and repeats weekly — and takes precedence over both the
 * base plan and any cycling for that date.
 */
@HiltViewModel
class DayGoalsViewModel @Inject constructor(
    private val goalsProvider: GoalsProvider,
    private val clock: AppClock,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val dateArg: String = savedStateHandle["date"] ?: clock.today().toString()
    private val date: LocalDate =
        runCatching { LocalDate.parse(dateArg) }.getOrDefault(clock.today())

    private val _state = MutableStateFlow(DayGoalsState(date = date))
    val state: StateFlow<DayGoalsState> = _state.asStateFlow()

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val settings = goalsProvider.settings.first()
        val targets = goalsProvider.targetsNow(date)
        val override = goalsProvider.dayOverride(date)
        _state.update {
            it.copy(
                loaded = true,
                baseTargets = targets,
                settings = settings,
                existOverride = override != null,
                calories = override?.caloriesKcal?.let(::trim)
                    ?: trim(targets.caloriesKcal),
                protein = trim(override?.proteinG ?: targets.macroTargets.proteinG),
                carbs = trim(override?.carbsG ?: targets.macroTargets.carbsG),
                fat = trim(override?.fatG ?: targets.macroTargets.fatG),
            )
        }
    }

    private fun trim(value: Double): String = value.toInt().toString()

    fun setCalories(v: String) = _state.update { it.copy(calories = digits(v).take(5)) }
    fun setProtein(v: String) = _state.update { it.copy(protein = digits(v).take(4)) }
    fun setCarbs(v: String) = _state.update { it.copy(carbs = digits(v).take(4)) }
    fun setFat(v: String) = _state.update { it.copy(fat = digits(v).take(4)) }

    private fun digits(value: String): String = value.filter(Char::isDigit)

    /** Resets the fields back to the base plan, without saving anything. */
    fun resetToBase() = _state.update { current ->
        val base = current.baseTargets ?: return@update current
        current.copy(
            calories = trim(base.caloriesKcal),
            protein = trim(base.macroTargets.proteinG),
            carbs = trim(base.macroTargets.carbsG),
            fat = trim(base.macroTargets.fatG),
        )
    }

    fun save() {
        val current = _state.value
        val kcal = current.calories.toDoubleOrNull() ?: return
        if (current.saving) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            runCatching {
                goalsProvider.setDayOverride(
                    DayGoalOverride(
                        // One override per date: reuse the stored id so saving
                        // twice edits rather than stacks two rows.
                        id = goalsProvider.dayOverride(date)?.id ?: "goal_${date.toEpochDays()}",
                        date = date,
                        caloriesKcal = kcal,
                        proteinG = current.protein.toDoubleOrNull(),
                        carbsG = current.carbs.toDoubleOrNull(),
                        fatG = current.fat.toDoubleOrNull(),
                        note = null,
                        createdAt = clock.nowMillis(),
                    ),
                )
            }.onSuccess {
                _state.update { it.copy(saving = false, saved = true, existOverride = true) }
            }.onFailure { e ->
                _state.update { it.copy(saving = false, error = e.message ?: "Could not save") }
            }
        }
    }

    fun clearOverride() {
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            goalsProvider.clearDayOverride(date)
            _state.update { it.copy(saving = false, saved = true, existOverride = false) }
        }
    }
}

