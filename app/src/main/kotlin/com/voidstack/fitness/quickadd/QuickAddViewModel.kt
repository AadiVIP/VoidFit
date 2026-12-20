package com.voidstack.fitness.quickadd

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.diary.DiaryMessage
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.diary.timestampFor
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.ui.components.NumericInput
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import javax.inject.Inject

/** Quick-add mode: calories only, or a full macro breakdown. */
enum class QuickAddMode { CALORIES, MACROS }

/** Quick-add state. */
data class QuickAddState(
    val mode: QuickAddMode = QuickAddMode.CALORIES,
    val meal: String = "Breakfast",
    val date: LocalDate,
    val label: String = "Quick add",
    val calories: String = "",
    val protein: String = "",
    val carbs: String = "",
    val fat: String = "",
    val saving: Boolean = false,
    val saved: Boolean = false,
    val message: String? = null,
) {
    val caloriesValue: Double get() = calories.toDoubleOrNull() ?: 0.0
    val proteinValue: Double get() = protein.toDoubleOrNull() ?: 0.0
    val carbsValue: Double get() = carbs.toDoubleOrNull() ?: 0.0
    val fatValue: Double get() = fat.toDoubleOrNull() ?: 0.0

    /**
     * In macro mode the calorie figure can be derived when the user leaves it
     * blank, so a weighed-out meal still lands on the dashboard with an honest
     * energy total rather than a zero.
     */
    val effectiveCalories: Double
        get() = if (caloriesValue > 0.0) caloriesValue
        else proteinValue * Nutrients.KCAL_PER_G_PROTEIN +
            carbsValue * Nutrients.KCAL_PER_G_CARB +
            fatValue * Nutrients.KCAL_PER_G_FAT

    val caloriesError: String? get() = amountError(calories, 20_000.0)
    val proteinError: String? get() = amountError(protein, 2_000.0)
    val carbsError: String? get() = amountError(carbs, 5_000.0)
    val fatError: String? get() = amountError(fat, 2_000.0)

    private fun amountError(raw: String, max: Double): String? {
        if (raw.isBlank()) return null
        val value = raw.toDoubleOrNull() ?: return "Enter a number"
        if (value <= 0.0) return "Enter a number above 0"
        if (value > max) return "Too large"
        return null
    }

    val hasFieldError: Boolean
        get() = caloriesError != null || proteinError != null || carbsError != null || fatError != null

    val canSave: Boolean
        get() = !hasFieldError &&
            (effectiveCalories > 0.0 || proteinValue > 0.0 || carbsValue > 0.0 || fatValue > 0.0)

    val nutrients: Nutrients
        get() = Nutrients(
            caloriesKcal = effectiveCalories,
            proteinG = proteinValue,
            carbsG = carbsValue,
            fatG = fatValue,
        )
}

/**
 * Quick-add calories / macros.
 *
 * Two modes over one screen: most users quick-add a calorie number from a
 * restaurant menu, but someone weighing food at home wants the three macros.
 * The calorie field auto-derives from macros when left empty, because that is
 * the one number the dashboard cannot do without.
 */
@HiltViewModel
class QuickAddViewModel @Inject constructor(
    private val diaryRepository: DiaryRepository,
    private val clock: AppClock,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val dateArg: String = savedStateHandle["date"] ?: clock.today().toString()
    private val mealArg: String = savedStateHandle["meal"] ?: "Breakfast"

    private val _state = MutableStateFlow(
        QuickAddState(
            date = runCatching { LocalDate.parse(dateArg) }.getOrDefault(clock.today()),
            meal = mealArg,
        ),
    )
    val state: StateFlow<QuickAddState> = _state.asStateFlow()

    fun setMode(mode: QuickAddMode) = _state.update { it.copy(mode = mode) }

    fun setMeal(meal: String) = _state.update { it.copy(meal = meal) }

    fun setLabel(label: String) = _state.update { it.copy(label = label) }

    fun setCalories(value: String) = _state.update {
        it.copy(calories = NumericInput.filterDecimal(value, maxIntegerDigits = 5, maxDecimals = 2))
    }

    fun setProtein(value: String) = _state.update {
        it.copy(protein = NumericInput.filterDecimal(value, maxIntegerDigits = 4, maxDecimals = 2))
    }

    fun setCarbs(value: String) = _state.update {
        it.copy(carbs = NumericInput.filterDecimal(value, maxIntegerDigits = 4, maxDecimals = 2))
    }

    fun setFat(value: String) = _state.update {
        it.copy(fat = NumericInput.filterDecimal(value, maxIntegerDigits = 4, maxDecimals = 2))
    }

    fun save() {
        val current = _state.value
        if (!current.canSave || current.saving) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            runCatching {
                diaryRepository.quickAdd(
                    date = current.date,
                    meal = current.meal,
                    nutrients = current.nutrients,
                    timestamp = timestampFor(
                        date = current.date,
                        hour = clock.hourOfDay(),
                        minute = clock.minuteOfHour(),
                        zone = clock.zone(),
                    ),
                    label = current.label.ifBlank { "Quick add" },
                )
            }.onSuccess {
                _state.update { it.copy(saving = false, saved = true) }
            }.onFailure { error ->
                _state.update {
                    it.copy(saving = false, message = error.message ?: "Could not add")
                }
            }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }
}

internal fun AppClock.hourOfDay(): Int =
    kotlinx.datetime.Instant.fromEpochMilliseconds(nowMillis()).toLocalDateTime(zone()).hour

internal fun AppClock.minuteOfHour(): Int =
    kotlinx.datetime.Instant.fromEpochMilliseconds(nowMillis()).toLocalDateTime(zone()).minute
