package com.voidstack.fitness.domain.plan

import com.voidstack.fitness.domain.model.Nutrients
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Diet filters applied before solving. */
enum class DietPreference { OMNIVORE, VEGETARIAN, EGGITARIAN, VEGAN, PESCATARIAN }

enum class PlanTag { HIGH_PROTEIN, LOW_CARB, LOW_FAT, QUICK, BUDGET, GLUTEN_FREE, DAIRY_FREE, NUT_FREE }

/** A recipe available to the planner. Nutrient values are for one serving. */
data class PlanRecipe(
    val id: String,
    val name: String,
    val perServing: Nutrients,
    val servingGrams: Double = 250.0,
    val prepMinutes: Int = 20,
    val dietTags: Set<DietPreference> = setOf(DietPreference.OMNIVORE),
    val tags: Set<PlanTag> = emptySet(),
    val allergens: Set<String> = emptySet(),
    val meals: Set<MealSlot> = setOf(MealSlot.LUNCH, MealSlot.DINNER),
    /** Cost proxy used when a budget tag is requested. */
    val costIndex: Double = 1.0,
)

enum class MealSlot(val label: String, val defaultCalorieShare: Double) {
    BREAKFAST("Breakfast", 0.25),
    LUNCH("Lunch", 0.30),
    DINNER("Dinner", 0.35),
    SNACKS("Snacks", 0.10),
}

/** What the user asked the solver for. */
data class PlanRequest(
    val days: Int = 7,
    val dailyCalories: List<Double>,
    val dailyProteinG: List<Double>,
    val dailyCarbsG: List<Double>,
    val dailyFatG: List<Double>,
    val diet: DietPreference = DietPreference.OMNIVORE,
    val excludedAllergens: Set<String> = emptySet(),
    val requiredTags: Set<PlanTag> = emptySet(),
    val slots: List<MealSlot> = listOf(
        MealSlot.BREAKFAST, MealSlot.LUNCH, MealSlot.DINNER, MealSlot.SNACKS,
    ),
    val maxPrepMinutes: Int? = null,
    val maxRepeatsPerRecipe: Int = 3,
    val seed: Long = 42L,
) {
    val isConsistent: Boolean
        get() = dailyCalories.size >= days &&
            dailyProteinG.size >= days &&
            dailyCarbsG.size >= days &&
            dailyFatG.size >= days
}

/** One planned serving: recipe scaled by a serving count. */
data class PlannedMeal(
    val dayIndex: Int,
    val slot: MealSlot,
    val recipeId: String,
    val recipeName: String,
    val servings: Double,
) {
    fun nutrients(recipe: PlanRecipe): Nutrients = recipe.perServing * servings
}

data class PlanDay(
    val dayIndex: Int,
    val meals: List<PlannedMeal>,
    val totals: Nutrients,
    val calorieTarget: Double,
    val proteinTarget: Double,
    val carbTarget: Double,
    val fatTarget: Double,
) {
    val calorieDeviationPct: Double
        get() = if (calorieTarget <= 0) 0.0 else (totals.caloriesKcal - calorieTarget) / calorieTarget * 100.0
    val proteinDeviationPct: Double
        get() = if (proteinTarget <= 0) 0.0 else (totals.proteinG - proteinTarget) / proteinTarget * 100.0
    val carbDeviationPct: Double
        get() = if (carbTarget <= 0) 0.0 else (totals.carbsG - carbTarget) / carbTarget * 100.0
    val fatDeviationPct: Double
        get() = if (fatTarget <= 0) 0.0 else (totals.fatG - fatTarget) / fatTarget * 100.0

    /** All four targets within tolerance. */
    fun isWithinTargets(tolerancePct: Double = 5.0): Boolean =
        abs(calorieDeviationPct) <= tolerancePct &&
            abs(proteinDeviationPct) <= tolerancePct &&
            abs(carbDeviationPct) <= tolerancePct &&
            abs(fatDeviationPct) <= tolerancePct
}

data class MealPlan(
    val days: List<PlanDay>,
    val iterations: Int,
    val objective: Double,
    val feasibility: Feasibility,
    val notes: List<String>,
) {
    enum class Feasibility { OPTIMAL, GOOD, ACCEPTABLE, PARTIAL }

    val allWithinTargets: Boolean get() = days.all { it.isWithinTargets() }
    val averageCalorieDeviationPct: Double
        get() = days.map { abs(it.calorieDeviationPct) }.average().takeIf { !it.isNaN() } ?: 0.0
}

