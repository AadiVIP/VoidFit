package com.voidstack.fitness.domain.calc

import com.voidstack.fitness.domain.model.Nutrients
import kotlinx.datetime.DayOfWeek
import kotlin.math.max

/** How exercise calories feed back into the daily remaining budget. */
enum class ExerciseCreditMode(val factor: Double, val label: String) {
    IGNORE(0.0, "Do not eat back exercise calories"),
    HALF(0.5, "Eat back half of exercise calories"),
    FULL(1.0, "Eat back all exercise calories"),
}

/**
 * Effective targets for one specific calendar day, after per-day-of-week cycling
 * and any day-specific override.
 */
data class DayTargets(
    val caloriesKcal: Double,
    val macroTargets: MacroTargets,
    val mealTargets: Map<String, MealTarget> = emptyMap(),
    val waterGoalMl: Int = 2000,
    val netCarbsMode: Boolean = false,
    val exerciseCreditMode: ExerciseCreditMode = ExerciseCreditMode.HALF,
) {
    val proteinG: Double get() = macroTargets.proteinG
    val carbsG: Double get() = macroTargets.carbsG
    val fatG: Double get() = macroTargets.fatG
}

data class MealTarget(
    val mealName: String,
    val caloriesKcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
)

/** Everything the dashboard needs to render its ring and bars. */
data class DiaryDaySummary(
    val targets: DayTargets,
    val food: Nutrients,
    val exerciseBurnedKcal: Double,
    val exerciseCreditFactor: Double,
    val waterMl: Int,
) {
    val baseGoalKcal: Double get() = targets.caloriesKcal

    val exerciseCreditKcal: Double
        get() = exerciseBurnedKcal * exerciseCreditFactor

    val remainingKcal: Double
        get() = baseGoalKcal - food.caloriesKcal + exerciseCreditKcal

    val netCaloriesKcal: Double
        get() = food.caloriesKcal - exerciseBurnedKcal

    /** Ring fill 0..1 for the calorie ring. */
    val ringProgress: Double
        get() = if (baseGoalKcal <= 0) 0.0 else (food.caloriesKcal / baseGoalKcal).coerceIn(0.0, 1.0)

    val overBudgetKcal: Double get() = max(0.0, -remainingKcal)

    val proteinRemainingG: Double get() = targets.proteinG - food.proteinG
    val carbsRemainingG: Double get() = targets.carbsG - carbValue
    val fatRemainingG: Double get() = targets.fatG - food.fatG

    /** Net carbs when net-carb mode is on, otherwise total carbs. */
    val carbValue: Double
        get() = if (targets.netCarbsMode) food.netCarbsG else food.carbsG

    val carbTarget: Double
        get() = if (targets.netCarbsMode) {
            max(0.0, targets.carbsG - (food.fiberG + food.sugarAlcoholG) * 0.0)
        } else targets.carbsG

    val proteinProgress: Double get() = MacroCalculator.progress(food.proteinG, targets.proteinG)
    val carbsProgress: Double get() = MacroCalculator.progress(carbValue, targets.carbsG)
    val fatProgress: Double get() = MacroCalculator.progress(food.fatG, targets.fatG)

    val waterProgress: Double
        get() = if (targets.waterGoalMl <= 0) 0.0
        else (waterMl.toDouble() / targets.waterGoalMl).coerceIn(0.0, 1.0)

    /** Percentage of the calorie goal consumed. */
    val caloriePercent: Int
        get() = if (baseGoalKcal <= 0) 0 else ((food.caloriesKcal / baseGoalKcal) * 100).toInt()
}

/** Per-meal rollup for the diary's collapsible sections. */
data class MealSummary(
    val mealName: String,
    val nutrients: Nutrients,
    val target: MealTarget?,
    val entryCount: Int,
) {
    val calorieProgress: Double
        get() = target?.let { MacroCalculator.progress(nutrients.caloriesKcal, it.caloriesKcal) } ?: 0.0
    val caloriesRemaining: Double
        get() = (target?.caloriesKcal ?: 0.0) - nutrients.caloriesKcal
}

object DiaryCalculator {

    /** Sum any number of nutrient payloads. */
    fun sum(entries: Iterable<Nutrients>): Nutrients = entries.fold(Nutrients.EMPTY) { a, b -> a + b }

    fun summarize(
        targets: DayTargets,
        entries: Iterable<Nutrients>,
        exerciseBurnedKcal: Double,
        waterMl: Int,
    ): DiaryDaySummary = DiaryDaySummary(
        targets = targets,
        food = sum(entries),
        exerciseBurnedKcal = exerciseBurnedKcal,
        exerciseCreditFactor = targets.exerciseCreditMode.factor,
        waterMl = waterMl,
    )

    /**
     * Calorie target for a given weekday after cycling multipliers.
     * Falls back to the base target when no multiplier is configured.
     */
    fun targetForDay(
        baseDailyKcal: Double,
        day: DayOfWeek,
        multipliers: Map<DayOfWeek, Double>,
    ): Double {
        if (multipliers.isEmpty()) return baseDailyKcal
        val ordered = DayOfWeek.entries.map { multipliers[it] ?: 1.0 }
        val avg = ordered.average()
        if (avg <= 0.0) return baseDailyKcal
        val m = multipliers[day] ?: 1.0
        return baseDailyKcal * (m / avg)
    }

    /** Scales a macro target set for a cycled day. */
    fun macrosForDay(dayTargets: MacroTargets, dayKcal: Double): MacroTargets =
        MacroCalculator.rescaleToCalories(dayTargets, dayKcal)

    /** Copy a whole day's nutrient payload scaled to a new portion size. */
    fun rescaleEntry(nutrients: Nutrients, oldGrams: Double, newGrams: Double): Nutrients =
        if (oldGrams <= 0.0) Nutrients.EMPTY else nutrients * (newGrams / oldGrams)

    /** Per-meal grouping helper preserving meal order. */
    fun mealSummaries(
        mealOrder: List<String>,
        entriesByMeal: Map<String, List<Nutrients>>,
        mealTargets: Map<String, MealTarget>,
    ): List<MealSummary> = mealOrder.map { meal ->
        val list = entriesByMeal[meal].orEmpty()
        MealSummary(
            mealName = meal,
            nutrients = sum(list),
            target = mealTargets[meal],
            entryCount = list.size,
        )
    }

    /**
     * Weekly adherence: share of days whose calories landed within tolerance of
     * target. Used for streaks and the weekly digest.
     */
    fun adherenceRate(
        dailyCalories: List<Double>,
        targets: List<Double>,
        tolerancePercent: Double = 10.0,
    ): Double {
        if (dailyCalories.isEmpty()) return 0.0
        var hits = 0
        dailyCalories.forEachIndexed { i, kcal ->
            val t = targets.getOrNull(i) ?: return@forEachIndexed
            if (t <= 0) return@forEachIndexed
            if (kotlin.math.abs(kcal - t) / t * 100.0 <= tolerancePercent) hits++
        }
        return hits.toDouble() / dailyCalories.size
    }

    /**
     * Current logging streak in days, counting backwards from the most recent
     * day that has at least one entry.
     */
    fun streakDays(hasEntryByDate: Map<Long, Boolean>): Int {
        if (hasEntryByDate.isEmpty()) return 0
        val sorted = hasEntryByDate.keys.sortedDescending()
        var streak = 0
        var expected = sorted.first()
        for (day in sorted) {
            if (day != expected) break
            if (hasEntryByDate[day] == true) {
                streak++
                expected -= 1
            } else break
        }
        return streak
    }
}
