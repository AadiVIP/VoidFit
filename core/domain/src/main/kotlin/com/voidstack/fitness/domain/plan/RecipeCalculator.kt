package com.voidstack.fitness.domain.plan

import com.voidstack.fitness.domain.calc.FoodUnit
import com.voidstack.fitness.domain.calc.ServingInfo
import com.voidstack.fitness.domain.calc.UnitConverter
import kotlin.math.roundToInt

/** Ingredient line inside a recipe, in the user's chosen unit. */
data class RecipeIngredientInput(
    val name: String,
    val amount: Double,
    val unit: FoodUnit,
    val gramsResolved: Double,
    val caloriesPer100g: Double = 0.0,
    val aisle: String = "Other",
    val servingInfo: ServingInfo? = null,
    val isOptional: Boolean = false,
)

/** Recipe as authored: raw ingredients plus a final cooked yield. */
data class RecipeDraft(
    val name: String,
    val ingredients: List<RecipeIngredientInput>,
    val servings: Int = 1,
    /** Weight after cooking (e.g. water evaporates). Null = use raw sum. */
    val cookedYieldGrams: Double? = null,
    val notes: String = "",
) {
    val rawTotalGrams: Double get() = ingredients.sumOf { it.gramsResolved }
    val effectiveYieldGrams: Double get() = cookedYieldGrams?.takeIf { it > 0.0 } ?: rawTotalGrams
}

/** Fully resolved recipe maths, ready for persistence. */
data class RecipeAnalysis(
    val rawTotalGrams: Double,
    val cookedYieldGrams: Double,
    val yieldRatio: Double,
    val totalNutrients: com.voidstack.fitness.domain.model.Nutrients,
    val perServingNutrients: com.voidstack.fitness.domain.model.Nutrients,
    val per100gNutrients: com.voidstack.fitness.domain.model.Nutrients,
    val servings: Int,
    val servingGrams: Double,
    val unresolvedIngredients: List<String>,
) {
    val isValid: Boolean get() = rawTotalGrams > 0.0 && servings > 0
}

/** Weight of one food after cooking relative to raw — a small reference table. */
object CookedYield {

    private val ratios = mapOf(
        "rice" to 3.0,
        "white rice" to 3.0,
        "brown rice" to 3.0,
        "pasta" to 2.3,
        "spaghetti" to 2.3,
        "noodles" to 2.3,
        "quinoa" to 3.0,
        "oats" to 3.0,
        "oatmeal" to 3.0,
        "lentils" to 2.5,
        "dal" to 2.5,
        "beans" to 2.4,
        "chickpeas" to 2.4,
        "chicken breast" to 0.75,
        "chicken" to 0.75,
        "beef" to 0.72,
        "pork" to 0.72,
        "fish" to 0.85,
        "salmon" to 0.85,
        "vegetables" to 0.9,
        "spinach" to 0.9,
    )

    /** Suggested cooked yield for a named base ingredient. Defaults to 1.0. */
    fun ratioFor(name: String): Double {
        val n = name.lowercase()
        return ratios.entries
            .filter { n.contains(it.key) }
            .maxByOrNull { it.key.length }
            ?.value ?: 1.0
    }

    fun estimate(name: String, rawGrams: Double): Double = rawGrams * ratioFor(name)
}

object RecipeCalculator {

    /**
     * Resolve a recipe draft into complete nutrition maths.
     *
     * Key rule: nutrients are computed from RAW ingredient weights (raw weights
     * are what carry per-100g data), then portions are expressed against the
     * FINAL cooked yield so a serving feels like a real plate of food.
     */
    fun analyze(draft: RecipeDraft): RecipeAnalysis {
        val totalNutrients = draft.ingredients.fold(
            com.voidstack.fitness.domain.model.Nutrients.EMPTY,
        ) { acc, ing ->
            acc + com.voidstack.fitness.domain.model.Nutrients(
                caloriesKcal = ing.caloriesPer100g * (ing.gramsResolved / 100.0),
            )
        }

        val raw = draft.rawTotalGrams
        val cooked = draft.effectiveYieldGrams
        val yieldRatio = if (raw > 0.0) cooked / raw else 1.0
        val servings = draft.servings.coerceAtLeast(1)
        val servingGrams = if (servings > 0) cooked / servings else 0.0

        return RecipeAnalysis(
            rawTotalGrams = raw,
            cookedYieldGrams = cooked,
            yieldRatio = yieldRatio,
            totalNutrients = totalNutrients,
            perServingNutrients = totalNutrients * (1.0 / servings),
            per100gNutrients = if (cooked > 0.0) totalNutrients * (100.0 / cooked)
            else com.voidstack.fitness.domain.model.Nutrients.EMPTY,
            servings = servings,
            servingGrams = servingGrams,
            unresolvedIngredients = draft.ingredients
                .filter { it.gramsResolved.isNaN() || it.gramsResolved <= 0.0 }
                .map { it.name },
        )
    }

