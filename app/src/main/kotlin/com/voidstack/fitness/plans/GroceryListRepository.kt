package com.voidstack.fitness.plans

import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.data.Ids
import com.voidstack.fitness.database.dao.RecipeDao
import com.voidstack.fitness.database.entity.MealPlanEntity
import com.voidstack.fitness.database.mapper.FoodMapper
import com.voidstack.fitness.database.mapper.GroceryMapper
import com.voidstack.fitness.database.mapper.MealPlanMapper
import com.voidstack.fitness.database.mapper.RecipeMapper
import com.voidstack.fitness.database.mapper.RecipeModel
import com.voidstack.fitness.domain.plan.GroceryLine
import com.voidstack.fitness.domain.plan.GroceryListBuilder
import com.voidstack.fitness.domain.plan.GrocerySourceLine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlin.math.roundToInt

/** A grocery row with the identity the UI needs to toggle or delete it. */
data class GroceryEntry(
    val id: String,
    val name: String,
    val aisle: String,
    val display: String,
    val totalGrams: Double,
    val checked: Boolean,
    val manual: Boolean,
    val unresolved: Boolean,
    val sourceRecipes: List<String>,
)

sealed interface GroceryRebuildResult {
    data class Rebuilt(
        val items: Int,
        val manualKept: Int,
        val planStart: LocalDate,
    ) : GroceryRebuildResult

    data object NoPlan : GroceryRebuildResult
}

/**
 * Grocery list storage and aggregation.
 *
 * Generated lines are rebuilt from the active plan; manually added lines have
 * `plan_id = null` and survive every rebuild unless the user explicitly clears
 * them. Checked state is preserved by normalized name so a rebuild after a
 * single slot edit does not undo the shopping already done.
 */
class GroceryListRepository(
    private val recipeDao: RecipeDao,
    private val clock: AppClock,
) {

    fun observeItems(): Flow<List<GroceryEntry>> =
        recipeDao.observeGroceryItems().map { rows ->
            rows.map { entity ->
                val line = GroceryMapper.toModel(entity)
                GroceryEntry(
                    id = entity.id,
                    name = line.name,
                    aisle = line.aisle,
                    display = line.display,
                    totalGrams = line.totalGrams,
                    checked = line.checked,
                    manual = entity.planId == null,
                    unresolved = line.unresolved,
                    sourceRecipes = line.sourceRecipes,
                )
            }
        }

    suspend fun setChecked(id: String, checked: Boolean) =
        recipeDao.setGroceryChecked(id, checked)

    suspend fun clearChecked() = recipeDao.deleteCheckedGrocery()

    suspend fun delete(id: String) = recipeDao.deleteGroceryItem(id)

    /** Adds a manual line. Returns null for a blank name. */
    suspend fun addManual(name: String, display: String = "1 item"): GroceryEntry? {
        val clean = name.trim()
        if (clean.isBlank()) return null
        val entity = com.voidstack.fitness.database.entity.GroceryItemEntity(
            id = "manual_${Ids.newId()}",
            planId = null,
            name = clean,
            nameNormalized = FoodMapper.normalizeName(clean),
            aisle = "Other",
            totalGrams = 0.0,
            display = display.trim().ifBlank { "1 item" },
            isChecked = false,
            isUnresolved = false,
            sourceRecipes = "",
            position = 0,
            createdAt = clock.nowMillis(),
        )
        recipeDao.upsertGroceryItem(entity)
        return GroceryEntry(
            id = entity.id,
            name = entity.name,
            aisle = entity.aisle,
            display = entity.display,
            totalGrams = 0.0,
            checked = false,
            manual = true,
            unresolved = false,
            sourceRecipes = emptyList(),
        )
    }

    suspend fun updateManual(id: String, name: String, display: String): Boolean {
        val existing = recipeDao.groceryItem(id) ?: return false
        val clean = name.trim()
        if (clean.isBlank()) return false
        val updated = existing.copy(
            name = clean,
            nameNormalized = FoodMapper.normalizeName(clean),
            display = display.trim().ifBlank { "1 item" },
        )
        recipeDao.upsertGroceryItem(updated)
        return true
    }

    suspend fun rebuildFromLatestPlan(keepManual: Boolean = true): GroceryRebuildResult {
        val plan = recipeDao.latestPlan() ?: return GroceryRebuildResult.NoPlan
        return rebuildFromPlan(plan, keepManual)
    }

    suspend fun rebuildFromPlan(
        plan: MealPlanEntity,
        keepManual: Boolean = true,
    ): GroceryRebuildResult {
        val days = MealPlanMapper.decodedDays(plan)
        val recipes = recipeDao.allRecipes()
            .associate { it.id to RecipeMapper.toModel(it) }
        val ingredients = recipeDao.allRecipeIngredients()
            .groupBy { it.recipeId }
        val existing = recipeDao.allGroceryItems()
        val manual = existing.filter { it.planId == null }
        val checkedByKey = existing.associate {
            it.nameNormalized to it.isChecked
        }
        val manualKeys = if (keepManual) manual.map { it.nameNormalized }.toSet() else emptySet()

        val lines = mutableListOf<GrocerySourceLine>()
        val usedRecipes = mutableSetOf<String>()
        days.forEach { day ->
            day.meals.forEach { meal ->
                val recipe = recipes[meal.recipeId] ?: return@forEach
                usedRecipes += recipe.id
                val scale = if (recipe.servings > 0) meal.servings / recipe.servings else meal.servings
                ingredients[recipe.id].orEmpty().forEach { ingredient ->
                    val grams = ingredient.gramsResolved * scale
                    if (grams > 0.0) {
                        lines += GrocerySourceLine(
                            name = ingredient.name,
                            aisle = ingredient.aisle,
                            grams = grams,
                            recipeName = recipe.name,
                            originalDisplay = "${grams.roundToInt()} g",
                        )
                    }
                }
            }
        }

        val built = GroceryListBuilder.build(lines)
            .filterNot { FoodMapper.normalizeName(it.name) in manualKeys }
        val generated = built.mapIndexed { index, line ->
            val checked = checkedByKey[FoodMapper.normalizeName(line.name)] ?: false
            GroceryMapper.toEntity(
                model = line.copy(checked = checked),
                id = generatedId(line, index),
                planId = plan.id,
                position = index,
            )
        }

        if (keepManual) {
            recipeDao.clearGeneratedGrocery()
        } else {
            recipeDao.clearGrocery()
        }
        if (generated.isNotEmpty()) recipeDao.upsertGroceryItems(generated)

        return GroceryRebuildResult.Rebuilt(
            items = generated.size,
            manualKept = if (keepManual) manual.size else 0,
            planStart = MealPlanMapper.startDate(plan),
        )
    }

    /**
     * Preserve a sensible stable id across rebuilds when the line survives.
     * The list is cleared first, so uniqueness only matters within this batch.
     */
    private fun generatedId(line: GroceryLine, index: Int): String {
        val slug = FoodMapper.normalizeName(line.name)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(40)
        return "gen_${index}_$slug"
    }

    /** Used by the UI to explain what the rebuild did. */
    fun describe(result: GroceryRebuildResult): String = when (result) {
        is GroceryRebuildResult.Rebuilt -> buildString {
            append("Rebuilt ${result.items} item(s)")
            if (result.manualKept > 0) append(", kept ${result.manualKept} manual")
            append(" from the week of ${result.planStart.shortLabel()}.")
        }
        GroceryRebuildResult.NoPlan -> "Generate a meal plan first — there is nothing to aggregate yet."
    }
}
