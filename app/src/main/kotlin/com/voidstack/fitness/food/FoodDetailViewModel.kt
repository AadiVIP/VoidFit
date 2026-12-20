package com.voidstack.fitness.food

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.catalog.CatalogRepository
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.database.dao.FoodDao
import com.voidstack.fitness.database.mapper.FoodMapper
import com.voidstack.fitness.database.mapper.FoodModel
import com.voidstack.fitness.diary.BundleLine
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.diary.model.Portion
import com.voidstack.fitness.diary.timestampFor
import com.voidstack.fitness.domain.calc.FoodUnit
import com.voidstack.fitness.domain.calc.UnitConverter
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.ui.components.NumericInput
import com.voidstack.fitness.ui.components.toDecimalOrNull
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import javax.inject.Inject

/** How the user is expressing the portion. */
enum class PortionMode { SERVINGS, GRAMS, UNITS }

/**
 * Food detail state.
 *
 * Portion is stored as a mode plus a scalar rather than a single grams value so
 * the UI can render "1.5 servings" back to the user after they typed that, and a
 * unit switch does not throw away their input.
 */
data class FoodDetailState(
    val loaded: Boolean = false,
    val missing: Boolean = false,
    val food: FoodModel? = null,
    val mode: PortionMode = PortionMode.SERVINGS,
    // Raw drafts for the three portion modes. Never clamped: out-of-range text
    // stays on screen and surfaces through [amountError].
    val servingsInput: String = "1",
    val gramsInput: String = "100",
    val unitsInput: String = "1",
    val meal: String = "Breakfast",
    val date: LocalDate,
    val hour: Int = 12,
    val minute: Int = 0,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val message: String? = null,
    /** Set when the food is a saved meal, so the bundle can be expanded. */
    val savedMealId: String? = null,
    val recipeId: String? = null,
) {
    val servings: Double get() = servingsInput.toDecimalOrNull() ?: 0.0
    val grams: Double get() = gramsInput.toDecimalOrNull() ?: 0.0
    val units: Double get() = unitsInput.toDecimalOrNull() ?: 0.0

    /** The draft string for whichever mode is active. */
    val amountInput: String
        get() = when (mode) {
            PortionMode.SERVINGS -> servingsInput
            PortionMode.GRAMS -> gramsInput
            PortionMode.UNITS -> unitsInput
        }

    /** Null when the active amount field is valid; otherwise a message for it. */
    val amountError: String?
        get() = when (mode) {
            PortionMode.SERVINGS -> when {
                servingsInput.isBlank() -> "Enter servings"
                servingsInput.toDecimalOrNull() == null -> "Enter a number"
                servings !in 0.1..100.0 -> "Enter 0.1–100 servings"
                else -> null
            }
            PortionMode.GRAMS -> when {
                gramsInput.isBlank() -> "Enter grams"
                gramsInput.toDecimalOrNull() == null -> "Enter a number"
                grams !in 1.0..100_000.0 -> "Enter at least 1 g"
                else -> null
            }
            PortionMode.UNITS -> when {
                unitsInput.isBlank() -> "Enter pieces"
                unitsInput.toDecimalOrNull() == null -> "Enter a number"
                units !in 0.1..100.0 -> "Enter 0.1–100 pieces"
                else -> null
            }
        }

    /** True only when a valid amount is present — the Log button gates on this. */
    val canLog: Boolean
        get() = food != null && amountError == null && (portion?.grams ?: 0.0) > 0.0

    /** The resolved portion for the current mode. */
    val portion: Portion?
        get() {
            val food = food ?: return null
            return when (mode) {
                PortionMode.SERVINGS -> Portion(
                    quantity = servings,
                    unit = FoodUnit.SERVING,
                    grams = food.servingGrams * servings,
                    servings = servings,
                    unitLabel = "serving",
                )
                PortionMode.GRAMS -> Portion.grams(grams, food.servingGrams)
                PortionMode.UNITS -> {
                    val perCount = food.gramsPerCount
                    if (perCount != null) {
                        Portion(
                            quantity = units,
                            unit = FoodUnit.PIECE,
                            grams = perCount * units,
                            servings = food.servingGrams.let { s ->
                                if (s > 0) (perCount * units) / s else units
                            },
                            unitLabel = "piece",
                        )
                    } else {
                        Portion.grams(grams, food.servingGrams)
                    }
                }
            }
        }

    /** Nutrition preview for the current portion. */
    val preview: Nutrients
        get() {
            val food = food ?: return Nutrients.EMPTY
            return food.per100g.forGrams(portion?.grams ?: 0.0)
        }

    /** True when the food can be counted in pieces/slices. */
    val supportsUnits: Boolean get() = (food?.gramsPerCount ?: 0.0) > 0.0
}

/**
 * Food detail and serving picker.
 *
 * The screen is reached from search, barcode scanning, OCR, and the diary, and
 * in every case the job is the same: show honest nutrition for a chosen weight,
 * let the user adjust it, then write one snapshot into the diary.
 */
