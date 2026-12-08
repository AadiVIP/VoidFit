package com.voidstack.fitness.domain.calc

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.abs

class MacroCalculatorTest {

    private fun assertClose(a: Double, b: Double, t: Double = 0.01) =
        assertThat(abs(a - b)).isLessThan(t)

    @Test
    fun `percent split converts to grams using 4 4 9`() {
        val t = MacroCalculator.fromPercentages(2000.0, MacroSplit(0.30, 0.40, 0.30))
        // protein 600 kcal / 4 = 150g; carbs 800/4 = 200g; fat 600/9 = 66.67g
        assertClose(t.proteinG, 150.0)
        assertClose(t.carbsG, 200.0)
        assertClose(t.fatG, 66.6667)
        assertClose(t.caloriesKcal, 2000.0)
    }

    @Test
    fun `percent split reports correct percentages`() {
        val t = MacroCalculator.fromPercentages(2400.0, MacroSplit(0.25, 0.50, 0.25))
        assertClose(t.proteinPct, 25.0)
        assertClose(t.carbsPct, 50.0)
        assertClose(t.fatPct, 25.0)
    }

    @Test
    fun `split normalises when ratios do not sum to one`() {
        val t = MacroCalculator.fromPercentages(2000.0, MacroSplit(3.0, 4.0, 3.0))
        assertClose(t.proteinPct, 30.0)
        assertClose(t.totalPct, 100.0)
    }

    @Test
    fun `grams mode computes energy from macro factors`() {
        val t = MacroCalculator.fromGrams(150.0, 200.0, 70.0)
        // 600 + 800 + 630 = 2030
        assertClose(t.caloriesKcal, 2030.0)
    }

