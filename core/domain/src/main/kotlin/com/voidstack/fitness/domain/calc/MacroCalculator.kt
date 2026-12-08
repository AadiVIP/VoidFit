package com.voidstack.fitness.domain.calc

import com.voidstack.fitness.domain.model.Nutrients
import kotlin.math.abs
import kotlin.math.roundToInt

/** How the user expresses macro targets. */
enum class MacroMode { PERCENTAGE, GRAMS }

/** A macro target expressed in both grams and percent, always consistent. */
data class MacroTargets(
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val caloriesKcal: Double,
    val proteinPct: Double,
    val carbsPct: Double,
    val fatPct: Double,
) {
    val totalPct: Double get() = proteinPct + carbsPct + fatPct
    val isValid: Boolean get() = abs(totalPct - 100.0) < 0.5 && caloriesKcal > 0

    fun toNutrients(): Nutrients = Nutrients(
        caloriesKcal = caloriesKcal,
        proteinG = proteinG,
        carbsG = carbsG,
        fatG = fatG,
    )
}

data class MacroSplit(
    val protein: Double,
    val carbs: Double,
    val fat: Double,
) {
    val sum: Double get() = protein + carbs + fat

    /** Renormalises so the three ratios sum to exactly 1.0. */
    fun normalized(): MacroSplit {
        val s = sum
        require(s > 0) { "Macro split must have positive total" }
        return MacroSplit(protein / s, carbs / s, fat / s)
    }

    companion object {
        val BALANCED = MacroSplit(0.30, 0.40, 0.30)
        val HIGH_PROTEIN = MacroSplit(0.40, 0.30, 0.30)
        val LOW_CARB = MacroSplit(0.35, 0.20, 0.45)
        val KETO = MacroSplit(0.25, 0.05, 0.70)
        val ENDURANCE = MacroSplit(0.25, 0.55, 0.20)
    }
}

/** Common reference intakes per day (IOM / DRI adult values). */
data class NutrientReference(
    val fiberG: Double = 28.0,
    val sodiumMg: Double = 2300.0,
    val potassiumMg: Double = 3500.0,
    val calciumMg: Double = 1000.0,
    val ironMg: Double = 18.0,
    val vitaminCMg: Double = 90.0,
    val vitaminDMcg: Double = 20.0,
    val vitaminAMcg: Double = 900.0,
    val vitaminB12Mcg: Double = 2.4,
    val magnesiumMg: Double = 420.0,
    val zincMg: Double = 11.0,
    val saturatedFatLimitG: Double = 20.0,
    val addedSugarLimitG: Double = 50.0,
    val cholesterolLimitMg: Double = 300.0,
    val caffeineLimitMg: Double = 400.0,
)

object MacroCalculator {

    /**
     * Build macro targets from a calorie budget and a percentage split.
     * Uses 4/4/9 kcal per gram.
     */
    fun fromPercentages(caloriesKcal: Double, split: MacroSplit): MacroTargets {
        require(caloriesKcal > 0) { "caloriesKcal must be positive" }
        val n = split.normalized()
        val pG = caloriesKcal * n.protein / Nutrients.KCAL_PER_G_PROTEIN
        val cG = caloriesKcal * n.carbs / Nutrients.KCAL_PER_G_CARB
        val fG = caloriesKcal * n.fat / Nutrients.KCAL_PER_G_FAT
        return MacroTargets(
            proteinG = pG,
            carbsG = cG,
            fatG = fG,
            caloriesKcal = caloriesKcal,
            proteinPct = n.protein * 100.0,
            carbsPct = n.carbs * 100.0,
            fatPct = n.fat * 100.0,
        )
    }

    /**
     * Build macro targets from explicit grams. Calories are the macro-derived
     * total; percentages follow from it.
     */
    fun fromGrams(proteinG: Double, carbsG: Double, fatG: Double): MacroTargets {
        require(proteinG >= 0 && carbsG >= 0 && fatG >= 0) { "Grams must be non-negative" }
        val kcal = proteinG * Nutrients.KCAL_PER_G_PROTEIN +
            carbsG * Nutrients.KCAL_PER_G_CARB +
            fatG * Nutrients.KCAL_PER_G_FAT
        require(kcal > 0) { "Macro grams must yield positive energy" }
        return MacroTargets(
            proteinG = proteinG,
            carbsG = carbsG,
            fatG = fatG,
            caloriesKcal = kcal,
            proteinPct = proteinG * Nutrients.KCAL_PER_G_PROTEIN / kcal * 100.0,
            carbsPct = carbsG * Nutrients.KCAL_PER_G_CARB / kcal * 100.0,
            fatPct = fatG * Nutrients.KCAL_PER_G_FAT / kcal * 100.0,
        )
    }

