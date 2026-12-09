package com.voidstack.fitness.data.off

import com.voidstack.fitness.database.dao.FoodDao
import com.voidstack.fitness.database.entity.FoodEntity
import com.voidstack.fitness.database.entity.FoodSource
import com.voidstack.fitness.database.mapper.FoodMapper
import com.voidstack.fitness.database.mapper.FoodModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Open Food Facts with an aggressive local cache.
 *
 * The behaviour that matters to a user: once a product has been seen — scanned
 * or surfaced in a search — it works offline forever after. Every successful
 * network fetch is upserted into `foods` before it is returned, so a repeat scan
 * of the same barcode never touches the network.
 *
 * Cache policy:
 *
 *  - **Lookup order** is cache, then network. A hit in `foods` ends the call.
 *  - **Re-scans refresh** a cached row at most once per [REFRESH_INTERVAL_MS];
 *    otherwise the local row is returned immediately. This keeps the cache
 *    honest about corrections without hammering a volunteer-run API.
 *  - **Network failure is not an error.** The caller gets whatever the cache has,
 *    or null. The UI shows "not found" rather than a stack trace.
 */
class OffRepository(
    private val client: OpenFoodFactsClient,
    private val foodDao: FoodDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    /**
     * Looks up a barcode, preferring the local cache.
     *
     * @return the food, or null when neither the cache nor OFF knows it.
     */
    suspend fun lookupBarcode(barcode: String): FoodModel? {
        val cleaned = barcode.trim()
        if (cleaned.isEmpty()) return null

        val cached = foodDao.findByBarcode(cleaned)
        if (cached != null && isFresh(cached)) {
            return FoodMapper.toModel(cached)
        }

        val fetched = client.fetchProduct(cleaned) ?: return cached?.let(FoodMapper::toModel)
        val entity = OffMapper.toEntity(fetched, now = clock()) ?: return cached?.let(FoodMapper::toModel)
        // A cached *user-created* row with this barcode must not be clobbered.
        if (cached != null && cached.isUserCreated) return FoodMapper.toModel(cached)
        foodDao.upsert(entity)
        return FoodMapper.toModel(entity)
    }

    /**
     * Searches OFF and caches every result, so tapping one later works offline.
     *
     * Local results are deliberately *not* merged here: the caller's search layer
     * already queries the local FTS index and merges by id, which avoids
     * duplicate rows appearing twice in the same list.
     */
    suspend fun search(
        query: String,
        page: Int = 1,
        pageSize: Int = 20,
        countryTag: String? = "india",
    ): OffSearchPage {
        val result = client.search(query, page, pageSize, countryTag)
        if (result.products.isNotEmpty()) {
            cache(result.products)
        }
        return result
    }

    /** Upserts mapped products, skipping any that map to nothing usable. */
    private suspend fun cache(products: List<OffProduct>) {
        val now = clock()
        val entities = products
            .mapNotNull { OffMapper.toEntity(it, now) }
            .filterNot { isProtectedUserRow(it) }
        if (entities.isNotEmpty()) {
            foodDao.upsertAll(entities)
        }
    }

    /**
     * True when a user hand-created food carries this barcode, in which case the
     * remote row must never overwrite it. Checked per row rather than in bulk
     * because it is one indexed lookup and the list is short.
     */
    private suspend fun isProtectedUserRow(entity: FoodEntity): Boolean {
        if (entity.source != FoodSource.OPEN_FOOD_FACTS) return false
        val existing = foodDao.findById(entity.id) ?: return false
        return existing.isUserCreated
    }

    /** A cached OFF row is fresh enough to serve without a refetch. */
    private fun isFresh(entity: FoodEntity): Boolean {
        if (entity.source != FoodSource.OPEN_FOOD_FACTS) return true
        val age = clock() - entity.updatedAt
        return age in 0..REFRESH_INTERVAL_MS
    }

    /** Recently cached OFF products, most recently updated first. */
    fun observeRecentOffFoods(limit: Int = 50): Flow<List<FoodModel>> =
        foodDao.observeRecentBySource(FoodSource.OPEN_FOOD_FACTS, limit)
            .map { rows -> rows.map(FoodMapper::toModel) }

    companion object {
        /** One week. OFF data changes rarely, and the API is volunteer-run. */
        const val REFRESH_INTERVAL_MS = 7L * 24 * 60 * 60 * 1000
    }
}
