package com.voidstack.fitness.testing

import com.voidstack.fitness.database.dao.SyncMetadataDao
import com.voidstack.fitness.database.entity.SyncMetadataEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** In-memory [SyncMetadataDao] for ViewModel tests. */
class FakeSyncMetadataDao : SyncMetadataDao {

    private val state = MutableStateFlow<Map<String, SyncMetadataEntity>>(emptyMap())

    override suspend fun upsert(entry: SyncMetadataEntity) {
        state.update { it + (entry.key to entry) }
    }

    override suspend fun upsertAll(entries: List<SyncMetadataEntity>) {
        state.update { current -> current + entries.associateBy { it.key } }
    }

    override suspend fun value(key: String): String? = state.value[key]?.value

    override fun observeValue(key: String): Flow<String?> =
        state.map { it[key]?.value }

    override suspend fun all(): List<SyncMetadataEntity> = state.value.values.toList()

    override fun observeAll(): Flow<List<SyncMetadataEntity>> =
        state.map { it.values.toList() }

    override suspend fun delete(key: String) {
        state.update { it - key }
    }
}
