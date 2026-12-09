package com.voidstack.fitness.database.seed

import android.content.Context
import android.util.Log
import com.voidstack.fitness.database.dao.FoodDao
import com.voidstack.fitness.database.dao.SyncMetadataDao
import com.voidstack.fitness.database.entity.FoodEntity
import com.voidstack.fitness.database.entity.NutrientColumns
import com.voidstack.fitness.database.mapper.FoodMapper
import com.voidstack.fitness.database.mapper.joinTokens

/**
 * Loads the bundled food corpus into an empty `foods` table on first run.
 *
 * Kept deliberately dumb and idempotent:
 *
 *  - It only runs when the table is empty or the asset version is newer than
 *    what was last loaded, so a re-open of the app costs one `COUNT(*)` and one
 *    small keyed read.
 *  - It never overwrites a user-created food. If a seeded id collides with a
 *    user row (impossible with the `core_` prefix, but defensively checked) the
 *    user's row wins.
 *  - Insert is chunked so a 253-row bulk insert does not build a single
 *    oversized transaction on a low-end device.
 */
class SeedLoader(
    private val context: Context,
    private val foodDao: FoodDao,
    private val syncMetadataDao: SyncMetadataDao,
) {

    /**
     * Loads the corpus if needed. Returns the number of rows inserted, which is
     * 0 on every launch after the first.
     */
    suspend fun loadIfNeeded(): Int {
        val document = readAsset() ?: return 0
        if (document.foods.isEmpty()) return 0

        val alreadyLoaded = syncMetadataDao.value(SyncMetadataDao.KEY_ASSET_SEED_VERSION)
            ?.toIntOrNull()
        val tablePopulated = foodDao.count() > 0

        if (tablePopulated && alreadyLoaded != null && alreadyLoaded >= document.version) {
            return 0
        }

        // A populated table with no version marker means an older build seeded it
        // without stamping. Fill in the gaps rather than duplicating every row.
        val entities = document.foods.map(::toEntity)
        val inserted = insertInChunks(entities)

        syncMetadataDao.set(
            SyncMetadataDao.KEY_ASSET_SEED_VERSION,
            document.version.toString(),
        )
        return inserted
    }

    /**
     * `upsert` semantics via insert-ignore: a row that already exists (user edit,
     * or a second load of the same asset) is left untouched.
     */
    private suspend fun insertInChunks(entities: List<FoodEntity>): Int {
        var inserted = 0
        for (chunk in entities.chunked(CHUNK_SIZE)) {
            val results = foodDao.insertIgnoreAll(chunk)
            inserted += results.count { it != -1L }
        }
        return inserted
    }

    private fun readAsset(): SeedDocument? = try {
        val text = context.assets.open(ASSET_PATH).bufferedReader().use { it.readText() }
        SeedJson.format.decodeFromString<SeedDocument>(text)
    } catch (e: Exception) {
        // A missing or corrupt asset must not stop the app from starting; the
        // user can still create their own foods and use Open Food Facts.
        Log.e(TAG, "Could not read bundled food seed asset", e)
        null
    }

    /**
     * Maps a seed row straight onto an entity.
     *
     * `nameNormalized` goes through [FoodMapper.normalizeName] rather than
     * trusting the generator, because the normalizer is what search depends on
     * and the two must never disagree.
     */
    private fun toEntity(food: SeedFood): FoodEntity = FoodEntity(
        id = food.id,
        name = food.name,
        nameNormalized = FoodMapper.normalizeName(food.name),
        brand = food.brand,
        barcode = food.barcode?.takeIf { it.isNotBlank() },
        description = food.description,
        servingGrams = food.servingGrams.takeIf { it > 0.0 } ?: 100.0,
        servingDescription = food.servingDescription.ifBlank { "100 g" },
        gramsPerCount = food.gramsPerCount?.takeIf { it > 0.0 },
        nutrients = NutrientColumns(
            caloriesKcal = food.per100g.caloriesKcal,
            proteinG = food.per100g.proteinG,
            carbsG = food.per100g.carbsG,
            fatG = food.per100g.fatG,
            fiberG = food.per100g.fiberG,
            sugarG = food.per100g.sugarG,
            addedSugarG = food.per100g.addedSugarG,
            sugarAlcoholG = food.per100g.sugarAlcoholG,
            saturatedFatG = food.per100g.saturatedFatG,
            transFatG = food.per100g.transFatG,
            polyunsaturatedFatG = food.per100g.polyunsaturatedFatG,
            monounsaturatedFatG = food.per100g.monounsaturatedFatG,
            cholesterolMg = food.per100g.cholesterolMg,
            sodiumMg = food.per100g.sodiumMg,
            potassiumMg = food.per100g.potassiumMg,
            vitaminAMcg = food.per100g.vitaminAMcg,
            vitaminCMg = food.per100g.vitaminCMg,
            vitaminDMcg = food.per100g.vitaminDMcg,
            vitaminB12Mcg = food.per100g.vitaminB12Mcg,
            calciumMg = food.per100g.calciumMg,
            ironMg = food.per100g.ironMg,
            magnesiumMg = food.per100g.magnesiumMg,
            zincMg = food.per100g.zincMg,
            caffeineMg = food.per100g.caffeineMg,
            alcoholG = food.per100g.alcoholG,
        ),
        source = food.source,
        isVerified = food.isVerified,
        isUserCreated = food.isUserCreated,
        popularity = food.popularity.coerceIn(0, 100),
        category = food.category,
        aisle = food.aisle,
        // Canonical form matches FoodMapper.joinTokens, so a seeded row and a
        // mapped row with the same tags are byte-identical.
        dietTags = joinTokens(food.dietTags),
        allergens = joinTokens(food.allergens),
        createdAt = 0L,
        updatedAt = 0L,
        remoteRevision = null,
    )

    companion object {
        private const val TAG = "SeedLoader"
        const val ASSET_PATH = "seed/foods_seed.json"

        /**
         * 64 rows per statement keeps the parameter count under SQLite's default
         * binding limits while still being far cheaper than row-at-a-time.
         */
        private const val CHUNK_SIZE = 64
    }
}
