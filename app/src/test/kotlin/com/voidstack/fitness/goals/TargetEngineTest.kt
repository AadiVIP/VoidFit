package com.voidstack.fitness.goals

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.mapper.DayGoalOverride
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.domain.calc.GoalCalculator
import com.voidstack.fitness.domain.calc.MacroMode
import com.voidstack.fitness.domain.calc.MacroSplit
import com.voidstack.fitness.domain.calc.MealTarget
import com.voidstack.fitness.domain.calc.SafetyWarning
import com.voidstack.fitness.domain.model.ActivityLevel
import com.voidstack.fitness.domain.model.GoalType
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.domain.model.Sex
import com.voidstack.fitness.domain.model.UserProfile
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import org.junit.Test
import kotlin.math.abs

/**
 * Contract tests for "what is my goal today".
 *
 * Everything the dashboard and diary render flows through [TargetEngine], so these
 * assert the invariants the UI depends on rather than implementation details:
 * meals always sum to the day, cycling never changes the weekly total, and an
 * explicit user override always wins.
 */
class TargetEngineTest {

    private val today = LocalDate(2024, 12, 4) // Wednesday

    private fun settings(
        macroMode: MacroMode = MacroMode.PERCENTAGE,
    ): UserSettings = UserSettings.defaults().copy(
        profile = UserProfile(
            sex = Sex.MALE,
            ageYears = 30,
            heightCm = 178.0,
            weightKg = 80.0,
            activityLevel = ActivityLevel.MODERATELY_ACTIVE,
        ),
        goalType = GoalType.MAINTAIN,
        weeklyRateKg = 0.0,
        macroMode = macroMode,
        macroSplit = MacroSplit.BALANCED,
        waterGoalMl = 2500,
    )

    @Test
    fun `targets follow the plan budget and meal shares sum to the day`() {
        val s = settings()
        val plan = TargetEngine.goalPlan(s, today)
        val targets = TargetEngine.targetsFor(s, plan, today)

        assertThat(targets.caloriesKcal).isWithin(0.001).of(plan.targetKcal)
        assertThat(targets.waterGoalMl).isEqualTo(2500)
        assertThat(targets.mealTargets.keys).containsAtLeast(
            "Breakfast", "Lunch", "Dinner", "Snacks",
        )
        val mealSum = targets.mealTargets.values.sumOf { it.caloriesKcal }
        assertThat(mealSum).isWithin(0.01).of(targets.caloriesKcal)
    }

    @Test
    fun `percentage macros reconstruct the calorie budget`() {
        val s = settings()
        val targets = TargetEngine.targetsFor(s, today)

        val fromMacros = targets.proteinG * Nutrients.KCAL_PER_G_PROTEIN +
            targets.carbsG * Nutrients.KCAL_PER_G_CARB +
            targets.fatG * Nutrients.KCAL_PER_G_FAT
        assertThat(fromMacros).isWithin(0.5).of(targets.caloriesKcal)
    }

    @Test
    fun `grams mode ignores the split and uses the entered grams`() {
        val s = settings(MacroMode.GRAMS).copy(
            proteinGrams = 150.0,
            carbsGrams = 200.0,
            fatGrams = 60.0,
        )
        val macros = TargetEngine.macroTargets(s, caloriesKcal = 2000.0)

        assertThat(macros.proteinG).isEqualTo(150.0)
        assertThat(macros.carbsG).isEqualTo(200.0)
        assertThat(macros.fatG).isEqualTo(60.0)
    }

    @Test
    fun `partial grams fall back to the percentage split`() {
        val s = settings(MacroMode.GRAMS).copy(
            proteinGrams = 150.0,
            carbsGrams = null,
            fatGrams = 60.0,
        )
        val macros = TargetEngine.macroTargets(s, caloriesKcal = 2000.0)

        assertThat(macros.proteinG).isWithin(0.1).of(2000.0 * 0.30 / 4.0)
    }

