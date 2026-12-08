package com.voidstack.fitness.domain.calc

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.domain.model.Nutrients
import kotlinx.datetime.DayOfWeek
import org.junit.Test
import kotlin.math.abs

class DiaryCalculatorTest {

    private fun assertClose(a: Double, b: Double, t: Double = 0.01) =
        assertThat(abs(a - b)).isLessThan(t)

    private fun targets(
        kcal: Double = 2000.0,
        credit: ExerciseCreditMode = ExerciseCreditMode.HALF,
        netCarbs: Boolean = false,
    ): DayTargets {
        val macro = MacroCalculator.fromPercentages(kcal, MacroSplit(0.30, 0.40, 0.30))
        return DayTargets(
            caloriesKcal = kcal,
            macroTargets = macro,
            netCarbsMode = netCarbs,
            exerciseCreditMode = credit,
        )
    }

    @Test
    fun `remaining subtracts food and adds credited exercise`() {
        val summary = DiaryCalculator.summarize(
            targets = targets(2000.0, ExerciseCreditMode.HALF),
            entries = listOf(Nutrients(caloriesKcal = 1500.0)),
            exerciseBurnedKcal = 400.0,
            waterMl = 500,
        )
        // 2000 - 1500 + 200 = 700
        assertClose(summary.remainingKcal, 700.0)
    }

    @Test
    fun `ignore mode does not credit exercise`() {
        val summary = DiaryCalculator.summarize(
            targets = targets(2000.0, ExerciseCreditMode.IGNORE),
            entries = listOf(Nutrients(caloriesKcal = 1500.0)),
            exerciseBurnedKcal = 400.0,
            waterMl = 0,
        )
        assertClose(summary.remainingKcal, 500.0)
        assertClose(summary.exerciseCreditKcal, 0.0)
    }

    @Test
    fun `full mode credits all exercise`() {
        val summary = DiaryCalculator.summarize(
            targets = targets(2000.0, ExerciseCreditMode.FULL),
            entries = listOf(Nutrients(caloriesKcal = 1500.0)),
            exerciseBurnedKcal = 400.0,
            waterMl = 0,
        )
        assertClose(summary.remainingKcal, 900.0)
    }

    @Test
    fun `overshoot reports over budget`() {
        val summary = DiaryCalculator.summarize(
            targets = targets(2000.0, ExerciseCreditMode.IGNORE),
            entries = listOf(Nutrients(caloriesKcal = 2400.0)),
            exerciseBurnedKcal = 0.0,
            waterMl = 0,
        )
        assertClose(summary.remainingKcal, -400.0)
        assertClose(summary.overBudgetKcal, 400.0)
    }

    @Test
    fun `no overshoot when under budget`() {
        val summary = DiaryCalculator.summarize(
            targets = targets(),
            entries = listOf(Nutrients(caloriesKcal = 1000.0)),
            exerciseBurnedKcal = 0.0, waterMl = 0,
        )
        assertClose(summary.overBudgetKcal, 0.0)
    }

    @Test
    fun `ring progress clamps to one`() {
        val summary = DiaryCalculator.summarize(
            targets = targets(1000.0),
            entries = listOf(Nutrients(caloriesKcal = 3000.0)),
            exerciseBurnedKcal = 0.0, waterMl = 0,
        )
        assertClose(summary.ringProgress, 1.0)
    }

    @Test
    fun `net calories subtracts exercise`() {
        val summary = DiaryCalculator.summarize(
            targets = targets(),
            entries = listOf(Nutrients(caloriesKcal = 1800.0)),
            exerciseBurnedKcal = 300.0, waterMl = 0,
        )
        assertClose(summary.netCaloriesKcal, 1500.0)
    }

    @Test
    fun `net carbs mode uses net carbs in carb progress`() {
        val food = Nutrients(
            caloriesKcal = 500.0, proteinG = 20.0, carbsG = 60.0,
            fatG = 10.0, fiberG = 15.0, sugarAlcoholG = 5.0,
        )
        val summary = DiaryCalculator.summarize(
            targets = targets(2000.0, netCarbs = true),
            entries = listOf(food), exerciseBurnedKcal = 0.0, waterMl = 0,
        )
        // net carbs = 60 - 15 - 5 = 40
        assertClose(summary.carbValue, 40.0)
    }

    @Test
    fun `total carbs mode ignores fiber`() {
        val food = Nutrients(carbsG = 60.0, fiberG = 15.0)
        val summary = DiaryCalculator.summarize(
            targets = targets(2000.0, netCarbs = false),
            entries = listOf(food), exerciseBurnedKcal = 0.0, waterMl = 0,
        )
        assertClose(summary.carbValue, 60.0)
    }

