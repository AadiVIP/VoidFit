package com.voidstack.fitness.catalog

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.data.search.FoodSearchRepository
import com.voidstack.fitness.database.mapper.FoodModel
import com.voidstack.fitness.domain.calc.FoodUnit
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.domain.plan.CookedYield
import com.voidstack.fitness.domain.plan.RecipeAnalysis
import com.voidstack.fitness.domain.plan.RecipeCalculator
import com.voidstack.fitness.domain.plan.RecipeIngredientInput
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One editable ingredient line. */
data class IngredientLine(
    val key: String,
    val foodId: String?,
    val name: String,
    val gramsText: String,
    val per100g: Nutrients,
    val caloriesPer100g: Double,
) {
    val grams: Double get() = gramsText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0

    val gramsError: String?
        get() = when {
            gramsText.isBlank() -> "Enter grams"
            gramsText.toDoubleOrNull() == null -> "Enter a number"
            (gramsText.toDoubleOrNull() ?: 0.0) <= 0.0 -> "Above 0"
            else -> null
        }
}

/** Recipe builder state. */
data class RecipeBuilderState(
    val loaded: Boolean = false,
    val editingId: String? = null,
    val name: String = "",
    val description: String = "",
    val servingsText: String = "4",
    val cookedYieldText: String = "",
    val ingredients: List<IngredientLine> = emptyList(),
    val analysis: RecipeAnalysis? = null,
    val energyDrift: Double = 0.0,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: String? = null,
    /** Search panel. */
    val searchQuery: String = "",
    val searchResults: List<FoodModel> = emptyList(),
    val searching: Boolean = false,
) {
    val servings: Int get() = servingsText.toIntOrNull()?.takeIf { it > 0 } ?: 1

    val servingsError: String?
        get() = when {
            servingsText.isBlank() -> "Enter servings"
            servingsText.toIntOrNull() == null -> "Enter a whole number"
            servingsText.toIntOrNull() !in 1..100 -> "Enter 1–100 servings"
            else -> null
        }

    val cookedYieldError: String?
        get() {
            if (cookedYieldText.isBlank()) return null
            val v = cookedYieldText.toDoubleOrNull() ?: return "Enter a number"
            return if (v > 0.0) null else "Above 0"
        }

    val rawTotalGrams: Double get() = ingredients.sumOf { it.grams }

    val canSave: Boolean
        get() = name.isNotBlank() &&
            servingsError == null &&
            cookedYieldError == null &&
            ingredients.isNotEmpty() &&
            ingredients.none { it.gramsError != null } &&
            rawTotalGrams > 0.0

    /** Suggested cooked yield based on the first named ingredient. */
    fun suggestedCookedYield(): Double =
        ingredients.firstOrNull()?.let { CookedYield.estimate(it.name, rawTotalGrams) }
            ?: rawTotalGrams
}

/**
 * Recipe builder.
 *
 * Nutrition is computed from raw weights (that is what per-100 g data describes),
 * but portions are expressed against the cooked yield, so "one serving" matches
 * the plate rather than the mixing bowl. The analysis is recomputed on every
 * keystroke because the whole point of the screen is watching the per-serving
 * number move as you adjust the recipe.
 */
