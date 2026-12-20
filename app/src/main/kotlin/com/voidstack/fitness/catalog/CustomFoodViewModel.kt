package com.voidstack.fitness.catalog

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.catalog.prefill.LabelPrefill
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.database.mapper.FoodModel
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.ui.components.NumericInput
import com.voidstack.fitness.ui.components.toDecimalOrNull
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.abs

/** The editable fields of a custom food. All values are strings on purpose. */
data class CustomFoodState(
    val loaded: Boolean = false,
    val editingId: String? = null,
    val name: String = "",
    val brand: String = "",
    val servingGrams: String = "100",
    val servingDescription: String = "",
    val piecesPerServing: String = "",
    val calories: String = "",
    val protein: String = "",
    val carbs: String = "",
    val fat: String = "",
    val fiber: String = "",
    val sugar: String = "",
    val saturatedFat: String = "",
    val sodium: String = "",
    val potassium: String = "",
    val calcium: String = "",
    val iron: String = "",
    val cholesterol: String = "",
    val barcode: String = "",
    val expandMicros: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: String? = null,
    /** Non-null when the form was seeded from an OCR label scan. */
    val prefillSource: String? = null,
    val warnings: List<String> = emptyList(),
) {
    val servingGramsValue: Double get() = servingGrams.toDecimalOrNull()?.takeIf { it > 0.0 } ?: 100.0

    val servingGramsError: String?
        get() = when {
            servingGrams.isBlank() -> "Enter serving size"
            servingGrams.toDecimalOrNull() == null -> "Enter a number"
            (servingGrams.toDecimalOrNull() ?: 0.0) <= 0.0 -> "Enter a number above 0"
            else -> null
        }

    val caloriesError: String?
        get() = when {
            calories.isBlank() -> "Enter calories"
            calories.toDecimalOrNull() == null -> "Enter a number"
            else -> null
        }

    /** Optional field: blank is fine; if present it must be a positive number. */
    val piecesError: String?
        get() {
            if (piecesPerServing.isBlank()) return null
            val v = piecesPerServing.toDecimalOrNull() ?: return "Enter a number"
            return if (v > 0.0) null else "Enter a number above 0"
        }

    /** Blank counts as zero for a nutrient; anything non-numeric is flagged. */
    fun nutrientError(raw: String): String? {
        if (raw.isBlank()) return null
        return if (raw.toDecimalOrNull() == null) "Enter a number" else null
    }

    /** The per-serving nutrients currently typed in. */
    val perServing: Nutrients
        get() = Nutrients(
            caloriesKcal = calories.toDoubleOrNull() ?: 0.0,
            proteinG = protein.toDoubleOrNull() ?: 0.0,
            carbsG = carbs.toDoubleOrNull() ?: 0.0,
            fatG = fat.toDoubleOrNull() ?: 0.0,
            fiberG = fiber.toDoubleOrNull() ?: 0.0,
            sugarG = sugar.toDoubleOrNull() ?: 0.0,
            saturatedFatG = saturatedFat.toDoubleOrNull() ?: 0.0,
            sodiumMg = sodium.toDoubleOrNull() ?: 0.0,
            potassiumMg = potassium.toDoubleOrNull() ?: 0.0,
            calciumMg = calcium.toDoubleOrNull() ?: 0.0,
            ironMg = iron.toDoubleOrNull() ?: 0.0,
            cholesterolMg = cholesterol.toDoubleOrNull() ?: 0.0,
        )

    /** Per-100 g view, which is what the food row stores. */
    val per100g: Nutrients
        get() = perServing.per100Grams(servingGramsValue)

    /**
     * Atwater check: kcal from macros should roughly match the stated calories.
     * Neither is "wrong" (labels round, fibre and alcohol both distort the sum)
     * but a >20% gap usually means a typo, so it is surfaced, not blocked.
     */
    val energyDrift: Double? get() = perServing.energyDriftKcal.takeIf { abs(it) > 0.0 }

    val canSave: Boolean
        get() = name.isNotBlank() &&
            servingGramsError == null &&
            caloriesError == null &&
            piecesError == null &&
            (calories.toDecimalOrNull() ?: -1.0) >= 0.0
}