    /**
     * Rebalance grams so they hit [caloriesKcal] exactly while keeping the
     * original percentage split. Used when a calorie target changes.
     */
    fun rescaleToCalories(targets: MacroTargets, caloriesKcal: Double): MacroTargets =
        fromPercentages(
            caloriesKcal,
            MacroSplit(targets.proteinPct, targets.carbsPct, targets.fatPct),
        )

    /**
     * Protein-first split: honours an absolute protein floor (g/kg bodyweight),
     * then splits remaining calories between carbs and fat.
     */
    fun proteinFirst(
        caloriesKcal: Double,
        weightKg: Double,
        proteinPerKg: Double = 1.8,
        carbShareOfRemainder: Double = 0.55,
    ): MacroTargets {
        require(caloriesKcal > 0) { "caloriesKcal must be positive" }
        val proteinG = (proteinPerKg * weightKg).coerceAtMost(
            caloriesKcal * 0.45 / Nutrients.KCAL_PER_G_PROTEIN,
        )
        val proteinKcal = proteinG * Nutrients.KCAL_PER_G_PROTEIN
        val remainder = (caloriesKcal - proteinKcal).coerceAtLeast(0.0)
        val carbKcal = remainder * carbShareOfRemainder
        val fatKcal = remainder - carbKcal
        return fromGrams(
            proteinG = proteinG,
            carbsG = carbKcal / Nutrients.KCAL_PER_G_CARB,
            fatG = fatKcal / Nutrients.KCAL_PER_G_FAT,
        )
    }

    /** Per-macro progress toward a target, clamped at 0..2 for display. */
    fun progress(consumed: Double, target: Double): Double =
        if (target <= 0.0) 0.0 else (consumed / target).coerceIn(0.0, 2.0)

    /** Remaining grams, floored at zero unless over-target is meaningful. */
    fun remaining(consumed: Double, target: Double): Double = target - consumed

    /**
     * Calorie cycling: apply a per-day multiplier to a base calorie target.
     * The multipliers are normalised across the week so the weekly total is
     * preserved exactly — this is what makes cycling safe rather than a cheat.
     */
    fun cycleDayTargets(
        baseDailyKcal: Double,
        dayMultipliers: List<Double>,
    ): List<Double> {
        require(dayMultipliers.size == 7) { "Exactly 7 day multipliers required" }
        require(dayMultipliers.all { it > 0 }) { "Multipliers must be positive" }
        val avg = dayMultipliers.average()
        return dayMultipliers.map { baseDailyKcal * (it / avg) }
    }

    /**
     * Split a daily calorie budget across meal slots by weight.
     * Weights are normalised, so any positive set works.
     */
    fun mealCalorieSplit(
        dailyKcal: Double,
        mealWeights: Map<String, Double>,
    ): Map<String, Double> {
        require(mealWeights.isNotEmpty()) { "At least one meal slot required" }
        val total = mealWeights.values.sum()
        require(total > 0) { "Meal weights must sum to a positive value" }
        return mealWeights.mapValues { (_, w) -> dailyKcal * w / total }
    }

    /** Macro targets per meal, derived from that meal's calorie slice. */
    fun mealMacroTargets(
        dailyTargets: MacroTargets,
        mealCalorieShares: Map<String, Double>,
    ): Map<String, MacroTargets> {
        val totalKcal = mealCalorieShares.values.sum()
        require(totalKcal > 0) { "Meal calorie shares must sum to a positive value" }
        return mealCalorieShares.mapValues { (_, kcal) ->
            rescaleToCalories(dailyTargets, kcal)
        }
    }

    /** Grams of a nutrient that a calorie budget allows at a given macro percent. */
    fun gramsForPercent(caloriesKcal: Double, percent: Double, kcalPerGram: Double): Double =
        caloriesKcal * (percent / 100.0) / kcalPerGram

    /** Default split for a goal type. */
    fun defaultSplitFor(goalType: String): MacroSplit = when (goalType.uppercase()) {
        "LOSE" -> MacroSplit.HIGH_PROTEIN
        "GAIN" -> MacroSplit(0.30, 0.45, 0.25)
        else -> MacroSplit.BALANCED
    }

    /** Rounded display helper. */
    fun roundedGrams(value: Double): Int = value.roundToInt()

    /**
     * Validates a percentage split for the UI: must sum to 100 ± 0.5.
     * Returns the residual so a slider can show "3% unallocated".
     */
    fun percentResidual(protein: Double, carbs: Double, fat: Double): Double =
        100.0 - (protein + carbs + fat)
}
