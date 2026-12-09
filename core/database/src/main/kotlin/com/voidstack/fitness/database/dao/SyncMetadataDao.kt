package com.voidstack.fitness.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.voidstack.fitness.database.entity.SyncMetadataEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncMetadataDao {

    @Upsert
    suspend fun upsert(entry: SyncMetadataEntity)

    @Upsert
    suspend fun upsertAll(entries: List<SyncMetadataEntity>)

    @Query("SELECT value FROM sync_metadata WHERE `key` = :key")
    suspend fun value(key: String): String?

    @Query("SELECT value FROM sync_metadata WHERE `key` = :key")
    fun observeValue(key: String): Flow<String?>

    @Query("SELECT * FROM sync_metadata")
    suspend fun all(): List<SyncMetadataEntity>

    @Query("SELECT * FROM sync_metadata")
    fun observeAll(): Flow<List<SyncMetadataEntity>>

    @Query("DELETE FROM sync_metadata WHERE `key` = :key")
    suspend fun delete(key: String)

    /** Convenience setter that stamps updated_at. */
    suspend fun set(key: String, value: String, now: Long = System.currentTimeMillis()) {
        upsert(SyncMetadataEntity(key = key, value = value, updatedAt = now))
    }

    companion object {
        /** Version of the bundled seed asset, compared on startup. */
        const val KEY_ASSET_SEED_VERSION = "asset_seed_version"
        /** Last successful Open Food Facts sync instant. */
        const val KEY_OFF_LAST_SYNC = "off_last_sync"
        /** Health Connect change token for incremental reads. */
        const val KEY_HEALTH_CHANGE_TOKEN = "health_connect_change_token"
        const val KEY_LAST_HEALTH_SYNC = "last_health_sync"
    }
}
