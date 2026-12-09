package com.voidstack.fitness.goals

import com.voidstack.fitness.database.mapper.DayGoalOverride
import com.voidstack.fitness.database.mapper.DayTargetsAssembler
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.domain.calc.DayTargets
import com.voidstack.fitness.domain.calc.DiaryCalculator
import com.voidstack.fitness.domain.calc.GoalCalculator
import com.voidstack.fitness.domain.calc.GoalPlan
import com.voidstack.fitness.domain.calc.GoalRequest
import com.voidstack.fitness.domain.calc.MacroCalculator
import com.voidstack.fitness.domain.calc.MacroMode
import com.voidstack.fitness.domain.calc.MacroTargets
import com.voidstack.fitness.domain.calc.MealTarget
import com.voidstack.fitness.domain.calc.WeeklyRate
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.math.max

/** The four default meal sections, matching MyFitnessPal's ordering. */
val DEFAULT_MEALS = listOf("Breakfast", "Lunch", "Dinner", "Snacks")

/** Default energy split across the four meals. */
private val DEFAULT_MEAL_WEIGHTS = mapOf(
    "Breakfast" to 0.25,
    "Lunch" to 0.30,
    "Dinner" to 0.35,
    "Snacks" to 0.10,
)

/**
 * Turns persisted settings into the concrete targets a given date should show.
 *
 * This is the single place the app decides "what is my goal today". Everything
 * downstream — the dashboard ring, the diary's meal headers, the day-override
 * sheet — reads [DayTargets] from here rather than recomputing, so there is one
 * answer per day and no screen can disagree with another.
 *
 * The pipeline, in order:
 *  1. Profile + goal request → [GoalPlan] (BMR, TDEE, floor-clamped calories).
 *  2. Macro mode → [MacroTargets] (percentage split or exact grams).
 *  3. Weekday cycling → today's calorie/macro target, weekly total preserved.
 *  4. A specific-date override → the user's last word on that day.
 *  5. Per-meal targets derived from that day's calories.
 */
object TargetEngine {

    /** The goal request implied by the user's stored settings. */
    fun goalRequest(settings: UserSettings): GoalRequest = GoalRequest(
        goalType = settings.goalType,
        weeklyRate = WeeklyRate(settings.weeklyRateKg),
        targetWeightKg = settings.targetWeightKg,
        targetDate = settings.targetDate,
        customCalories = settings.customCalorieTarget,
    )

    /** Base plan before any per-day cycling or override is applied. */
    fun goalPlan(settings: UserSettings, today: LocalDate): GoalPlan =
        GoalCalculator.compute(
            profile = settings.profile,
            request = goalRequest(settings),
            today = today,
        )

    /**
     * Daily macro targets from the plan's calorie budget.
     *
     * Grame mode wins when the user has entered grams for all three macros;
     * otherwise the percentage split is used. Partial grams are treated as "not
     * configured" so a half-filled form cannot silently zero a macro.
     */
    fun macroTargets(settings: UserSettings, caloriesKcal: Double): MacroTargets {
        val protein = settings.proteinGrams
        val carbs = settings.carbsGrams
        val fat = settings.fatGrams
        if (settings.macroMode == MacroMode.GRAMS &&
            protein != null && carbs != null && fat != null &&
            protein > 0.0 && carbs > 0.0 && fat > 0.0
        ) {
            return MacroCalculator.fromGrams(
                proteinG = protein,
                carbsG = carbs,
                fatG = fat,
            )
        }
        return MacroCalculator.fromPercentages(max(1.0, caloriesKcal), settings.macroSplit)
    }

    /**
     * Full targets for one date.
     *
     * @param weekdayMultipliers per-weekday calorie cycling; empty disables it.
     * @param override a stored override for exactly this date, if one exists.
     * @param mealTargets per-meal overrides; empty falls back to the default split.
     */
    fun targetsFor(
        settings: UserSettings,
        plan: GoalPlan,
        date: LocalDate,
        weekdayMultipliers: Map<DayOfWeek, Double> = emptyMap(),
        override: DayGoalOverride? = null,
        mealTargets: List<MealTarget> = emptyList(),
    ): DayTargets {
        val baseKcal = plan.targetKcal
        val cycledKcal = DiaryCalculator.targetForDay(
            baseDailyKcal = baseKcal,
            day = date.dayOfWeek,
            multipliers = weekdayMultipliers,
        )
        val baseMacros = macroTargets(settings, cycledKcal)
        // Macro grams follow the cycled calories, keeping the split identity.
        val cycledMacros = if (weekdayMultipliers.isEmpty()) baseMacros
        else MacroCalculator.rescaleToCalories(baseMacros, cycledKcal)

        return DayTargetsAssembler.assemble(
            baseCalories = cycledKcal,
            baseMacros = cycledMacros,
            mealTargets = resolveMealTargets(cycledKcal, cycledMacros, mealTargets),
            waterGoalMl = settings.waterGoalMl,
            netCarbsMode = settings.netCarbsMode,
            exerciseCreditMode = settings.exerciseCreditMode,
            override = override,
        )
    }

    /** Convenience: compute the plan and the targets in one call. */
    fun targetsFor(
        settings: UserSettings,
        date: LocalDate,
        weekdayMultipliers: Map<DayOfWeek, Double> = emptyMap(),
        override: DayGoalOverride? = null,
        mealTargets: List<MealTarget> = emptyList(),
    ): DayTargets = targetsFor(
        settings = settings,
        plan = goalPlan(settings, date),
        date = date,
        weekdayMultipliers = weekdayMultipliers,
        override = override,
        mealTargets = mealTargets,
    )

    /**
     * Per-meal calorie and macro targets.
     *
     * Explicit targets win where present; every other meal gets its share of the
     * remaining calories by weight, so the meals still sum to the day's budget
     * even when only, say, dinner has been pinned.
     */
    fun resolveMealTargets(
        dailyKcal: Double,
        dailyMacros: MacroTargets,
        explicit: List<MealTarget>,
    ): Map<String, MealTarget> {
        val pinned = explicit.associateBy { it.mealName }
        val meals = (DEFAULT_MEALS + pinned.keys).distinct()
        val pinnedKcal = meals.sumOf { pinned[it]?.caloriesKcal ?: 0.0 }
        val remaining = (dailyKcal - pinnedKcal).coerceAtLeast(0.0)

        val unpinned = meals.filter { pinned[it] == null }
        val weights = unpinned.associateWith { DEFAULT_MEAL_WEIGHTS[it] ?: 1.0 }
        val weightSum = weights.values.sum().takeIf { it > 0.0 } ?: 1.0
        val autoKcal = weights.mapValues { (_, w) -> remaining * (w / weightSum) }

        return meals.associateWith { meal ->
            pinned[meal] ?: run {
                val kcal = autoKcal[meal] ?: 0.0
                val macros = MacroCalculator.rescaleToCalories(dailyMacros, max(1.0, kcal))
                MealTarget(
                    mealName = meal,
                    caloriesKcal = kcal,
                    proteinG = macros.proteinG,
                    carbsG = macros.carbsG,
                    fatG = macros.fatG,
                )
            }
        }
    }

    /**
     * Summary of the week's planned calories, for the "weekly average" line in
     * onboarding: cycling must not silently change the weekly total.
     */
    fun weeklyKcalAverage(baseKcal: Double, multipliers: Map<DayOfWeek, Double>): Double {
        if (multipliers.isEmpty()) return baseKcal
        return DayOfWeek.entries
            .map { DiaryCalculator.targetForDay(baseKcal, it, multipliers) }
            .average()
    }
}
