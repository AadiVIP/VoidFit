package com.voidstack.fitness.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.voidstack.fitness.database.entity.FastingSessionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FastingDao {

    @Upsert
    suspend fun upsert(session: FastingSessionEntity)

    /** The single open session, or null when not fasting. */
    @Query("SELECT * FROM fasting_sessions WHERE end_time IS NULL ORDER BY start_time DESC LIMIT 1")
    suspend fun activeSession(): FastingSessionEntity?

    @Query("SELECT * FROM fasting_sessions WHERE end_time IS NULL ORDER BY start_time DESC LIMIT 1")
    fun observeActiveSession(): Flow<FastingSessionEntity?>

    @Query("SELECT * FROM fasting_sessions ORDER BY start_time DESC LIMIT :limit")
    suspend fun recentSessions(limit: Int = 100): List<FastingSessionEntity>

    @Query("SELECT * FROM fasting_sessions ORDER BY start_time DESC")
    suspend fun allSessions(): List<FastingSessionEntity>

    @Query("SELECT * FROM fasting_sessions ORDER BY start_time DESC LIMIT :limit")
    fun observeRecentSessions(limit: Int = 100): Flow<List<FastingSessionEntity>>

    @Query(
        """
        SELECT * FROM fasting_sessions
        WHERE end_time IS NOT NULL
        ORDER BY start_time DESC
        LIMIT :limit
        """,
    )
    suspend fun completedSessions(limit: Int = 200): List<FastingSessionEntity>

    @Query("SELECT * FROM fasting_sessions WHERE id = :id")
    suspend fun findById(id: String): FastingSessionEntity?

    @Query("DELETE FROM fasting_sessions WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT COUNT(*) FROM fasting_sessions WHERE end_time IS NOT NULL")
    suspend fun completedCount(): Int
}
