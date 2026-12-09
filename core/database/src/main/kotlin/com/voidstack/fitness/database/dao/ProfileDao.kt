package com.voidstack.fitness.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.voidstack.fitness.database.entity.DayGoalOverrideEntity
import com.voidstack.fitness.database.entity.MealGoalTargetEntity
import com.voidstack.fitness.database.entity.UserProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileDao {

    @Upsert
    suspend fun upsert(profile: UserProfileEntity)

    /** The single profile row, or null before onboarding writes one. */
    @Query("SELECT * FROM user_profiles WHERE id = :id")
    suspend fun get(id: String = UserProfileEntity.PRIMARY_ID): UserProfileEntity?

    @Query("SELECT * FROM user_profiles WHERE id = :id")
    fun observe(id: String = UserProfileEntity.PRIMARY_ID): Flow<UserProfileEntity?>

    @Query("SELECT COUNT(*) FROM user_profiles")
    suspend fun count(): Int

    // ------------------------------------------------- day goal overrides

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDayOverride(override: DayGoalOverrideEntity)

    /**
     * Stores the override for its day, replacing any existing one.
     *
     * Room's `@Upsert` resolves primary-key collisions only. The real invariant
     * here is "one override per day", enforced by a unique index on `epoch_day`,
     * so an upsert with a fresh id would be silently dropped. Deleting the day's
     * row first inside a transaction makes the intended semantics explicit and
     * keeps the callers free of the unique-index subtlety.
     */
    @Transaction
    suspend fun upsertDayOverride(override: DayGoalOverrideEntity) {
        deleteDayOverride(override.epochDay)
        insertDayOverride(override)
    }

    @Query("SELECT * FROM day_goal_overrides WHERE epoch_day = :epochDay")
    suspend fun dayOverride(epochDay: Long): DayGoalOverrideEntity?

    @Query(
        """
        SELECT * FROM day_goal_overrides
        WHERE epoch_day BETWEEN :fromDay AND :toDay
        ORDER BY epoch_day ASC
        """,
    )
    suspend fun dayOverridesBetween(fromDay: Long, toDay: Long): List<DayGoalOverrideEntity>

    @Query("DELETE FROM day_goal_overrides WHERE epoch_day = :epochDay")
    suspend fun deleteDayOverride(epochDay: Long)

    // ------------------------------------------------- per-meal targets

    @Upsert
    suspend fun upsertMealTarget(target: MealGoalTargetEntity)

    @Upsert
    suspend fun upsertMealTargets(targets: List<MealGoalTargetEntity>)

    @Query("SELECT * FROM meal_goal_targets ORDER BY position ASC, meal_name ASC")
    suspend fun mealTargets(): List<MealGoalTargetEntity>

    @Query("SELECT * FROM meal_goal_targets ORDER BY position ASC, meal_name ASC")
    fun observeMealTargets(): Flow<List<MealGoalTargetEntity>>

    @Query("DELETE FROM meal_goal_targets WHERE meal_name = :mealName")
    suspend fun deleteMealTarget(mealName: String)

    @Query("DELETE FROM meal_goal_targets")
    suspend fun clearMealTargets()
}
