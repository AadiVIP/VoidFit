package com.voidstack.fitness.domain.calc

import kotlin.math.roundToInt

/** Measurement dimension. Count is item-based (eggs, slices) and resolves via gram weights. */
enum class Dimension { MASS, VOLUME, COUNT }

/**
 * A unit with a canonical conversion factor to its dimension's base unit:
 * grams for MASS, millilitres for VOLUME, items for COUNT.
 */
enum class FoodUnit(
    val dimension: Dimension,
    val toBaseFactor: Double,
    val symbol: String,
    val aliases: List<String>,
) {
    GRAM(Dimension.MASS, 1.0, "g", listOf("g", "gr", "gram", "grams", "gm")),
    KILOGRAM(Dimension.MASS, 1000.0, "kg", listOf("kg", "kilo", "kilos", "kilogram", "kilograms")),
    MILLIGRAM(Dimension.MASS, 0.001, "mg", listOf("mg", "milligram", "milligrams")),
    OUNCE(Dimension.MASS, 28.349523125, "oz", listOf("oz", "ounce", "ounces")),
    POUND(Dimension.MASS, 453.59237, "lb", listOf("lb", "lbs", "pound", "pounds")),

    MILLILITRE(Dimension.VOLUME, 1.0, "ml", listOf("ml", "millilitre", "milliliter", "milliliters")),
    LITRE(Dimension.VOLUME, 1000.0, "L", listOf("l", "lt", "liter", "litre", "liters", "litres")),
    TEASPOON(Dimension.VOLUME, 4.92892159375, "tsp", listOf("tsp", "teaspoon", "teaspoons", "t")),
    TABLESPOON(Dimension.VOLUME, 14.78676478125, "tbsp", listOf("tbsp", "tablespoon", "tablespoons", "tbs", "T")),
    FLUID_OUNCE(Dimension.VOLUME, 29.5735295625, "fl oz", listOf("floz", "fl oz", "fluid ounce")),
    CUP(Dimension.VOLUME, 236.5882365, "cup", listOf("cup", "cups", "c")),
    PINT(Dimension.VOLUME, 473.176473, "pt", listOf("pt", "pint", "pints")),
    QUART(Dimension.VOLUME, 946.352946, "qt", listOf("qt", "quart", "quarts")),
    GALLON(Dimension.VOLUME, 3785.411784, "gal", listOf("gal", "gallon", "gallons")),

    PIECE(Dimension.COUNT, 1.0, "pc", listOf("piece", "pieces", "pc", "pcs", "item", "items", "each", "ea")),
    SLICE(Dimension.COUNT, 1.0, "slice", listOf("slice", "slices")),
    SERVING(Dimension.COUNT, 1.0, "serving", listOf("serving", "servings", "portion", "portions")),
    ;

    companion object {
        /** Resolve a free-text unit token, case-insensitively. */
        fun parse(token: String): FoodUnit? {
            val t = token.trim().lowercase().trimEnd('.')
            if (t.isEmpty()) return null
            return entries.firstOrNull { u -> u.aliases.any { it.lowercase() == t } }
                ?: entries.firstOrNull { u -> u.symbol.lowercase() == t }
        }

        fun ofDimension(d: Dimension): List<FoodUnit> = entries.filter { it.dimension == d }
    }
}

/** How much one "piece/slice/serving" weighs, when the food declares it. */
data class ServingInfo(
    val unit: FoodUnit = FoodUnit.GRAM,
    val baseAmount: Double = 100.0,
    /** Grams per single count-unit (piece/slice/serving). Null when unknown. */
    val gramsPerCount: Double? = null,
    /** Grams per millilitre; density of the food. Defaults to water. */
    val densityGPerMl: Double = 1.0,
    val description: String = "100 g",
)

data class ConvertedAmount(
    val grams: Double,
    val millilitres: Double?,
    val baseValue: Double,
    val unit: FoodUnit,
    val exact: Boolean,
)

/**
 * Deterministic unit conversion. Cross-dimension conversion (volume -> mass) is
 * only allowed when a density is known, and count -> mass only when a per-count
 * gram weight is available. Nothing is ever guessed silently: conversions that
 * cannot be exact are flagged with [ConvertedAmount.exact] = false.
 */
