package com.voidstack.fitness.catalog

import com.voidstack.fitness.data.Ids
import com.voidstack.fitness.database.dao.FoodDao
import com.voidstack.fitness.database.dao.RecipeDao
import com.voidstack.fitness.database.entity.FoodSource
import com.voidstack.fitness.database.mapper.DiaryEntryModel
import com.voidstack.fitness.database.mapper.FoodMapper
import com.voidstack.fitness.database.mapper.FoodModel
import com.voidstack.fitness.database.mapper.RecipeMapper
import com.voidstack.fitness.database.mapper.RecipeModel
import com.voidstack.fitness.database.mapper.SavedMealItemModel
import com.voidstack.fitness.database.mapper.SavedMealMapper
import com.voidstack.fitness.database.mapper.SavedMealModel
import com.voidstack.fitness.domain.calc.FoodUnit
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.domain.plan.DietPreference
import com.voidstack.fitness.domain.plan.MealSlot
import com.voidstack.fitness.domain.plan.RecipeAnalysis
import com.voidstack.fitness.domain.plan.RecipeCalculator
import com.voidstack.fitness.domain.plan.RecipeDraft
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** A recipe plus its ingredient rows, as the builder and planner need it. */
data class RecipeBundle(
    val recipe: RecipeModel,
    val ingredients: List<com.voidstack.fitness.database.mapper.RecipeIngredientModel>,
)

/** A saved meal with its items resolved. */
data class SavedMealBundle(
    val meal: SavedMealModel,
    val items: List<SavedMealItemModel>,
)

/**
 * Authoring-side CRUD: custom foods, recipes and saved meals.
 *
 * Splits from `FoodSearchRepository` (which is read-only search) and
 * `DiaryRepository` (which owns history) so each class has one reason to change.
 * Everything that a user can create, edit or delete by hand lives here.
 */