    @Test
    fun `sum folds many entries`() {
        val total = DiaryCalculator.sum(
            listOf(
                Nutrients(caloriesKcal = 100.0, proteinG = 10.0),
                Nutrients(caloriesKcal = 250.0, proteinG = 20.0),
                Nutrients(caloriesKcal = 50.0, proteinG = 5.0),
            ),
        )
        assertClose(total.caloriesKcal, 400.0)
        assertClose(total.proteinG, 35.0)
    }

    @Test
    fun `water progress clamped`() {
        val summary = DiaryCalculator.summarize(
            targets = targets().copy(waterGoalMl = 2000),
            entries = emptyList(), exerciseBurnedKcal = 0.0, waterMl = 3000,
        )
        assertClose(summary.waterProgress, 1.0)
    }

    @Test
    fun `water progress zero when no goal`() {
        val summary = DiaryCalculator.summarize(
            targets = targets().copy(waterGoalMl = 0),
            entries = emptyList(), exerciseBurnedKcal = 0.0, waterMl = 500,
        )
        assertClose(summary.waterProgress, 0.0)
    }

    @Test
    fun `per day cycling normalises weekly average`() {
        val multipliers = mapOf(
            DayOfWeek.MONDAY to 1.1,
            DayOfWeek.TUESDAY to 1.0,
            DayOfWeek.WEDNESDAY to 1.0,
            DayOfWeek.THURSDAY to 1.1,
            DayOfWeek.FRIDAY to 1.0,
            DayOfWeek.SATURDAY to 0.9,
            DayOfWeek.SUNDAY to 0.9,
        )
        val monday = DiaryCalculator.targetForDay(2000.0, DayOfWeek.MONDAY, multipliers)
        val saturday = DiaryCalculator.targetForDay(2000.0, DayOfWeek.SATURDAY, multipliers)
        assertThat(monday).isGreaterThan(saturday)
    }

    @Test
    fun `per day cycling no multipliers returns base`() {
        assertClose(
            DiaryCalculator.targetForDay(2000.0, DayOfWeek.MONDAY, emptyMap()),
            2000.0,
        )
    }

    @Test
    fun `rescale entry by grams`() {
        val n = Nutrients(caloriesKcal = 200.0, proteinG = 10.0)
        val scaled = DiaryCalculator.rescaleEntry(n, 100.0, 250.0)
        assertClose(scaled.caloriesKcal, 500.0)
        assertClose(scaled.proteinG, 25.0)
    }

    @Test
    fun `rescale entry with zero old grams yields empty`() {
        val scaled = DiaryCalculator.rescaleEntry(Nutrients(caloriesKcal = 200.0), 0.0, 100.0)
        assertThat(scaled).isEqualTo(Nutrients.EMPTY)
    }

    @Test
    fun `meal summaries preserve order and counts`() {
        val summaries = DiaryCalculator.mealSummaries(
            mealOrder = listOf("Breakfast", "Lunch", "Dinner"),
            entriesByMeal = mapOf(
                "Breakfast" to listOf(Nutrients(caloriesKcal = 300.0)),
                "Dinner" to listOf(Nutrients(caloriesKcal = 600.0), Nutrients(caloriesKcal = 100.0)),
            ),
            mealTargets = mapOf(
                "Breakfast" to MealTarget("Breakfast", 500.0, 40.0, 50.0, 20.0),
            ),
        )
        assertThat(summaries.map { it.mealName }).containsExactly("Breakfast", "Lunch", "Dinner").inOrder()
        assertThat(summaries[1].entryCount).isEqualTo(0)
        assertThat(summaries[2].entryCount).isEqualTo(2)
        assertClose(summaries[0].caloriesRemaining, 200.0)
    }

    @Test
    fun `adherence rate counts days within tolerance`() {
        val rate = DiaryCalculator.adherenceRate(
            dailyCalories = listOf(2000.0, 2100.0, 2600.0, 1900.0),
            targets = listOf(2000.0, 2000.0, 2000.0, 2000.0),
            tolerancePercent = 10.0,
        )
        // 2000 exact, 2100 within 5%, 2600 is 30% off, 1900 within 5%
        assertClose(rate, 0.75)
    }

    @Test
    fun `adherence rate empty is zero`() {
        assertClose(DiaryCalculator.adherenceRate(emptyList(), emptyList()), 0.0)
    }

    @Test
    fun `streak counts consecutive days`() {
        val streak = DiaryCalculator.streakDays(
            mapOf(100L to true, 99L to true, 98L to true, 96L to true),
        )
        assertThat(streak).isEqualTo(3)
    }

    @Test
    fun `streak zero for empty map`() {
        assertThat(DiaryCalculator.streakDays(emptyMap())).isEqualTo(0)
    }

    @Test
    fun `streak breaks on gap`() {
        val streak = DiaryCalculator.streakDays(mapOf(100L to true, 98L to true))
        assertThat(streak).isEqualTo(1)
    }
}