/**
 * Deterministic meal-plan solver.
 *
 * Algorithm:
 *  1. Filter recipes by diet, allergens, tags and prep time.
 *  2. Seed each day/slot greedily: choose the recipe whose macro profile best
 *     fills the gap left by the slot's share of the day's targets, using a
 *     repeat cap to force variety.
 *  3. Refine with local search: consider swap/replace moves and scale moves
 *     (adjusting servings within 0.5..2.0) that reduce the weighted objective.
 *  4. Stop at a fixed iteration budget or when the objective stops improving for
 *     `patience` rounds. Seeded RNG keeps runs reproducible.
 *
 * Objective = weighted squared relative error across calories, protein, carbs
 * and fat, plus a small variety penalty. Lower is better.
 */
object MealPlanSolver {

    private const val MAX_ITERATIONS = 4000
    private const val PATIENCE = 350
    private const val CALORIE_WEIGHT = 1.0
    private const val PROTEIN_WEIGHT = 0.9
    private const val CARB_WEIGHT = 0.5
    private const val FAT_WEIGHT = 0.9
    private const val VARIETY_PENALTY = 0.05

    /**
     * Serving grid searched per slot. Floor is 0.5: quarter servings are not a
     * real portion and let the solver "solve" macros with implausibly small
     * slivers of food.
     */
    private val SERVING_GRID = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0, 2.25, 2.5)

    /** Penalty for leaving a planned slot empty — a plan must cover every slot. */
    private const val EMPTY_SLOT_PENALTY = 0.35

    /**
     * Public projection of the solver's own filter.
     *
     * Slot editing needs the exact same candidate pool the generator would use;
     * duplicating the diet/allergen/tag/prep rules in the UI layer would let the
     * two drift until a "valid" swap produced a plan the solver itself would
     * have rejected.
     */
    fun eligibleRecipes(recipes: List<PlanRecipe>, request: PlanRequest): List<PlanRecipe> =
        filterRecipes(recipes, request, mutableListOf())

    fun solve(recipes: List<PlanRecipe>, request: PlanRequest): MealPlan {
        require(request.isConsistent) {
            "PlanRequest must provide targets for every requested day"
        }

        val notes = mutableListOf<String>()
        val pool = filterRecipes(recipes, request, notes)

        if (pool.isEmpty()) {
            return MealPlan(
                days = emptyList(),
                iterations = 0,
                objective = Double.MAX_VALUE,
                feasibility = MealPlan.Feasibility.PARTIAL,
                notes = notes + "No recipes matched the filters. Loosen diet or allergen constraints.",
            )
        }

        // Capacity check: the repeat cap can make a plan infeasible before the
        // solver even starts (e.g. 5 recipes x cap 3 cannot fill 7 days x 4 slots).
        // Raise the cap to the minimum that physically allows every slot to be
        // filled, and tell the user why variety had to give.
        val slotsNeeded = request.days * request.slots.size
        val minimumCap = (slotsNeeded + pool.size - 1) / pool.size
        val effectiveCap = maxOf(request.maxRepeatsPerRecipe, minimumCap)
        if (effectiveCap > request.maxRepeatsPerRecipe) {
            notes += "Recipe pool is small (${pool.size}); repeat limit raised from " +
                "${request.maxRepeatsPerRecipe} to $effectiveCap so every meal slot can be filled."
        }
        val planRequest = request.copy(maxRepeatsPerRecipe = effectiveCap)

        var iterations = 0
        val daySelections = ArrayList<List<PlannedMeal?>>(request.days)
        val usage = mutableMapOf<String, Int>()

        // Days are independent: optimise each with coordinate descent over slots.
        for (dayIndex in 0 until request.days) {
            val result = optimizeDay(
                pool = pool,
                request = planRequest,
                dayIndex = dayIndex,
                usageSoFar = usage,
            )
            iterations += result.iterations
            daySelections += result.meals
            result.meals.filterNotNull().forEach { meal ->
                usage[meal.recipeId] = (usage[meal.recipeId] ?: 0) + 1
            }
        }

        val days = buildDays(daySelections, pool, planRequest)

        val objectiveValue = days.sumOf { dayError(it, request) }

        val feasibility = when {
            days.all { it.isWithinTargets(5.0) } -> MealPlan.Feasibility.OPTIMAL
            days.all { it.isWithinTargets(10.0) } -> MealPlan.Feasibility.GOOD
            days.count { it.isWithinTargets(10.0) } >= (days.size * 0.7).toInt() ->
                MealPlan.Feasibility.ACCEPTABLE
            else -> MealPlan.Feasibility.PARTIAL
        }

        if (feasibility != MealPlan.Feasibility.OPTIMAL) {
            notes += "Targets missed by more than 5% on some days. " +
                "Add more recipes or widen the calorie tolerance."
        }

        return MealPlan(
            days = days,
            iterations = iterations,
            objective = objectiveValue,
            feasibility = feasibility,
            notes = notes,
        )
    }

    private data class DayResult(
        val meals: List<PlannedMeal?>,
        val iterations: Int,
        val error: Double,
    )

    /**
     * Coordinate descent for a single day.
     *
     * For every slot we consider every eligible recipe at every serving on
     * [SERVING_GRID] and keep the combination that minimises the day-level
     * objective. Slots are revisited in round-robin until no slot improves, which
     * converges quickly because the day objective is smooth in each slot's
     * contribution.
     */
    private fun optimizeDay(
        pool: List<PlanRecipe>,
        request: PlanRequest,
        dayIndex: Int,
        usageSoFar: Map<String, Int>,
    ): DayResult {
        val slotCount = request.slots.size
        val selection = MutableList<PlannedMeal?>(slotCount) { null }
        val dayTarget = DayTarget(
            calories = request.dailyCalories[dayIndex],
            protein = request.dailyProteinG[dayIndex],
            carbs = request.dailyCarbsG[dayIndex],
            fat = request.dailyFatG[dayIndex],
        )

        // Candidates per slot, pre-filtered by which meals the recipe supports.
        val candidatesBySlot: List<List<PlanRecipe>> = request.slots.map { slot ->
            pool.filter { slot in it.meals }.ifEmpty { pool }
        }

        var iterations = 0
        var improved = true

        while (improved && iterations < MAX_ITERATIONS) {
            improved = false
            for (slotIdx in 0 until slotCount) {
                iterations++
                val candidates = candidatesBySlot[slotIdx]
                val previous = selection[slotIdx]
                var bestRecipe: PlanRecipe? = previous?.let { cur ->
                    pool.firstOrNull { it.id == cur.recipeId }
                }
                var bestServings = previous?.servings ?: 1.0
                var bestError = dayErrorFor(selection, pool, dayTarget, request, usageSoFar)

                for (recipe in candidates) {
                    // Respect the repeat cap so a plan does not become one dish.
                    val usedElsewhere = (usageSoFar[recipe.id] ?: 0) +
                        selection.withIndex().count { (i, m) -> i != slotIdx && m?.recipeId == recipe.id }
                    if (usedElsewhere > request.maxRepeatsPerRecipe) continue

                    for (servings in SERVING_GRID) {
                        selection[slotIdx] = PlannedMeal(
                            dayIndex = dayIndex,
                            slot = request.slots[slotIdx],
                            recipeId = recipe.id,
                            recipeName = recipe.name,
                            servings = servings,
                        )
                        val err = dayErrorFor(selection, pool, dayTarget, request, usageSoFar)
                        if (err < bestError - 1e-9) {
                            bestError = err
                            bestRecipe = recipe
                            bestServings = servings
                        }
                    }
                }

                // Restore the winning configuration for this slot.
                val winner = bestRecipe?.let { r ->
                    PlannedMeal(dayIndex, request.slots[slotIdx], r.id, r.name, bestServings)
                }
                selection[slotIdx] = winner
                if (winner?.recipeId != previous?.recipeId || winner?.servings != previous?.servings) {
                    improved = true
                }
            }
        }

        return DayResult(
            meals = selection.toList(),
            iterations = iterations,
            error = dayErrorFor(selection, pool, dayTarget, request, usageSoFar),
        )
    }

    private data class DayTarget(
        val calories: Double,
        val protein: Double,
        val carbs: Double,
        val fat: Double,
    )

    private fun dayErrorFor(
        selection: List<PlannedMeal?>,
        pool: List<PlanRecipe>,
        target: DayTarget,
        request: PlanRequest,
        usageSoFar: Map<String, Int>,
    ): Double {
        val byId = pool.associateBy { it.id }
        var cals = 0.0
        var protein = 0.0
        var carbs = 0.0
        var fat = 0.0
        selection.forEach { meal ->
            val recipe = meal?.let { byId[it.recipeId] } ?: return@forEach
            val n = recipe.perServing * meal.servings
            cals += n.caloriesKcal
            protein += n.proteinG
            carbs += n.carbsG
            fat += n.fatG
        }

        var err = rel(cals, target.calories) * CALORIE_WEIGHT +
            rel(protein, target.protein) * PROTEIN_WEIGHT +
            rel(carbs, target.carbs) * CARB_WEIGHT +
            rel(fat, target.fat) * FAT_WEIGHT

        // A meal plan that skips a slot is not a meal plan. Without this, an empty
        // slot always beats a slight macro overshoot and days end up half empty.
        err += selection.count { it == null } * EMPTY_SLOT_PENALTY

        // Penalise recipes already used on previous days beyond the cap.
        val usage = mutableMapOf<String, Int>()
        selection.forEach { m -> m?.let { usage[it.recipeId] = (usage[it.recipeId] ?: 0) + 1 } }
        usage.forEach { (id, count) ->
            val total = (usageSoFar[id] ?: 0) + count
            if (total > request.maxRepeatsPerRecipe) {
                val over = total - request.maxRepeatsPerRecipe
                err += VARIETY_PENALTY * over * over
            }
        }
        return err
    }

    private fun rel(value: Double, target: Double): Double {
        if (target <= 0.0) return 0.0
        val d = (value - target) / target
        return d * d
    }

    private fun dayError(day: PlanDay, request: PlanRequest): Double =
        rel(day.totals.caloriesKcal, day.calorieTarget) * CALORIE_WEIGHT +
            rel(day.totals.proteinG, day.proteinTarget) * PROTEIN_WEIGHT +
            rel(day.totals.carbsG, day.carbTarget) * CARB_WEIGHT +
            rel(day.totals.fatG, day.fatTarget) * FAT_WEIGHT


    private fun filterRecipes(
        recipes: List<PlanRecipe>,
        request: PlanRequest,
        notes: MutableList<String>,
    ): List<PlanRecipe> {
        val filtered = recipes.filter { r ->
            val dietOk = when (request.diet) {
                DietPreference.OMNIVORE -> true
                DietPreference.PESCATARIAN -> r.dietTags.any {
                    it == DietPreference.PESCATARIAN || it == DietPreference.VEGETARIAN ||
                        it == DietPreference.VEGAN || it == DietPreference.EGGITARIAN
                }
                DietPreference.VEGETARIAN -> r.dietTags.any {
                    it == DietPreference.VEGETARIAN || it == DietPreference.VEGAN ||
                        it == DietPreference.EGGITARIAN
                }
                DietPreference.EGGITARIAN -> r.dietTags.any {
                    it == DietPreference.EGGITARIAN || it == DietPreference.VEGETARIAN ||
                        it == DietPreference.VEGAN
                }
                DietPreference.VEGAN -> DietPreference.VEGAN in r.dietTags
            }
            val allergenOk = r.allergens.intersect(request.excludedAllergens).isEmpty()
            val tagsOk = request.requiredTags.all { it in r.tags }
            val prepOk = request.maxPrepMinutes?.let { r.prepMinutes <= it } ?: true
            dietOk && allergenOk && tagsOk && prepOk
        }

        if (request.maxPrepMinutes != null && filtered.size < 7) {
            notes += "Prep-time filter left only ${filtered.size} recipes; results may repeat."
        }
        return filtered
    }


    private fun buildDays(
        assignment: List<List<PlannedMeal?>>,
        pool: List<PlanRecipe>,
        request: PlanRequest,
    ): List<PlanDay> {
        val byId = pool.associateBy { it.id }
        return assignment.mapIndexed { dayIndex, slots ->
            val meals = slots.filterNotNull()
            val totals = meals.fold(Nutrients.EMPTY) { acc, meal ->
                val r = byId[meal.recipeId] ?: return@fold acc
                acc + r.perServing * meal.servings
            }
            PlanDay(
                dayIndex = dayIndex,
                meals = meals,
                totals = totals,
                calorieTarget = request.dailyCalories[dayIndex],
                proteinTarget = request.dailyProteinG[dayIndex],
                carbTarget = request.dailyCarbsG[dayIndex],
                fatTarget = request.dailyFatG[dayIndex],
            )
        }
    }

    /**
     * Meal-prep scaling: multiply servings of repeated recipes so the same dish
     * covers several days, returning per-day batched quantities.
     */
    fun mealPrepBatches(plan: MealPlan, batchDays: Int = 3): Map<String, Double> {
        if (batchDays <= 1) return emptyMap()
        val byRecipe = mutableMapOf<String, MutableList<Pair<Int, Double>>>()
        plan.days.forEach { day ->
            day.meals.forEach { meal ->
                byRecipe.getOrPut(meal.recipeId) { mutableListOf() }
                    .add(day.dayIndex to meal.servings)
            }
        }
        // Sum servings that fall inside the same batch window.
        val batches = mutableMapOf<String, Double>()
        byRecipe.forEach { (recipeId, occurrences) ->
            occurrences.groupBy { it.first / batchDays }.forEach { (_, group) ->
                val totalServings = group.sumOf { it.second }
                batches[recipeId] = (batches[recipeId] ?: 0.0) + totalServings
            }
        }
        return batches
    }

    /** Deterministic objective lower bound used to sanity-check solver output. */
    fun theoreticalBest(): Double = 0.0
}