    @Test
    fun `grams mode percentages sum to 100`() {
        val t = MacroCalculator.fromGrams(120.0, 250.0, 60.0)
        assertClose(t.totalPct, 100.0, 0.001)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `zero calories rejected`() {
        MacroCalculator.fromPercentages(0.0, MacroSplit.BALANCED)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `zero grams rejected`() {
        MacroCalculator.fromGrams(0.0, 0.0, 0.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `negative grams rejected`() {
        MacroCalculator.fromGrams(-10.0, 100.0, 50.0)
    }

    @Test
    fun `rescale keeps percentages and hits new calories`() {
        val base = MacroCalculator.fromPercentages(2000.0, MacroSplit(0.30, 0.40, 0.30))
        val scaled = MacroCalculator.rescaleToCalories(base, 2500.0)
        assertClose(scaled.caloriesKcal, 2500.0)
        assertClose(scaled.proteinG, 187.5)
        assertClose(scaled.proteinPct, 30.0)
    }

    @Test
    fun `protein first honours grams per kg`() {
        val t = MacroCalculator.proteinFirst(2000.0, 80.0, proteinPerKg = 2.0)
        assertClose(t.proteinG, 160.0)
    }

    @Test
    fun `protein first caps protein at 45 percent of calories`() {
        val t = MacroCalculator.proteinFirst(1200.0, 120.0, proteinPerKg = 3.0)
        // cap = 1200*0.45/4 = 135g
        assertClose(t.proteinG, 135.0)
    }

    @Test
    fun `protein first distributes remainder to carbs and fat`() {
        val t = MacroCalculator.proteinFirst(2000.0, 80.0, 2.0, 0.55)
        val remainder = 2000.0 - 160.0 * 4.0 // 1360
        assertClose(t.carbsG, remainder * 0.55 / 4.0)
        assertClose(t.fatG, remainder * 0.45 / 9.0)
    }

    @Test
    fun `progress clamps at two`() {
        assertThat(MacroCalculator.progress(400.0, 100.0)).isWithin(0.001).of(2.0)
        assertThat(MacroCalculator.progress(50.0, 100.0)).isWithin(0.001).of(0.5)
    }

    @Test
    fun `progress is zero for zero target`() {
        assertThat(MacroCalculator.progress(50.0, 0.0)).isWithin(0.001).of(0.0)
    }

    @Test
    fun `remaining can go negative when over target`() {
        assertThat(MacroCalculator.remaining(120.0, 100.0)).isWithin(0.001).of(-20.0)
    }

    @Test
    fun `cycling preserves weekly total`() {
        val multipliers = listOf(1.1, 1.0, 0.9, 1.1, 1.0, 0.9, 1.0)
        val targets = MacroCalculator.cycleDayTargets(2000.0, multipliers)
        assertThat(targets.size).isEqualTo(7)
        // Weekly totals must match 7 x base.
        assertClose(targets.sum(), 14000.0, 0.01)
    }

    @Test
    fun `cycling makes high days higher than low days`() {
        val targets = MacroCalculator.cycleDayTargets(
            2000.0,
            listOf(1.2, 1.0, 1.0, 1.2, 1.0, 0.8, 0.8),
        )
        assertThat(targets[0]).isGreaterThan(targets[5])
    }

    @Test(expected = IllegalArgumentException::class)
    fun `cycling requires exactly seven days`() {
        MacroCalculator.cycleDayTargets(2000.0, listOf(1.0, 1.0))
    }

    @Test
    fun `meal split normalises weights`() {
        val split = MacroCalculator.mealCalorieSplit(
            2000.0,
            mapOf("Breakfast" to 25.0, "Lunch" to 35.0, "Dinner" to 30.0, "Snacks" to 10.0),
        )
        assertClose(split["Breakfast"]!!, 500.0)
        assertClose(split["Lunch"]!!, 700.0)
        assertClose(split.values.sum(), 2000.0)
    }

    @Test
    fun `meal split works with unnormalised weights`() {
        val split = MacroCalculator.mealCalorieSplit(
            1000.0,
            mapOf("A" to 1.0, "B" to 1.0),
        )
        assertClose(split["A"]!!, 500.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `meal split rejects zero weights`() {
        MacroCalculator.mealCalorieSplit(2000.0, mapOf("A" to 0.0))
    }

    @Test
    fun `meal macro targets scale with each meal calorie share`() {
        val daily = MacroCalculator.fromPercentages(2000.0, MacroSplit(0.30, 0.40, 0.30))
        val meals = MacroCalculator.mealMacroTargets(daily, mapOf("Lunch" to 800.0, "Dinner" to 1200.0))
        assertClose(meals["Lunch"]!!.caloriesKcal, 800.0)
        assertClose(meals["Lunch"]!!.proteinG, 60.0)
    }

    @Test
    fun `grams for percent uses correct energy factor`() {
        assertThat(MacroCalculator.gramsForPercent(1800.0, 30.0, 4.0)).isWithin(0.01).of(135.0)
        assertThat(MacroCalculator.gramsForPercent(1800.0, 30.0, 9.0)).isWithin(0.01).of(60.0)
    }

    @Test
    fun `default split differs by goal`() {
        assertThat(MacroCalculator.defaultSplitFor("LOSE").protein)
            .isGreaterThan(MacroCalculator.defaultSplitFor("MAINTAIN").protein)
        assertThat(MacroCalculator.defaultSplitFor("maintain"))
            .isEqualTo(MacroSplit.BALANCED)
    }

    @Test
    fun `percent residual reports unallocated share`() {
        assertThat(MacroCalculator.percentResidual(30.0, 40.0, 25.0)).isWithin(0.01).of(5.0)
    }

    @Test
    fun `keto split is high fat low carb`() {
        val t = MacroCalculator.fromPercentages(1800.0, MacroSplit.KETO)
        assertThat(t.fatPct).isGreaterThan(60.0)
        assertThat(t.carbsPct).isLessThan(10.0)
    }

    @Test
    fun `macro targets validity check`() {
        val valid = MacroCalculator.fromPercentages(2000.0, MacroSplit.BALANCED)
        assertThat(valid.isValid).isTrue()
    }
}
