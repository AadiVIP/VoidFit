package com.voidstack.fitness.data.search

import com.voidstack.fitness.data.off.OffRepository
import com.voidstack.fitness.database.dao.FoodDao
import com.voidstack.fitness.database.dao.FoodSearchRow
import com.voidstack.fitness.database.fts.FtsQuery
import com.voidstack.fitness.database.mapper.FoodMapper
import com.voidstack.fitness.database.mapper.FoodModel
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.domain.search.FoodSearchRanker

/** Where a result came from, so the UI can badge it. */
enum class SearchOrigin { LOCAL, REMOTE }

/** One ranked search hit. */
data class FoodSearchResult(
    val food: FoodModel,
    val origin: SearchOrigin,
    val score: Double,
)

/**
 * Unified food search across the local index and Open Food Facts.
 *
 * Ordering of work matters for perceived speed: the local query runs first and
 * is returned immediately when it is good enough, and only then does a network
 * search get merged in. Running both eagerly would make every keystroke wait on a
 * round trip for foods the user already has on the device.
 *
 * Ranking is delegated to [FoodSearchRanker] in `:core:domain`, so relevance
 * behaviour is defined once in a pure, unit-tested module instead of being
 * reimplemented against FTS row order here.
 */
class FoodSearchRepository(
    private val foodDao: FoodDao,
    private val offRepository: OffRepository? = null,
) {

    /**
     * Searches local foods only — no network, so this is safe on every keystroke.
     *
     * Two strategies are combined:
     *
     *  1. FTS5 `MATCH` with BM25 column weights for normal queries.
     *  2. A token sweep when FTS returns nothing, which catches mid-word matches
     *     ("chick" → "Chicken breast") that a token-prefix index cannot serve.
     */
    suspend fun searchLocal(query: String, limit: Int = 30): List<FoodSearchResult> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val candidates = localCandidates(trimmed, limit)
        return rank(candidates, trimmed, limit)
    }

    /**
     * Runs a combined local + remote search.
     *
     * @param allowRemote false makes this exactly [searchLocal]; the UI passes
     *        false for offline or cache-only mode.
     */
    suspend fun search(
        query: String,
        limit: Int = 30,
        allowRemote: Boolean = true,
        countryTag: String? = "india",
    ): List<FoodSearchResult> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val localFoods = localCandidates(trimmed, limit)
        val localIds = localFoods.mapTo(HashSet()) { it.id }
        val localBarcodes = localFoods.mapNotNullTo(HashSet()) { it.barcode }

        // A healthy local result set means the user is already served; spending
        // their data on a network call would add latency for no benefit.
        val remoteSource = offRepository
        if (!allowRemote || remoteSource == null || localFoods.size >= REMOTE_SKIP_THRESHOLD) {
            return rank(localFoods, trimmed, limit)
        }

        // The repository caches every fetched product, so results are read back
        // through the same mapping path as local rows.
        val page = runCatching {
            remoteSource.search(trimmed, page = 1, pageSize = limit, countryTag = countryTag)
        }.getOrNull()

        val remoteFoods = mutableListOf<FoodModel>()
        page?.products?.forEach { product ->
            val code = product.code?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEach
            val cached = foodDao.findByBarcode(code) ?: return@forEach
            if (cached.id in localIds) return@forEach
            if (cached.barcode != null && cached.barcode in localBarcodes) return@forEach
            remoteFoods += FoodMapper.toModel(cached)
        }

        if (remoteFoods.isEmpty()) return rank(localFoods, trimmed, limit)

        val merged = rank(localFoods + remoteFoods, trimmed, limit)
        // Re-tag origin now that the merged set is ranked.
        return merged.map { hit ->
            if (hit.food.id in localIds) hit else hit.copy(origin = SearchOrigin.REMOTE)
        }
    }

    /** Candidate pool from FTS5, falling back to a token sweep. */
    private suspend fun localCandidates(query: String, limit: Int): List<FoodModel> {
        val match = FtsQuery.build(query)
        val ftsHits: List<FoodSearchRow> = if (match != null) {
            // A malformed expression must never take down search; the FTS query
            // builder quotes every token, but defensive handling costs nothing.
            runCatching { foodDao.search(match, limit) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        if (ftsHits.isNotEmpty()) return ftsHits.map(::fromSearchRow)

        val tokens = FtsQuery.tokenize(query)
        if (tokens.isEmpty()) return emptyList()
        return tokens.take(MAX_SWEEP_TOKENS)
            .flatMap { token -> foodDao.containingToken(token, limit) }
            .distinctBy { it.id }
            .map(FoodMapper::toModel)
    }

    /** Applies the domain ranker and attaches origin/score. */
    private fun rank(
        candidates: List<FoodModel>,
        query: String,
        limit: Int,
    ): List<FoodSearchResult> {
        if (candidates.isEmpty()) return emptyList()
        val byId = candidates.associateBy { it.id }
        return FoodSearchRanker.rank(
            query = query,
            candidates = candidates.map { it.toSearchCandidate() },
            limit = limit,
        ).mapNotNull { ranked ->
            byId[ranked.candidate.id]?.let { model ->
                FoodSearchResult(food = model, origin = SearchOrigin.LOCAL, score = ranked.score)
            }
        }
    }

    /**
     * Rebuilds a model from an FTS projection.
     *
     * The projection deliberately carries only the columns search needs; the
     * caller hydrates via [hydrate] when it needs the full nutrient payload.
     */
    private fun fromSearchRow(row: FoodSearchRow): FoodModel = FoodModel(
        id = row.id,
        name = row.name,
        nameNormalized = FoodMapper.normalizeName(row.name),
        brand = row.brand,
        barcode = row.barcode,
        description = null,
        servingGrams = row.serving_grams,
        servingDescription = "100 g",
        gramsPerCount = row.grams_per_count,
        per100g = Nutrients(
            caloriesKcal = row.per100_calories_kcal,
            proteinG = row.per100_protein_g,
            carbsG = row.per100_carbs_g,
            fatG = row.per100_fat_g,
            fiberG = row.per100_fiber_g,
        ),
        source = row.source,
        isVerified = row.is_verified,
        isUserCreated = row.is_user_created,
        popularity = row.popularity,
        category = null,
        aisle = null,
        dietTags = emptyList(),
        allergens = emptyList(),
        createdAt = 0L,
        updatedAt = 0L,
        remoteRevision = null,
    )

    /** Full model for a result the user actually selected. */
    suspend fun hydrate(id: String): FoodModel? =
        foodDao.findById(id)?.let(FoodMapper::toModel)

    companion object {
        /** At or above this many local hits, the remote search is skipped. */
        const val REMOTE_SKIP_THRESHOLD = 8

        /** More than three sweep terms turns into a table scan for no benefit. */
        private const val MAX_SWEEP_TOKENS = 3
    }
}