/**
 * Create/edit a custom food.
 *
 * The form keeps every value as text so a partially-typed "1." is not destroyed
 * by a parse failure mid-keystroke. Validation happens on save, and the Atwater
 * drift is shown live because it is only useful before committing.
 */
@HiltViewModel
class CustomFoodViewModel @Inject constructor(
    private val catalogRepository: CatalogRepository,
    private val clock: AppClock,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val foodIdArg: String? = savedStateHandle.get<String>("foodId")?.takeIf { it.isNotBlank() }
    private val prefillArg: String? = savedStateHandle.get<String>("prefill")?.takeIf { it.isNotBlank() }

    private val _state = MutableStateFlow(CustomFoodState())
    val state: StateFlow<CustomFoodState> = _state.asStateFlow()

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        // OCR hand-off first: an unsaved scan is more urgent than any existing row.
        val prefill = prefillArg?.let(LabelPrefill::decode)
        if (prefill != null) {
            _state.value = prefill.toState()
            return
        }
        if (foodIdArg == null) {
            _state.update { it.copy(loaded = true) }
            return
        }
        val existing = catalogRepository.customFood(foodIdArg)
        if (existing == null) {
            _state.update { it.copy(loaded = true, error = "Food not found") }
            return
        }
        _state.value = existing.toState()
    }

    private fun FoodModel.toState(): CustomFoodState {
        val perServing = per100g.forGrams(servingGrams)
        return CustomFoodState(
            loaded = true,
            editingId = id,
            name = name,
            brand = brand.orEmpty(),
            servingGrams = trimNumber(servingGrams),
            servingDescription = servingDescription,
            piecesPerServing = gramsPerCount?.let(::trimNumber).orEmpty(),
            calories = trimNumber(perServing.caloriesKcal),
            protein = trimNumber(perServing.proteinG),
            carbs = trimNumber(perServing.carbsG),
            fat = trimNumber(perServing.fatG),
            fiber = trimNumber(perServing.fiberG),
            sugar = trimNumber(perServing.sugarG),
            saturatedFat = trimNumber(perServing.saturatedFatG),
            sodium = trimNumber(perServing.sodiumMg),
            potassium = trimNumber(perServing.potassiumMg),
            calcium = trimNumber(perServing.calciumMg),
            iron = trimNumber(perServing.ironMg),
            cholesterol = trimNumber(perServing.cholesterolMg),
            barcode = barcode.orEmpty(),
            expandMicros = perServing.fiberG > 0 || perServing.sodiumMg > 0,
        )
    }

    private fun trimNumber(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString()
        else "%.2f".format(value)

    // ------------------------------------------------------------- editing

    fun update(transform: (CustomFoodState) -> CustomFoodState) = _state.update(transform)

    fun setExpandMicros(expanded: Boolean) = _state.update { it.copy(expandMicros = expanded) }

    fun consumeError() = _state.update { it.copy(error = null) }

    // -------------------------------------------------------------- saving

    fun save() {
        val current = _state.value
        if (!current.canSave || current.saving) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            runCatching {
                catalogRepository.saveCustomFood(
                    existingId = current.editingId,
                    name = current.name,
                    brand = current.brand.ifBlank { null },
                    servingGrams = current.servingGramsValue,
                    servingDescription = current.servingDescription.ifBlank {
                        "${current.servingGramsValue.toInt()} g"
                    },
                    gramsPerCount = current.piecesPerServing.toDoubleOrNull()
                        ?.takeIf { it > 0.0 },
                    perServing = current.perServing,
                    barcode = current.barcode.ifBlank { null },
                    dietTags = emptyList(),
                    allergens = emptyList(),
                    now = clock.nowMillis(),
                )
            }.onSuccess {
                _state.update { it.copy(saving = false, saved = true) }
            }.onFailure { error ->
                _state.update {
                    it.copy(saving = false, error = error.message ?: "Could not save")
                }
            }
        }
    }

    fun delete() {
        val id = _state.value.editingId ?: return
        viewModelScope.launch {
            catalogRepository.deleteCustomFood(id)
            _state.update { it.copy(saved = true) }
        }
    }
}
