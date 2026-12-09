package com.voidstack.fitness.diary.model

import com.voidstack.fitness.domain.calc.DayTargets
import com.voidstack.fitness.domain.calc.DiaryDaySummary
import com.voidstack.fitness.domain.calc.FoodUnit
import com.voidstack.fitness.domain.calc.MealSummary
import com.voidstack.fitness.database.mapper.DiaryEntryModel
import com.voidstack.fitness.domain.model.Nutrients
import kotlinx.datetime.LocalDate

/**
 * A resolved portion: what the user asked for, and what it weighs.
 *
 * [quantity] + [unit] is what the UI shows back ("1.5 cups"); [grams] is what the
 * per-100g maths actually consumes. Keeping both means an edit can round-trip
 * through the user's own unit instead of silently converting it to grams.
 */
data class Portion(
    val quantity: Double,
    val unit: FoodUnit,
    val grams: Double,
    val servings: Double,
    val unitLabel: String,
) {
    val displayLabel: String
        get() {
            val q = if (quantity == quantity.toInt().toDouble()) {
                quantity.toInt().toString()
            } else {
                "%.2f".format(quantity)
            }
            return "$q $unitLabel"
        }

    companion object {
        /** The natural default: one declared serving. */
        fun oneServing(servingGrams: Double): Portion = Portion(
            quantity = 1.0,
            unit = FoodUnit.SERVING,
            grams = servingGrams,
            servings = 1.0,
            unitLabel = "serving",
        )

        fun grams(grams: Double, servingGrams: Double): Portion = Portion(
            quantity = grams,
            unit = FoodUnit.GRAM,
            grams = grams,
            servings = if (servingGrams > 0.0) grams / servingGrams else 1.0,
            unitLabel = "g",
        )
    }
}

/** One collapsible meal section in the diary. */
data class DiaryMealSection(
    val name: String,
    val entries: List<DiaryEntryModel>,
    val summary: MealSummary,
    val caloriesTarget: Double,
) {
    val isEmpty: Boolean get() = entries.isEmpty()

    /** Progress toward this meal's calorie target, clamped for the bar. */
    val progress: Double
        get() = if (caloriesTarget <= 0.0) 0.0
        else (summary.nutrients.caloriesKcal / caloriesTarget).coerceIn(0.0, 1.0)

    val overTarget: Boolean
        get() = caloriesTarget > 0.0 && summary.nutrients.caloriesKcal > caloriesTarget
}

/** Everything one diary date shows. */
data class DiaryDay(
    val date: LocalDate,
    val targets: DayTargets,
    val summary: DiaryDaySummary,
    val entries: List<DiaryEntryModel>,
    val meals: List<DiaryMealSection>,
    val waterMl: Int,
    val exerciseKcal: Double,
) {
    val isEmpty: Boolean get() = entries.isEmpty()

    val totalEntries: Int get() = entries.size

    /** Calories consumed, rounded for display. */
    val consumedKcal: Int get() = summary.food.caloriesKcal.toInt()

    /** Remaining calories, which may legitimately go negative when over budget. */
    val remainingKcal: Int get() = summary.remainingKcal.toInt()

    val proteinG: Double get() = summary.food.proteinG
    val carbsG: Double get() = summary.carbValue
    val fatG: Double get() = summary.food.fatG

    val totalCarbsG: Double get() = summary.food.carbsG
    val fiberG: Double get() = summary.food.fiberG
    val sugarG: Double get() = summary.food.sugarG
    val sodiumMg: Double get() = summary.food.sodiumMg
    val saturatedFatG: Double get() = summary.food.saturatedFatG
    val cholesterolMg: Double get() = summary.food.cholesterolMg

    fun meal(name: String): DiaryMealSection? = meals.firstOrNull { it.name == name }

    /** Sum of one nutrient across the whole day. */
    val nutrients: Nutrients get() = summary.food
}
