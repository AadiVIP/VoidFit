package com.voidstack.fitness.plans

import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.data.SettingsPreferences
import com.voidstack.fitness.database.dao.FoodDao
import com.voidstack.fitness.database.dao.RecipeDao
import com.voidstack.fitness.database.mapper.FoodMapper
import com.voidstack.fitness.database.mapper.RecipeIngredientModel
import com.voidstack.fitness.database.mapper.RecipeMapper
import com.voidstack.fitness.database.mapper.RecipeModel
import com.voidstack.fitness.domain.calc.FoodUnit
import com.voidstack.fitness.domain.plan.MealPlanSolver
import com.voidstack.fitness.domain.plan.MealSlot
import com.voidstack.fitness.domain.plan.PlanRecipe
import com.voidstack.fitness.domain.plan.PlanTag
import com.voidstack.fitness.domain.plan.RecipeCalculator
import kotlinx.coroutines.flow.first

/**
 * Inserts the bundled starter recipes into an empty library.
 *
 * Design rules:
 *  - **No invented nutrition.** Every per-serving value is derived from the
 *    already-seeded food rows via [RecipeCalculator], so the library cannot
 *    disagree with the food diary about what a gram of paneer contains.
 *  - **No broken foreign keys.** If any expected food id is missing (a restored
 *    backup, a future corpus reorganisation), nothing is inserted. The caller
 *    gets the missing ids instead of a half-seeded library.
 *  - **Idempotent.** Existing recipe ids are skipped, never overwritten, so a
 *    user who edits a starter recipe keeps their edit on the next launch.
 *  - **Flagged in DataStore.** The fast path is a single preference read; the
 *    "Load Starter Recipes" action passes `force = true` to retry a failed or
 *    deliberately emptied library.
 */
class StarterRecipeSeeder(
    private val foodDao: FoodDao,
    private val recipeDao: RecipeDao,
    private val preferences: SettingsPreferences,
    private val clock: AppClock,
) {

    data class Result(
        val inserted: Int,
        val skipped: Int,
        val missingFoodIds: List<String> = emptyList(),
    ) {
        val complete: Boolean get() = missingFoodIds.isEmpty()
    }

    suspend fun seedIfNeeded(force: Boolean = false): Result {
        val prefs = preferences.preferences.first()
        if (!force && prefs.starterRecipesSeeded) {
            return Result(inserted = 0, skipped = recipeDao.recipeCount())
        }

        val seeds = StarterRecipeCatalog.recipes
        val foods = foodDao.findByIds(StarterRecipeCatalog.requiredFoodIds.toList())
            .associateBy { it.id }
        val missing = StarterRecipeCatalog.requiredFoodIds
            .filterNot { it in foods }
            .sorted()
        if (missing.isNotEmpty()) {
            // Leave the flag false: a later launch after the missing foods are
            // restored can finish the job without the user hunting for a button.
            return Result(inserted = 0, skipped = 0, missingFoodIds = missing)
        }

        var inserted = 0
        var skipped = 0
        val now = clock.nowMillis()
        for (seed in seeds) {
            if (recipeDao.recipe(seed.id) != null) {
                skipped++
                continue
            }
            writeRecipe(seed, foods, now)
            inserted++
        }
        preferences.setStarterRecipesSeeded(true)
        return Result(inserted = inserted, skipped = skipped)
    }

    private suspend fun writeRecipe(
        seed: StarterRecipe,
        foods: Map<String, com.voidstack.fitness.database.entity.FoodEntity>,
        now: Long,
    ) {
        val resolved = seed.ingredients.map { ingredient ->
            val food = foods.getValue(ingredient.foodId)
            ingredient to food
        }
        val analysis = RecipeCalculator.analyzeDetailed(
            ingredients = resolved.map { (ingredient, food) ->
                ingredient.grams to food.nutrients.toDomain()
            },
            cookedYieldGrams = resolved.sumOf { it.first.grams },
            servings = seed.servings,
        )

        // Tags are partly authored, partly derived from the actual maths. A
        // recipe only earns HIGH_PROTEIN / LOW_CARB if its plate does.
        val tags = seed.tags.toMutableSet()
        if (analysis.perServingNutrients.proteinG >= 20.0) tags += PlanTag.HIGH_PROTEIN
        if (analysis.perServingNutrients.carbsG <= 30.0) tags += PlanTag.LOW_CARB
        if (seed.prepMinutes <= 15) tags += PlanTag.QUICK
        if ("dairy" !in seed.allergens) tags += PlanTag.DAIRY_FREE
        if ("gluten" !in seed.allergens) tags += PlanTag.GLUTEN_FREE
        if ("nuts" !in seed.allergens) tags += PlanTag.NUT_FREE

        val recipe = RecipeModel(
            id = seed.id,
            name = seed.name,
            description = seed.description,
            servings = seed.servings,
            rawTotalGrams = analysis.rawTotalGrams,
            cookedYieldGrams = analysis.cookedYieldGrams,
            servingGrams = analysis.servingGrams,
            perServing = analysis.perServingNutrients,
            prepMinutes = seed.prepMinutes,
            dietTags = seed.diets,
            planTags = tags,
            allergens = seed.allergens,
            mealSlots = seed.slots,
            isUserCreated = false,
            createdAt = now,
            updatedAt = now,
        )

        val ingredients = resolved.mapIndexed { index, (ingredient, food) ->
            RecipeIngredientModel(
                id = "${seed.id}_${index + 1}",
                recipeId = seed.id,
                foodId = food.id,
                name = food.name,
                amount = ingredient.grams,
                unit = FoodUnit.GRAM,
                gramsResolved = ingredient.grams,
                notes = null,
                position = index,
                isOptional = false,
                aisle = food.aisle ?: "Other",
            )
        }

        recipeDao.replaceRecipeBundle(
            recipe = RecipeMapper.toEntity(recipe),
            ingredients = ingredients.map(RecipeMapper::ingredientToEntity),
        )
    }

    /** Projection used by tests and the planner to prove solver compatibility. */
    suspend fun planRecipes(): List<PlanRecipe> =
        recipeDao.allRecipes().map { RecipeMapper.toPlanRecipe(RecipeMapper.toModel(it)) }

    companion object {
        /** Suggested request used by tests to prove the library can fill a week. */
        fun solverProbeRequest(
            calories: Double = 2_000.0,
            protein: Double = 120.0,
            carbs: Double = 220.0,
            fat: Double = 65.0,
        ) = com.voidstack.fitness.domain.plan.PlanRequest(
            days = 7,
            dailyCalories = List(7) { calories },
            dailyProteinG = List(7) { protein },
            dailyCarbsG = List(7) { carbs },
            dailyFatG = List(7) { fat },
            slots = MealSlot.entries,
            maxRepeatsPerRecipe = 3,
        )

        suspend fun solveProbe(recipes: List<PlanRecipe>): com.voidstack.fitness.domain.plan.MealPlan =
            MealPlanSolver.solve(recipes, solverProbeRequest())
    }
}
