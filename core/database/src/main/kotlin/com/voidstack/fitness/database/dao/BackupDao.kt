package com.voidstack.fitness.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction

/**
 * Bulk operations used only by full backup/restore.
 *
 * Restore runs inside a single `withTransaction` in `BackupRepository`, so a
 * malformed file can never leave the database half-wiped. Keeping the clears in
 * one DAO makes the exact scope of "replace" auditable: user-authored data is
 * cleared, while the bundled food corpus, progress photos and sync bookkeeping
 * are left alone.
 */
@Dao
interface BackupDao {

    @Query("DELETE FROM diary_entries")
    suspend fun clearDiary()

    @Query("DELETE FROM water_logs")
    suspend fun clearWater()

    @Query("DELETE FROM exercise_logs")
    suspend fun clearExercise()

    @Query("DELETE FROM weight_logs")
    suspend fun clearWeights()

    @Query("DELETE FROM body_measurements")
    suspend fun clearMeasurements()

    @Query("DELETE FROM fasting_sessions")
    suspend fun clearFasting()

    @Query("DELETE FROM foods WHERE is_user_created = 1")
    suspend fun clearCustomFoods()

    @Query("DELETE FROM recipe_ingredients")
    suspend fun clearRecipeIngredients()

    @Query("DELETE FROM recipes")
    suspend fun clearRecipes()

    @Query("DELETE FROM saved_meal_items")
    suspend fun clearSavedMealItems()

    @Query("DELETE FROM saved_meals")
    suspend fun clearSavedMeals()

    @Query("DELETE FROM grocery_items")
    suspend fun clearGrocery()

    @Query("DELETE FROM meal_plans")
    suspend fun clearPlans()

    /** Wipes every user-authored table in dependency order. */
    @Transaction
    suspend fun clearAllUserData() {
        clearDiary()
        clearWater()
        clearExercise()
        clearWeights()
        clearMeasurements()
        clearFasting()
        clearCustomFoods()
        clearRecipeIngredients()
        clearRecipes()
        clearSavedMealItems()
        clearSavedMeals()
        clearGrocery()
        clearPlans()
    }
}