    @Test
    fun `weekday cycling shifts a day but preserves the weekly average`() {
        val s = settings()
        val base = TargetEngine.goalPlan(s, today).targetKcal
        val multipliers = mapOf(DayOfWeek.WEDNESDAY to 0.8)

        val wednesday = TargetEngine.targetsFor(s, today, multipliers)
        val monday = TargetEngine.targetsFor(
            s,
            LocalDate(2024, 12, 2),
            multipliers,
        )

        // The engine normalises by the week's average multiplier (0.9714), so a
        // rest day lifts every other day slightly rather than losing calories.
        assertThat(wednesday.caloriesKcal).isLessThan(base)
        assertThat(monday.caloriesKcal).isGreaterThan(base)
        assertThat(TargetEngine.weeklyKcalAverage(base, multipliers))
            .isWithin(0.001).of(base)
    }

    @Test
    fun `an override for the date replaces calories and supplied macros`() {
        val s = settings()
        val override = DayGoalOverride(
            id = "ovr",
            date = today,
            caloriesKcal = 1800.0,
            proteinG = 120.0,
            carbsG = null,
            fatG = 50.0,
            note = "hard workout",
            createdAt = 0,
        )

        val targets = TargetEngine.targetsFor(s, today, override = override)

        assertThat(targets.caloriesKcal).isEqualTo(1800.0)
        assertThat(targets.proteinG).isEqualTo(120.0)
        assertThat(targets.fatG).isEqualTo(50.0)
        // Unspecified carbs fall back to the computed target, never zero.
        assertThat(targets.carbsG).isGreaterThan(0.0)
    }

    @Test
    fun `pinned meal target reduces the remaining meals proportionally`() {
        val s = settings()
        val pinnedLunch = MealTarget(
            mealName = "Lunch",
            caloriesKcal = 600.0,
            proteinG = 0.0,
            carbsG = 0.0,
            fatG = 0.0,
        )

        val targets = TargetEngine.targetsFor(s, today, mealTargets = listOf(pinnedLunch))

        assertThat(targets.mealTargets.getValue("Lunch").caloriesKcal).isEqualTo(600.0)
        val sum = targets.mealTargets.values.sumOf { it.caloriesKcal }
        assertThat(sum).isWithin(0.01).of(targets.caloriesKcal)
        // Remaining calories follow the default 25/30/35/10 weights, so dinner
        // receives the largest share of what lunch did not pin.
        assertThat(targets.mealTargets.getValue("Dinner").caloriesKcal)
            .isGreaterThan(targets.mealTargets.getValue("Breakfast").caloriesKcal)
    }

    @Test
    fun `custom calories below the safety floor are raised with a warning`() {
        val s = settings().copy(customCalorieTarget = 900)
        val plan = GoalCalculator.compute(
            profile = s.profile,
            request = TargetEngine.goalRequest(s),
            today = today,
        )

        assertThat(plan.targetKcal).isEqualTo(1500.0)
        assertThat(plan.floorApplied).isTrue()
        assertThat(plan.warnings.map { it.code })
            .contains(SafetyWarning.Code.BELOW_SAFETY_FLOOR)
    }

    @Test
    fun `net carbs mode is carried into the day targets`() {
        val s = settings().copy(netCarbsMode = true)
        val targets = TargetEngine.targetsFor(s, today)
        assertThat(targets.netCarbsMode).isTrue()
    }

    @Test
    fun `meal weights never produce a negative budget`() {
        val s = settings()
        val targets = TargetEngine.targetsFor(
            s,
            today,
            mealTargets = listOf(
                MealTarget("Breakfast", 2000.0, 0.0, 0.0, 0.0),
                MealTarget("Lunch", 2000.0, 0.0, 0.0, 0.0),
            ),
        )
        assertThat(targets.mealTargets.values.sumOf { it.caloriesKcal })
            .isAtLeast(0.0)
        assertThat(targets.mealTargets.values.any { it.caloriesKcal < 0.0 }).isFalse()
    }

    @Test
    fun `weekly average helper is identity when cycling is off`() {
        val base = 2200.0
        assertThat(TargetEngine.weeklyKcalAverage(base, emptyMap()))
            .isWithin(1e-9).of(base)
        assertThat(abs(TargetEngine.weeklyKcalAverage(base, emptyMap()) - base) < 1e-9)
            .isTrue()
    }
}