class CatalogRepository(
    private val foodDao: FoodDao,
    private val recipeDao: RecipeDao,
) {

    // -------------------------------------------------------- custom foods

    fun observeCustomFoods(limit: Int = 200): Flow<List<FoodModel>> =
        foodDao.observeUserFoods(limit).map { rows -> rows.map(FoodMapper::toModel) }

    suspend fun customFood(id: String): FoodModel? =
        foodDao.findById(id)?.takeIf { it.isUserCreated }?.let(FoodMapper::toModel)

    suspend fun food(id: String): FoodModel? =
        foodDao.findById(id)?.let(FoodMapper::toModel)

    /**
     * Creates or updates a user food.
     *
     * `created_at` is preserved when the row already exists so "recently added"
     * ordering does not jump when a user fixes a typo a month later.
     */
    suspend fun saveCustomFood(
        existingId: String?,
        name: String,
        brand: String?,
        servingGrams: Double,
        servingDescription: String,
        gramsPerCount: Double?,
        perServing: Nutrients,
        barcode: String?,
        dietTags: List<String>,
        allergens: List<String>,
        now: Long = System.currentTimeMillis(),
    ): FoodModel {
        val per100 = if (servingGrams > 0.0) perServing.per100Grams(servingGrams) else perServing
        val id = existingId ?: "user_${Ids.newId()}"
        val createdAt = existingId?.let { foodDao.findById(it)?.createdAt } ?: now
        val model = FoodMapper.userFood(
            id = id,
            name = name.trim(),
            per100g = per100,
            servingGrams = servingGrams,
            brand = brand?.trim()?.takeIf { it.isNotEmpty() },
            barcode = barcode?.trim()?.takeIf { it.isNotEmpty() },
            gramsPerCount = gramsPerCount,
            now = now,
        ).copy(
            servingDescription = servingDescription.ifBlank { "${servingGrams.toInt()} g" },
            dietTags = dietTags,
            allergens = allergens,
            createdAt = createdAt,
            updatedAt = now,
        )
        foodDao.upsert(FoodMapper.toEntity(model))
        return model
    }

    /** Deletes a user food. Seeded and cached rows are refused. */
    suspend fun deleteCustomFood(id: String): Boolean {
        val entity = foodDao.findById(id) ?: return false
        if (!entity.isUserCreated) return false
        foodDao.deleteById(id)
        return true
    }

    // ------------------------------------------------------------ recipes

    fun observeRecipes(): Flow<List<RecipeModel>> =
        recipeDao.observeRecipes().map { rows -> rows.map(RecipeMapper::toModel) }

    suspend fun recipe(id: String): RecipeBundle? {
        val recipe = recipeDao.recipe(id) ?: return null
        return RecipeBundle(
            recipe = RecipeMapper.toModel(recipe),
            ingredients = recipeDao.ingredients(id).map(RecipeMapper::ingredientToModel),
        )
    }

    /**
     * Persists a recipe from its analysed draft.
     *
     * The per-serving nutrient columns are written from [RecipeAnalysis], so the
     * planner never has to re-run the maths on read. Yield and serving weight are
     * stored alongside so the diary can offer "1 serving (312 g)" as a portion.
     */
    suspend fun saveRecipe(
        existingId: String?,
        draft: RecipeDraft,
        analysis: RecipeAnalysis,
        description: String? = null,
        dietTags: Set<DietPreference> = emptySet(),
        now: Long = System.currentTimeMillis(),
    ): RecipeModel {
        val id = existingId ?: "recipe_${Ids.newId()}"
        val createdAt = existingId?.let { recipeDao.recipe(it)?.createdAt } ?: now
        val model = RecipeModel(
            id = id,
            name = draft.name.trim(),
            description = description,
            servings = analysis.servings,
            rawTotalGrams = analysis.rawTotalGrams,
            cookedYieldGrams = analysis.cookedYieldGrams,
            servingGrams = analysis.servingGrams,
            perServing = analysis.perServingNutrients,
            prepMinutes = 0,
            dietTags = dietTags,
            planTags = emptySet(),
            allergens = emptySet(),
            mealSlots = setOf(MealSlot.LUNCH, MealSlot.DINNER),
            isUserCreated = true,
            createdAt = createdAt,
            updatedAt = now,
        )
        val ingredients = draft.ingredients.mapIndexed { index, input ->
            com.voidstack.fitness.database.mapper.RecipeIngredientModel(
                id = "ri_${Ids.newId()}",
                recipeId = id,
                foodId = null,
                name = input.name,
                amount = input.amount,
                unit = input.unit,
                gramsResolved = input.gramsResolved,
                notes = null,
                position = index,
                isOptional = input.isOptional,
                aisle = input.aisle,
            )
        }
        recipeDao.replaceRecipeBundle(
            recipe = RecipeMapper.toEntity(model),
            ingredients = ingredients.map(RecipeMapper::ingredientToEntity),
        )
        return model
    }

    suspend fun deleteRecipe(id: String) {
        recipeDao.deleteRecipe(id)
    }

    // -------------------------------------------------------- saved meals

    fun observeSavedMeals(): Flow<List<SavedMealModel>> =
        recipeDao.observeSavedMeals().map { rows -> rows.map(SavedMealMapper::toModel) }

    suspend fun savedMeal(id: String): SavedMealBundle? {
        val meal = recipeDao.savedMeal(id) ?: return null
        return SavedMealBundle(
            meal = SavedMealMapper.toModel(meal),
            items = recipeDao.savedMealItems(id).map(SavedMealMapper::itemToModel),
        )
    }

    /**
     * Captures a diary meal as a reusable saved meal.
     *
     * Items keep their *snapshotted* nutrients rather than re-reading the food
     * row: the saved meal should reproduce what the user actually ate, not what
     * the database believes that food is today.
     */
    suspend fun saveMealFromEntries(
        name: String,
        entries: List<DiaryEntryModel>,
        description: String? = null,
        now: Long = System.currentTimeMillis(),
    ): SavedMealModel? {
        if (entries.isEmpty()) return null
        val id = "meal_${Ids.newId()}"
        val total = entries.fold(Nutrients.EMPTY) { acc, e -> acc + e.nutrients }
        val totalGrams = entries.sumOf { it.grams }
        val meal = SavedMealModel(
            id = id,
            name = name.trim().ifBlank { "Saved meal" },
            description = description,
            totalGrams = totalGrams,
            itemCount = entries.size,
            nutrients = total,
            createdAt = now,
            updatedAt = now,
        )
        val items = entries.mapIndexed { index, entry ->
            SavedMealItemModel(
                id = "smi_${Ids.newId()}",
                savedMealId = id,
                foodId = entry.foodId,
                foodName = entry.foodName,
                quantity = entry.quantity,
                unit = entry.unit,
                grams = entry.grams,
                position = index,
                nutrients = entry.nutrients,
            )
        }
        recipeDao.replaceSavedMealBundle(
            meal = SavedMealMapper.toEntity(meal),
            items = items.map(SavedMealMapper::itemToEntity),
        )
        return meal
    }

    suspend fun deleteSavedMeal(id: String) {
        recipeDao.deleteSavedMeal(id)
    }

    /** Decomposes a saved meal's per-100g view so the diary can log portions. */
    companion object {

        /**
         * Converts a recipe's per-serving nutrients into a [FoodModel] that the
         * diary can log like any other food. The synthetic id is deterministic so
         * repeated logging of the same recipe does not fragment history.
         */
        fun recipeAsFood(bundle: RecipeBundle): FoodModel = FoodModel(
            id = bundle.recipe.id,
            name = bundle.recipe.name,
            nameNormalized = FoodMapper.normalizeName(bundle.recipe.name),
            brand = null,
            barcode = null,
            description = bundle.recipe.description,
            servingGrams = bundle.recipe.servingGrams.takeIf { it > 0 } ?: 100.0,
            servingDescription = "1 serving",
            gramsPerCount = bundle.recipe.servingGrams.takeIf { it > 0 },
            per100g = if (bundle.recipe.servingGrams > 0) {
                bundle.recipe.perServing.per100Grams(bundle.recipe.servingGrams)
            } else {
                bundle.recipe.perServing
            },
            source = FoodSource.RECIPE,
            isVerified = false,
            isUserCreated = true,
            popularity = 0,
            category = null,
            aisle = null,
            dietTags = bundle.recipe.dietTags.map { it.name },
            allergens = bundle.recipe.allergens.toList(),
            createdAt = bundle.recipe.createdAt,
            updatedAt = bundle.recipe.updatedAt,
            remoteRevision = null,
        )

        /** Same, for a saved meal bundle. */
        fun savedMealAsFood(bundle: SavedMealBundle): FoodModel {
            val grams = bundle.meal.totalGrams.takeIf { it > 0 } ?: 100.0
            return FoodModel(
                id = bundle.meal.id,
                name = bundle.meal.name,
                nameNormalized = FoodMapper.normalizeName(bundle.meal.name),
                brand = null,
                barcode = null,
                description = bundle.meal.description,
                servingGrams = grams,
                servingDescription = "1 meal (${grams.toInt()} g)",
                gramsPerCount = grams,
                per100g = if (grams > 0) bundle.meal.nutrients.per100Grams(grams)
                else bundle.meal.nutrients,
                source = FoodSource.SAVED_MEAL,
                isVerified = false,
                isUserCreated = true,
                popularity = 0,
                category = null,
                aisle = null,
                dietTags = emptyList(),
                allergens = emptyList(),
                createdAt = bundle.meal.createdAt,
                updatedAt = bundle.meal.updatedAt,
                remoteRevision = null,
            )
        }

        /** Analysis helper so the UI and the repository agree on the maths. */
        fun analyze(draft: RecipeDraft): RecipeAnalysis = RecipeCalculator.analyze(draft)

        /** Natural default unit for an ingredient line. */
        fun defaultUnit(): FoodUnit = FoodUnit.GRAM
    }
}
