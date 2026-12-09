package com.voidstack.fitness.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.voidstack.fitness.database.entity.DiaryEntryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DiaryDao {

    @Upsert
    suspend fun upsert(entry: DiaryEntryEntity)

    @Upsert
    suspend fun upsertAll(entries: List<DiaryEntryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entries: List<DiaryEntryEntity>)

    @Query("DELETE FROM diary_entries WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM diary_entries WHERE entry_date = :epochDay")
    suspend fun deleteForDay(epochDay: Long)

    @Query("DELETE FROM diary_entries WHERE entry_date = :epochDay AND meal = :meal")
    suspend fun deleteForMeal(epochDay: Long, meal: String)

    @Query("SELECT * FROM diary_entries WHERE id = :id")
    suspend fun findById(id: String): DiaryEntryEntity?

    @Query(
        """
        SELECT * FROM diary_entries
        WHERE entry_date = :epochDay
        ORDER BY meal_position ASC, timestamp ASC, created_at ASC
        """,
    )
    suspend fun entriesForDay(epochDay: Long): List<DiaryEntryEntity>

    @Query(
        """
        SELECT * FROM diary_entries
        WHERE entry_date = :epochDay
        ORDER BY meal_position ASC, timestamp ASC, created_at ASC
        """,
    )
    fun observeEntriesForDay(epochDay: Long): Flow<List<DiaryEntryEntity>>

    @Query(
        """
        SELECT * FROM diary_entries
        WHERE entry_date BETWEEN :fromDay AND :toDay
        ORDER BY entry_date ASC, meal_position ASC, timestamp ASC
        """,
    )
    suspend fun entriesBetween(fromDay: Long, toDay: Long): List<DiaryEntryEntity>

    @Query(
        """
        SELECT * FROM diary_entries
        WHERE entry_date BETWEEN :fromDay AND :toDay
        ORDER BY entry_date ASC, meal_position ASC, timestamp ASC
        """,
    )
    fun observeEntriesBetween(fromDay: Long, toDay: Long): Flow<List<DiaryEntryEntity>>

    @Query("SELECT DISTINCT entry_date FROM diary_entries ORDER BY entry_date DESC")
    suspend fun daysWithEntries(): List<Long>

    /** Live version of [daysWithEntries], used by the streak badge. */
    @Query("SELECT DISTINCT entry_date FROM diary_entries ORDER BY entry_date DESC")
    fun observeDaysWithEntries(): Flow<List<Long>>

    @Query("SELECT COUNT(*) FROM diary_entries WHERE entry_date = :epochDay")
    suspend fun countFor(epochDay: Long): Int

    /** Sum of calories logged on a day — used by streak and adherence maths. */
    @Query("SELECT COALESCE(SUM(calories_kcal), 0.0) FROM diary_entries WHERE entry_date = :epochDay")
    suspend fun totalCaloriesFor(epochDay: Long): Double

    @Query("SELECT DISTINCT food_id FROM diary_entries WHERE food_id IS NOT NULL")
    suspend fun distinctFoodIds(): List<String>

    /**
     * Copies every entry of [fromDay] to [toDay], generating fresh ids.
     * Runs in one transaction so a partial copy can never exist.
     */
    @Transaction
    suspend fun copyDay(fromDay: Long, toDay: Long, newIds: (DiaryEntryEntity) -> String) {
        val source = entriesForDay(fromDay)
        if (source.isEmpty()) return
        val now = System.currentTimeMillis()
        insertAll(
            source.map { entry ->
                entry.copy(
                    id = newIds(entry),
                    entryDate = toDay,
                    createdAt = now,
                    updatedAt = now,
                    clientRecordId = null,
                )
            },
        )
    }

    /** Copies one meal section to a target day. */
    @Transaction
    suspend fun copyMeal(
        fromDay: Long,
        toDay: Long,
        meal: String,
        newIds: (DiaryEntryEntity) -> String,
    ) {
        val source = entriesForDay(fromDay).filter { it.meal == meal }
        if (source.isEmpty()) return
        val now = System.currentTimeMillis()
        insertAll(
            source.map { entry ->
                entry.copy(
                    id = newIds(entry),
                    entryDate = toDay,
                    createdAt = now,
                    updatedAt = now,
                    clientRecordId = null,
                )
            },
        )
    }
}
