package com.voidstack.fitness.catalog

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.database.mapper.SavedMealModel
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.diary.model.Portion
import com.voidstack.fitness.diary.timestampFor
import com.voidstack.fitness.domain.calc.FoodUnit
import com.voidstack.fitness.quickadd.hourOfDay
import com.voidstack.fitness.quickadd.minuteOfHour
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import javax.inject.Inject

/** Saved-meals list + detail state. */
data class SavedMealsState(
    val meals: List<SavedMealModel> = emptyList(),
    val openBundle: SavedMealBundle? = null,
    val date: LocalDate,
    val meal: String = "Breakfast",
    val loading: Boolean = true,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val message: String? = null,
)

/**
 * Saved meals: the "I eat this every morning" drawer.
 *
 * A bundle is expanded into individual diary lines on log rather than collapsed
 * into one opaque entry, so the diary still shows what was actually eaten and the
 * user can edit one item without redoing the whole meal.
 */
@HiltViewModel
class SavedMealsViewModel @Inject constructor(
    private val catalogRepository: CatalogRepository,
    private val diaryRepository: DiaryRepository,
    private val clock: AppClock,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val dateArg: String = savedStateHandle["date"] ?: clock.today().toString()
    private val mealArg: String = savedStateHandle["meal"] ?: "Breakfast"
    private val savedMealIdArg: String? =
        savedStateHandle.get<String>("savedMealId")?.takeIf { it.isNotBlank() }

    private val _state = MutableStateFlow(
        SavedMealsState(
            date = runCatching { LocalDate.parse(dateArg) }.getOrDefault(clock.today()),
            meal = mealArg,
        ),
    )
    val state: StateFlow<SavedMealsState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            catalogRepository.observeSavedMeals().collect { meals ->
                _state.update { it.copy(meals = meals, loading = false) }
            }
        }
        // The route can name a meal (opened from search); show its detail
        // immediately instead of dropping the user on the full library.
        savedMealIdArg?.let(::open)
    }

    fun open(id: String) {
        viewModelScope.launch {
            val bundle = catalogRepository.savedMeal(id)
            _state.update {
                it.copy(
                    openBundle = bundle,
                    message = if (bundle == null) "Saved meal not found" else null,
                )
            }
        }
    }

    fun close() = _state.update { it.copy(openBundle = null) }

    fun setMeal(meal: String) = _state.update { it.copy(meal = meal) }

    /** Deletes a saved meal, including its item rows, after confirmation. */
    fun delete(id: String) {
        viewModelScope.launch {
            runCatching { catalogRepository.deleteSavedMeal(id) }
                .onSuccess {
                    _state.update { s ->
                        s.copy(
                            openBundle = if (s.openBundle?.meal?.id == id) null else s.openBundle,
                            message = "Deleted",
                        )
                    }
                }
                .onFailure { error ->
                    _state.update { it.copy(message = error.message ?: "Could not delete") }
                }
        }
    }

    /**
     * Logs the currently open bundle into the diary.
     *
     * Item nutrients are scaled by the requested multiplier so "half a saved
     * breakfast" lands as half of each component, not half of the calories only.
     */
    fun log(multiplier: Double = 1.0) {
        val current = _state.value
        val bundle = current.openBundle ?: return
        if (current.saving) return
        val scale = multiplier.coerceIn(0.05, 20.0)
        _state.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            runCatching {
                val items = bundle.items.takeIf { it.isNotEmpty() }
                if (items == null) {
                    // Degenerate meal with no items: log it as a single line using
                    // the meal's own total so nothing is silently lost.
                    val food = CatalogRepository.savedMealAsFood(bundle)
                    diaryRepository.logFood(
                        date = current.date,
                        meal = current.meal,
                        portion = Portion(
                            quantity = scale,
                            unit = FoodUnit.SERVING,
                            grams = food.servingGrams * scale,
                            servings = scale,
                            unitLabel = "serving",
                        ),
                        food = food,
                        timestamp = timestampFor(
                            date = current.date,
                            hour = clock.hourOfDay(),
                            minute = clock.minuteOfHour(),
                            zone = clock.zone(),
                        ),
                    )
                } else {
                    diaryRepository.logBundle(
                        date = current.date,
                        meal = current.meal,
                        lines = items.map { item ->
                            com.voidstack.fitness.diary.BundleLine(
                                foodId = item.foodId,
                                name = item.foodName,
                                brand = null,
                                quantity = item.quantity * scale,
                                unit = item.unit,
                                grams = item.grams * scale,
                                servings = scale,
                                nutrients = item.nutrients * scale,
                            )
                        },
                        timestamp = timestampFor(
                            date = current.date,
                            hour = clock.hourOfDay(),
                            minute = clock.minuteOfHour(),
                            zone = clock.zone(),
                        ),
                    )
                }
            }.onSuccess {
                _state.update {
                    it.copy(
                        saving = false,
                        saved = true,
                        message = "Logged \"${bundle.meal.name}\" to ${current.meal}",
                    )
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(saving = false, message = error.message ?: "Could not log")
                }
            }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }
}
