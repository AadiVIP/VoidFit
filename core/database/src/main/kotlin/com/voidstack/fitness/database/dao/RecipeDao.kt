package com.voidstack.fitness.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.voidstack.fitness.database.entity.GroceryItemEntity
import com.voidstack.fitness.database.entity.MealPlanEntity
import com.voidstack.fitness.database.entity.RecipeEntity
import com.voidstack.fitness.database.entity.RecipeIngredientEntity
import com.voidstack.fitness.database.entity.SavedMealEntity
import com.voidstack.fitness.database.entity.SavedMealItemEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface RecipeDao {

    // -------------------------------------------------------------- recipes

    @Upsert
    suspend fun upsertRecipe(recipe: RecipeEntity)

    @Upsert
    suspend fun upsertIngredients(ingredients: List<RecipeIngredientEntity>)

    @Query("SELECT * FROM recipes WHERE id = :id")
    suspend fun recipe(id: String): RecipeEntity?

    @Query("SELECT * FROM recipe_ingredients WHERE recipe_id = :recipeId ORDER BY position ASC")
    suspend fun ingredients(recipeId: String): List<RecipeIngredientEntity>

    @Query(
        """
        SELECT * FROM recipes
        WHERE name_normalized LIKE '%' || :token || '%'
        ORDER BY name ASC
        LIMIT :limit
        """,
    )
    suspend fun searchRecipes(token: String, limit: Int = 50): List<RecipeEntity>

    @Query("SELECT * FROM recipes ORDER BY updated_at DESC, name ASC")
    fun observeRecipes(): Flow<List<RecipeEntity>>

    @Query("SELECT * FROM recipes ORDER BY updated_at DESC, name ASC")
    suspend fun allRecipes(): List<RecipeEntity>

    @Query("SELECT COUNT(*) FROM recipes")
    suspend fun recipeCount(): Int

    @Query("DELETE FROM recipes WHERE id = :id")
    suspend fun deleteRecipe(id: String)

    /** Replaces a recipe and its ingredient list atomically. */
    @Transaction
    suspend fun replaceRecipeBundle(
        recipe: RecipeEntity,
        ingredients: List<RecipeIngredientEntity>,
    ) {
        upsertRecipe(recipe)
        deleteIngredientsFor(recipe.id)
        if (ingredients.isNotEmpty()) upsertIngredients(ingredients)
    }

    @Query("DELETE FROM recipe_ingredients WHERE recipe_id = :recipeId")
    suspend fun deleteIngredientsFor(recipeId: String)

    @Query("SELECT * FROM recipe_ingredients ORDER BY recipe_id ASC, position ASC")
    suspend fun allRecipeIngredients(): List<RecipeIngredientEntity>

    // ---------------------------------------------------------- saved meals

    @Upsert
    suspend fun upsertSavedMeal(meal: SavedMealEntity)

    @Upsert
    suspend fun upsertSavedMealItems(items: List<SavedMealItemEntity>)

    @Query("SELECT * FROM saved_meals ORDER BY updated_at DESC, name ASC")
    fun observeSavedMeals(): Flow<List<SavedMealEntity>>

    @Query("SELECT * FROM saved_meals ORDER BY updated_at DESC, name ASC")
    suspend fun allSavedMeals(): List<SavedMealEntity>

    @Query("SELECT * FROM saved_meals WHERE id = :id")
    suspend fun savedMeal(id: String): SavedMealEntity?

    @Query("SELECT * FROM saved_meal_items WHERE saved_meal_id = :savedMealId ORDER BY position ASC")
    suspend fun savedMealItems(savedMealId: String): List<SavedMealItemEntity>

    @Query("DELETE FROM saved_meals WHERE id = :id")
    suspend fun deleteSavedMeal(id: String)

    @Query("SELECT COUNT(*) FROM saved_meals")
    suspend fun savedMealCount(): Int

    @Transaction
    suspend fun replaceSavedMealBundle(
        meal: SavedMealEntity,
        items: List<SavedMealItemEntity>,
    ) {
        upsertSavedMeal(meal)
        deleteSavedMealItemsFor(meal.id)
        if (items.isNotEmpty()) upsertSavedMealItems(items)
    }

    @Query("DELETE FROM saved_meal_items WHERE saved_meal_id = :savedMealId")
    suspend fun deleteSavedMealItemsFor(savedMealId: String)

    @Query("SELECT * FROM saved_meal_items ORDER BY saved_meal_id ASC, position ASC")
    suspend fun allSavedMealItems(): List<SavedMealItemEntity>

    // ----------------------------------------------------------- meal plans

    @Upsert
    suspend fun upsertPlan(plan: MealPlanEntity)

    @Query("SELECT * FROM meal_plans ORDER BY created_at DESC")
    fun observePlans(): Flow<List<MealPlanEntity>>

    @Query("SELECT * FROM meal_plans ORDER BY created_at DESC")
    suspend fun allPlans(): List<MealPlanEntity>

    @Query("SELECT * FROM meal_plans WHERE id = :id")
    suspend fun plan(id: String): MealPlanEntity?

    @Query("SELECT * FROM meal_plans WHERE start_epoch_day = :epochDay ORDER BY created_at DESC LIMIT 1")
    fun observePlanForStart(epochDay: Long): Flow<MealPlanEntity?>

    @Query("SELECT * FROM meal_plans ORDER BY created_at DESC LIMIT 1")
    suspend fun latestPlan(): MealPlanEntity?

    @Query("DELETE FROM meal_plans WHERE id = :id")
    suspend fun deletePlan(id: String)

    // -------------------------------------------------------------- grocery

    @Upsert
    suspend fun upsertGroceryItems(items: List<GroceryItemEntity>)

    @Upsert
    suspend fun upsertGroceryItem(item: GroceryItemEntity)

    @Query("SELECT * FROM grocery_items ORDER BY position ASC, name ASC")
    fun observeGroceryItems(): Flow<List<GroceryItemEntity>>

    @Query("SELECT * FROM grocery_items WHERE plan_id = :planId ORDER BY position ASC, name ASC")
    suspend fun groceryForPlan(planId: String): List<GroceryItemEntity>

    @Query("SELECT * FROM grocery_items ORDER BY position ASC, name ASC")
    suspend fun allGroceryItems(): List<GroceryItemEntity>

    @Query("SELECT * FROM grocery_items WHERE id = :id")
    suspend fun groceryItem(id: String): GroceryItemEntity?

    @Query("DELETE FROM grocery_items WHERE plan_id IS NOT NULL")
    suspend fun clearGeneratedGrocery()

    @Query("UPDATE grocery_items SET is_checked = :checked WHERE id = :id")
    suspend fun setGroceryChecked(id: String, checked: Boolean)

    @Query("UPDATE grocery_items SET is_checked = 0")
    suspend fun uncheckAllGrocery()

    @Query("DELETE FROM grocery_items WHERE is_checked = 1")
    suspend fun deleteCheckedGrocery()

    @Query("DELETE FROM grocery_items")
    suspend fun clearGrocery()

    @Query("DELETE FROM grocery_items WHERE plan_id = :planId")
    suspend fun clearGroceryForPlan(planId: String)

    @Query("DELETE FROM grocery_items WHERE id = :id")
    suspend fun deleteGroceryItem(id: String)

    /** Replaces the grocery list for a plan in one transaction. */
    @Transaction
    suspend fun replaceGroceryForPlan(planId: String?, items: List<GroceryItemEntity>) {
        if (planId == null) clearGrocery() else clearGroceryForPlan(planId)
        if (items.isNotEmpty()) upsertGroceryItems(items)
    }

    // ------------------------------------------------------- bulk retrieval

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIngredientsIgnore(ingredients: List<RecipeIngredientEntity>): List<Long>
}