object UnitConverter {

    fun toBase(amount: Double, unit: FoodUnit): Double = amount * unit.toBaseFactor

    /** Convert between two units of the same dimension. */
    fun convert(amount: Double, from: FoodUnit, to: FoodUnit): ConvertedAmount? {
        if (from.dimension != to.dimension) return null
        val base = toBase(amount, from)
        return ConvertedAmount(
            grams = if (from.dimension == Dimension.MASS) base else Double.NaN,
            millilitres = if (from.dimension == Dimension.VOLUME) base else null,
            baseValue = base / to.toBaseFactor,
            unit = to,
            exact = true,
        )
    }

    /**
     * Convert any amount/unit into grams using optional [serving] metadata and
     * an optional density override.
     */
    fun toGrams(
        amount: Double,
        unit: FoodUnit,
        serving: ServingInfo? = null,
        densityGPerMl: Double? = null,
    ): ConvertedAmount {
        val density = densityGPerMl ?: serving?.densityGPerMl ?: 1.0
        return when (unit.dimension) {
            Dimension.MASS -> {
                val g = toBase(amount, unit)
                ConvertedAmount(g, if (density > 0) g / density else null, g, FoodUnit.GRAM, true)
            }
            Dimension.VOLUME -> {
                val ml = toBase(amount, unit)
                ConvertedAmount(ml * density, ml, ml * density, unit, true)
            }
            Dimension.COUNT -> {
                val perCount = serving?.gramsPerCount
                if (perCount == null) {
                    ConvertedAmount(Double.NaN, null, amount, unit, false)
                } else {
                    val g = amount * perCount
                    ConvertedAmount(g, if (density > 0) g / density else null, amount, unit, true)
                }
            }
        }
    }

    /** Total grams represented by a serving descriptor. */
    fun servingGrams(serving: ServingInfo): Double = when (serving.unit.dimension) {
        Dimension.MASS -> toBase(serving.baseAmount, serving.unit)
        Dimension.VOLUME -> toBase(serving.baseAmount, serving.unit) * serving.densityGPerMl
        Dimension.COUNT -> (serving.gramsPerCount ?: 0.0) * serving.baseAmount
    }

    /**
     * Normalise a mixed-unit ingredient list into grams, preserving any entries
     * that genuinely cannot be resolved (so the grocery list can still show them).
     */
    fun aggregateIngredients(
        ingredients: List<Triple<Double, FoodUnit, ServingInfo?>>,
    ): Pair<Double, List<Triple<Double, FoodUnit, ServingInfo?>>> {
        var total = 0.0
        val unresolved = mutableListOf<Triple<Double, FoodUnit, ServingInfo?>>()
        for ((amount, unit, serving) in ingredients) {
            val g = toGrams(amount, unit, serving)
            if (g.grams.isNaN() || g.grams <= 0.0) unresolved += Triple(amount, unit, serving)
            else total += g.grams
        }
        return total to unresolved
    }

    /**
     * Best human-readable form for a gram total: kg above 1000 g, otherwise g.
     * Rounds to one decimal for kilograms and whole grams below 100 g.
     */
    fun humanizeGrams(grams: Double): String = when {
        grams >= 1000.0 -> "%.2f kg".format(grams / 1000.0)
        grams >= 100.0 -> "${grams.roundToInt()} g"
        grams >= 10.0 -> "%.1f g".format(grams)
        else -> "%.1f g".format(grams)
    }

    fun humanizeMl(ml: Double): String = when {
        ml >= 1000.0 -> "%.2f L".format(ml / 1000.0)
        else -> "${ml.roundToInt()} ml"
    }

    /** Convert ml <-> fl oz for the hydration widget. */
    fun mlToFlOz(ml: Double): Double = ml / FoodUnit.FLUID_OUNCE.toBaseFactor
    fun flOzToMl(flOz: Double): Double = flOz * FoodUnit.FLUID_OUNCE.toBaseFactor

    /** Metric <-> imperial weight display helper. */
    fun kgToLb(kg: Double): Double = kg / 0.45359237
    fun lbToKg(lb: Double): Double = lb * 0.45359237
    fun cmToIn(cm: Double): Double = cm / 2.54
    fun inToCm(inches: Double): Double = inches * 2.54
}