@HiltViewModel
class FoodDetailViewModel @Inject constructor(
    private val foodDao: FoodDao,
    private val catalogRepository: CatalogRepository,
    private val diaryRepository: DiaryRepository,
    private val clock: AppClock,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val foodId: String = savedStateHandle["foodId"] ?: ""
    private val mealArg: String = savedStateHandle["meal"] ?: "Breakfast"
    private val dateArg: String = savedStateHandle["date"] ?: clock.today().toString()

    private val _state = MutableStateFlow(
        FoodDetailState(
            date = runCatching { LocalDate.parse(dateArg) }.getOrDefault(clock.today()),
            meal = mealArg,
            hour = clock.hourOfDay(),
            minute = clock.minuteOfHour(),
        ),
    )
    val state: StateFlow<FoodDetailState> = _state.asStateFlow()

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        if (foodId.isBlank()) {
            _state.update { it.copy(loaded = true, missing = true) }
            return
        }
        // Recipes and saved meals are not food rows; they are composed on the fly.
        val recipe = catalogRepository.recipe(foodId)
        if (recipe != null) {
            val food = CatalogRepository.recipeAsFood(recipe)
            applyFood(food, recipeId = recipe.recipe.id)
            return
        }
        val savedMeal = catalogRepository.savedMeal(foodId)
        if (savedMeal != null) {
            val food = CatalogRepository.savedMealAsFood(savedMeal)
            applyFood(food, savedMealId = savedMeal.meal.id)
            return
        }
        val entity = foodDao.findById(foodId)
        if (entity == null) {
            _state.update { it.copy(loaded = true, missing = true) }
            return
        }
        applyFood(FoodMapper.toModel(entity))
    }

    private fun applyFood(food: FoodModel, savedMealId: String? = null, recipeId: String? = null) {
        _state.update {
            it.copy(
                loaded = true,
                food = food,
                servingsInput = "1",
                gramsInput = NumericInput.format(food.servingGrams, 1),
                unitsInput = "1",
                savedMealId = savedMealId ?: it.savedMealId,
                recipeId = recipeId ?: it.recipeId,
            )
        }
    }

    fun setMode(mode: PortionMode) {
        val current = _state.value
        val food = current.food ?: return
        val grams = current.portion?.grams?.takeIf { it > 0.0 } ?: food.servingGrams
        val servings = if (food.servingGrams > 0) grams / food.servingGrams else 1.0
        val units = food.gramsPerCount?.let { per -> if (per > 0) grams / per else 1.0 } ?: 1.0
        _state.update {
            it.copy(
                mode = mode,
                servingsInput = NumericInput.format(servings, 2),
                gramsInput = NumericInput.format(grams, 1),
                unitsInput = NumericInput.format(units, 2),
            )
        }
    }

    // Raw text setters: filter illegal characters only, never clamp.
    fun setServingsInput(raw: String) = _state.update {
        it.copy(servingsInput = NumericInput.filterDecimal(raw, maxIntegerDigits = 4, maxDecimals = 2))
    }

    fun setGramsInput(raw: String) = _state.update {
        it.copy(gramsInput = NumericInput.filterDecimal(raw, maxIntegerDigits = 6, maxDecimals = 1))
    }

    fun setUnitsInput(raw: String) = _state.update {
        it.copy(unitsInput = NumericInput.filterDecimal(raw, maxIntegerDigits = 4, maxDecimals = 2))
    }

    fun setServings(value: Double) = _state.update {
        it.copy(servingsInput = NumericInput.format(value, 2))
    }

    fun setGrams(value: Double) = _state.update {
        it.copy(gramsInput = NumericInput.format(value, 1))
    }

    fun setUnits(value: Double) = _state.update {
        it.copy(unitsInput = NumericInput.format(value, 2))
    }

    fun setMeal(meal: String) = _state.update { it.copy(meal = meal) }

    fun setTime(hour: Int, minute: Int) = _state.update {
        it.copy(hour = hour.coerceIn(0, 23), minute = minute.coerceIn(0, 59))
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    /** Writes the current portion into the diary. */
    fun log() {
        val current = _state.value
        val food = current.food ?: return
        if (current.amountError != null) return
        val portion = current.portion ?: return
        if (current.saving) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            runCatching {
                val timestamp = timestampFor(current.date, current.hour, current.minute, clock.zone())

                // A saved meal keeps its item breakdown so the diary shows the
                // parts rather than one opaque line.
                val bundleId = current.savedMealId
                if (bundleId != null) {
                    val bundle = catalogRepository.savedMeal(bundleId)
                    if (bundle != null && bundle.items.isNotEmpty()) {
                        val scale = if (food.servingGrams > 0) portion.grams / food.servingGrams else 1.0
                        val lines = bundle.items.map { item ->
                            BundleLine(
                                foodId = item.foodId,
                                name = item.foodName,
                                brand = null,
                                quantity = item.quantity,
                                unit = item.unit,
                                grams = item.grams,
                                servings = 1.0,
                                nutrients = item.nutrients * scale,
                            )
                        }
                        diaryRepository.logBundle(
                            date = current.date,
                            meal = current.meal,
                            lines = lines,
                            timestamp = timestamp,
                        )
                    }
                } else {
                    diaryRepository.logFood(
                        date = current.date,
                        meal = current.meal,
                        portion = portion,
                        food = food,
                        timestamp = timestamp,
                    )
                }
                if (current.food.id.isNotBlank() && current.recipeId == null && current.savedMealId == null) {
                    runCatching { foodDao.incrementPopularity(food.id) }
                }
            }.onSuccess {
                _state.update {
                    it.copy(
                        saving = false,
                        saved = true,
                        message = "Logged ${food.name} to ${current.meal}",
                    )
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(saving = false, message = error.message ?: "Could not log")
                }
            }
        }
    }

    /** Nutrition for an arbitrary weight, for the "what if" preview slider. */
    fun previewForGrams(grams: Double): Nutrients =
        _state.value.food?.per100g?.forGrams(grams) ?: Nutrients.EMPTY
}

/** Clock helpers in the local timezone. */
private fun AppClock.hourOfDay(): Int =
    kotlinx.datetime.Instant.fromEpochMilliseconds(nowMillis()).toLocalDateTime(zone()).hour

private fun AppClock.minuteOfHour(): Int =
    kotlinx.datetime.Instant.fromEpochMilliseconds(nowMillis()).toLocalDateTime(zone()).minute