    /**
     * Full nutrient analysis when ingredients carry complete nutrient payloads
     * rather than just calories.
     */
    fun analyzeDetailed(
        ingredients: List<Pair<Double, com.voidstack.fitness.domain.model.Nutrients>>,
        cookedYieldGrams: Double,
        servings: Int,
    ): RecipeAnalysis {
        val total = ingredients.fold(com.voidstack.fitness.domain.model.Nutrients.EMPTY) { acc, (g, per100) ->
            acc + per100.forGrams(g)
        }
        val raw = ingredients.sumOf { it.first }
        val cooked = if (cookedYieldGrams > 0) cookedYieldGrams else raw
        val s = servings.coerceAtLeast(1)
        return RecipeAnalysis(
            rawTotalGrams = raw,
            cookedYieldGrams = cooked,
            yieldRatio = if (raw > 0) cooked / raw else 1.0,
            totalNutrients = total,
            perServingNutrients = total * (1.0 / s),
            per100gNutrients = if (cooked > 0) total * (100.0 / cooked)
            else com.voidstack.fitness.domain.model.Nutrients.EMPTY,
            servings = s,
            servingGrams = if (s > 0) cooked / s else 0.0,
            unresolvedIngredients = emptyList(),
        )
    }

    /**
     * Convert a per-100g nutrient payload into a serving-based payload given the
     * serving's gram weight.
     */
    fun servingFromPer100g(
        per100g: com.voidstack.fitness.domain.model.Nutrients,
        servingGrams: Double,
    ): com.voidstack.fitness.domain.model.Nutrients = per100g.forGrams(servingGrams)

    /** Reverse: a serving payload back to a per-100g reference. */
    fun per100gFromServing(
        serving: com.voidstack.fitness.domain.model.Nutrients,
        servingGrams: Double,
    ): com.voidstack.fitness.domain.model.Nutrients = serving.per100Grams(servingGrams)

    /** Scale a recipe's serving count while keeping the dish identical. */
    fun rescaleServings(analysis: RecipeAnalysis, newServings: Int): RecipeAnalysis {
        val s = newServings.coerceAtLeast(1)
        return analysis.copy(
            servings = s,
            perServingNutrients = analysis.totalNutrients * (1.0 / s),
            servingGrams = if (s > 0) analysis.cookedYieldGrams / s else 0.0,
        )
    }

    /** Human-readable portion label: "1 serving (312 g)". */
    fun portionLabel(servings: Double, servingGrams: Double): String {
        val s = if (servings == servings.roundToInt().toDouble()) {
            servings.roundToInt().toString()
        } else "%.2f".format(servings)
        return "$s serving${if (servings != 1.0) "s" else ""} (${servingGrams.roundToInt()} g)"
    }
}

/** Grocery aggregation output. */
data class GroceryLine(
    val name: String,
    val aisle: String,
    val totalGrams: Double,
    val display: String,
    val unresolved: Boolean = false,
    val checked: Boolean = false,
    val sourceRecipes: List<String> = emptyList(),
)

object GroceryListBuilder {

    /** Aisle ordering so the list reads like a walk through the shop. */
    private val AISLE_ORDER = listOf(
        "Produce", "Meat & Seafood", "Dairy & Eggs", "Bakery",
        "Pantry", "Frozen", "Beverages", "Spices", "Other",
    )

    /**
     * Aggregate ingredients across a set of planned recipe servings.
     * Compatible units are normalised into grams; incompatible unit systems are
     * kept as separate unresolved lines rather than silently summed.
     */
    fun build(
        lines: List<GrocerySourceLine>,
    ): List<GroceryLine> {
        val grouped = mutableMapOf<String, MutableList<GrocerySourceLine>>()
        lines.forEach { line ->
            val key = com.voidstack.fitness.domain.search.FoodSearchRanker.normalize(line.name)
            grouped.getOrPut(key) { mutableListOf() }.add(line)
        }

        return grouped.map { (_, group) ->
            val first = group.first()
            val totalGrams = group.sumOf { it.grams }
            val unresolved = group.any { it.grams.isNaN() || it.grams <= 0.0 }
            GroceryLine(
                name = first.name,
                aisle = first.aisle,
                totalGrams = totalGrams,
                display = if (unresolved) {
                    group.joinToString(", ") { it.originalDisplay }
                } else {
                    UnitConverter.humanizeGrams(totalGrams)
                },
                unresolved = unresolved,
                sourceRecipes = group.map { it.recipeName }.distinct(),
            )
        }.sortedWith(
            compareBy<GroceryLine> { AISLE_ORDER.indexOf(it.aisle).let { i -> if (i < 0) 99 else i } }
                .thenBy { it.name.lowercase() },
        )
    }

    fun aisles(): List<String> = AISLE_ORDER

    /** Progress for the shopping list UI: checked / total. */
    fun progress(lines: List<GroceryLine>): Float {
        if (lines.isEmpty()) return 0f
        return lines.count { it.checked }.toFloat() / lines.size
    }

    /** Merge two lists, keeping newest check state and summing quantities. */
    fun merge(existing: List<GroceryLine>, incoming: List<GroceryLine>): List<GroceryLine> {
        val byName = existing.associateBy { com.voidstack.fitness.domain.search.FoodSearchRanker.normalize(it.name) }
            .toMutableMap()
        incoming.forEach { line ->
            val key = com.voidstack.fitness.domain.search.FoodSearchRanker.normalize(line.name)
            val prev = byName[key]
            byName[key] = if (prev == null) line else prev.copy(
                totalGrams = prev.totalGrams + line.totalGrams,
                display = UnitConverter.humanizeGrams(prev.totalGrams + line.totalGrams),
                sourceRecipes = (prev.sourceRecipes + line.sourceRecipes).distinct(),
            )
        }
        return byName.values.sortedBy { AISLE_ORDER.indexOf(it.aisle).let { i -> if (i < 0) 99 else i } }
    }
}

/** Input row for grocery aggregation. */
data class GrocerySourceLine(
    val name: String,
    val aisle: String,
    val grams: Double,
    val recipeName: String,
    val originalDisplay: String,
)