@HiltViewModel
class RecipeBuilderViewModel @Inject constructor(
    private val catalogRepository: CatalogRepository,
    private val searchRepository: FoodSearchRepository,
    private val clock: AppClock,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val recipeIdArg: String? =
        savedStateHandle.get<String>("recipeId")?.takeIf { it.isNotBlank() }

    private val _state = MutableStateFlow(RecipeBuilderState())
    val state: StateFlow<RecipeBuilderState> = _state.asStateFlow()

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        if (recipeIdArg == null) {
            _state.update { it.copy(loaded = true) }
            return
        }
        val bundle = catalogRepository.recipe(recipeIdArg)
        if (bundle == null) {
            _state.update { it.copy(loaded = true, error = "Recipe not found") }
            return
        }
        val lines = bundle.ingredients.map { ingredient ->
            IngredientLine(
                key = ingredient.id,
                foodId = ingredient.foodId,
                name = ingredient.name,
                gramsText = trim(ingredient.gramsResolved),
                per100g = Nutrients.EMPTY,
                caloriesPer100g = 0.0,
            )
        }
        _state.update {
            it.copy(
                loaded = true,
                editingId = bundle.recipe.id,
                name = bundle.recipe.name,
                description = bundle.recipe.description.orEmpty(),
                servingsText = bundle.recipe.servings.toString(),
                cookedYieldText = trim(bundle.recipe.cookedYieldGrams),
                ingredients = lines,
            )
        }
        recompute()
    }

    private fun trim(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString()
        else "%.1f".format(value)

    // ------------------------------------------------------------- editing

    fun setName(value: String) = update { it.copy(name = value) }

    fun setDescription(value: String) = update { it.copy(description = value) }

    fun setServings(value: String) = update {
        it.copy(servingsText = com.voidstack.fitness.ui.components.NumericInput.filterInteger(value, maxDigits = 3))
    }

    fun setCookedYield(value: String) = update {
        it.copy(
            cookedYieldText = com.voidstack.fitness.ui.components.NumericInput.filterDecimal(
                value,
                maxIntegerDigits = 5,
                maxDecimals = 1,
            ),
        )
    }

    fun useSuggestedYield() = update {
        it.copy(cookedYieldText = trim(it.suggestedCookedYield()))
    }

    fun removeIngredient(key: String) = update {
        it.copy(ingredients = it.ingredients.filterNot { line -> line.key == key })
    }

    fun setIngredientGrams(key: String, grams: String) = update { current ->
        val filtered = com.voidstack.fitness.ui.components.NumericInput.filterDecimal(
            grams,
            maxIntegerDigits = 5,
            maxDecimals = 1,
        )
        current.copy(
            ingredients = current.ingredients.map { line ->
                if (line.key == key) line.copy(gramsText = filtered) else line
            },
        )
    }

    fun consumeError() = update { it.copy(error = null) }

    private fun update(transform: (RecipeBuilderState) -> RecipeBuilderState) {
        _state.update(transform)
        recompute()
    }

    // -------------------------------------------------------------- search

    fun setSearchQuery(query: String) {
        update { it.copy(searchQuery = query) }
        if (query.isBlank()) {
            update { it.copy(searchResults = emptyList(), searching = false) }
            return
        }
        viewModelScope.launch {
            update { it.copy(searching = true) }
            val results = runCatching { searchRepository.searchLocal(query, limit = 15) }
                .getOrDefault(emptyList())
                .map { it.food }
            update { it.copy(searchResults = results, searching = false) }
        }
    }

    fun addFood(food: FoodModel) {
        val key = "ing_${clock.nowMillis()}_${food.id}"
        // Default to one declared serving in grams — the number the user already
        // knows — rather than the meaningless "100 g" default.
        val grams = food.servingGrams.takeIf { it > 0 } ?: 100.0
        update {
            it.copy(
                ingredients = it.ingredients + IngredientLine(
                    key = key,
                    foodId = food.id,
                    name = food.name,
                    gramsText = trim(grams),
                    per100g = food.per100g,
                    caloriesPer100g = food.per100g.caloriesKcal,
                ),
                searchQuery = "",
                searchResults = emptyList(),
            )
        }
    }

    /** Adds an ad-hoc line with typed-in calories, for things not in the database. */
    fun addManualLine(name: String, grams: String, caloriesPer100g: String) {
        if (name.isBlank()) return
        val key = "man_${clock.nowMillis()}"
        update {
            it.copy(
                ingredients = it.ingredients + IngredientLine(
                    key = key,
                    foodId = null,
                    name = name.trim(),
                    gramsText = grams.filter { c -> c.isDigit() || c == '.' },
                    per100g = Nutrients(
                        caloriesKcal = caloriesPer100g.toDoubleOrNull() ?: 0.0,
                    ),
                    caloriesPer100g = caloriesPer100g.toDoubleOrNull() ?: 0.0,
                ),
            )
        }
    }

    // ------------------------------------------------------------ analysis

    /**
     * Recomputes the full analysis.
     *
     * Uses [RecipeCalculator.analyzeDetailed] so the macro breakdown is carried
     * through, not just calories: a recipe that only knows its kcal cannot feed
     * the dashboard's macro bars.
     */
    fun recompute() {
        val s = _state.value
        val pairs = s.ingredients.map { it.grams to it.per100g }
        val cooked = s.cookedYieldText.toDoubleOrNull()?.takeIf { it > 0.0 }
            ?: s.rawTotalGrams
        val analysis = if (pairs.isEmpty()) null else RecipeCalculator.analyzeDetailed(
            ingredients = pairs,
            cookedYieldGrams = cooked,
            servings = s.servings,
        )
        val drift = analysis?.perServingNutrients?.energyDriftKcal ?: 0.0
        _state.update { it.copy(analysis = analysis, energyDrift = drift) }
    }

    fun save() {
        val current = _state.value
        if (!current.canSave || current.saving) return
        val analysis = current.analysis
        if (analysis == null || !analysis.isValid) {
            _state.update { it.copy(error = "Add at least one ingredient with a weight") }
            return
        }
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            runCatching {
                val draft = com.voidstack.fitness.domain.plan.RecipeDraft(
                    name = current.name,
                    ingredients = current.ingredients.map { line ->
                        RecipeIngredientInput(
                            name = line.name,
                            amount = line.grams,
                            unit = FoodUnit.GRAM,
                            gramsResolved = line.grams,
                            caloriesPer100g = line.caloriesPer100g,
                        )
                    },
                    servings = current.servings,
                    cookedYieldGrams = current.cookedYieldText.toDoubleOrNull()
                        ?.takeIf { it > 0.0 },
                )
                catalogRepository.saveRecipe(
                    existingId = current.editingId,
                    draft = draft,
                    analysis = analysis,
                    description = current.description.ifBlank { null },
                    now = clock.nowMillis(),
                )
            }.onSuccess {
                _state.update { it.copy(saving = false, saved = true) }
            }.onFailure { error ->
                _state.update {
                    it.copy(saving = false, error = error.message ?: "Could not save recipe")
                }
            }
        }
    }
}
