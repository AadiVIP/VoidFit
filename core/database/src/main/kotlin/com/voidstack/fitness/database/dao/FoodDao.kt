package com.voidstack.fitness.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.SkipQueryVerification
import androidx.room.Update
import androidx.room.Upsert
import com.voidstack.fitness.database.entity.FoodEntity
import kotlinx.coroutines.flow.Flow

/**
 * A search hit joined back to its food row.
 *
 * Carries only the columns a result card renders, so a keystroke-driven search
 * never pulls the full 25-column nutrient payload for thirty rows.
 */
data class FoodSearchRow(
    val id: String,
    val name: String,
    val brand: String?,
    val barcode: String?,
    val serving_grams: Double,
    val grams_per_count: Double?,
    val per100_calories_kcal: Double,
    val per100_protein_g: Double,
    val per100_carbs_g: Double,
    val per100_fat_g: Double,
    val per100_fiber_g: Double,
    val is_verified: Boolean,
    val is_user_created: Boolean,
    val popularity: Int,
    val source: String,
)

@Dao
interface FoodDao {

    // ---------------------------------------------------------------- writes

    @Upsert
    suspend fun upsert(food: FoodEntity): Long

    @Upsert
    suspend fun upsertAll(foods: List<FoodEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreAll(foods: List<FoodEntity>): List<Long>

    @Update
    suspend fun update(food: FoodEntity)

    @Query("DELETE FROM foods WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM foods WHERE source = :source AND is_user_created = 0")
    suspend fun deleteBySource(source: String)

    // ---------------------------------------------------------------- reads

    @Query("SELECT * FROM foods WHERE id = :id")
    suspend fun findById(id: String): FoodEntity?

    @Query("SELECT * FROM foods WHERE id IN (:ids)")
    suspend fun findByIds(ids: List<String>): List<FoodEntity>

    @Query("SELECT * FROM foods WHERE barcode = :barcode LIMIT 1")
    suspend fun findByBarcode(barcode: String): FoodEntity?

    @Query("SELECT * FROM foods WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun findByName(name: String): FoodEntity?

    @Query("SELECT * FROM foods WHERE name_normalized = :normalized LIMIT 1")
    suspend fun findByNormalizedName(normalized: String): FoodEntity?

    @Query("SELECT COUNT(*) FROM foods")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM foods WHERE source = :source")
    suspend fun countBySource(source: String): Int

    @Query("SELECT COUNT(*) FROM foods WHERE is_verified = 1")
    suspend fun countVerified(): Int

    /** Row count of the FTS index; asserted against `foods` in tests. */
    @Query("SELECT COUNT(*) FROM foods_fts")
    @SkipQueryVerification
    suspend fun countFtsRows(): Int

    @Query("SELECT * FROM foods ORDER BY popularity DESC, name ASC LIMIT :limit")
    suspend fun topFoods(limit: Int): List<FoodEntity>

    @Query("SELECT * FROM foods ORDER BY popularity DESC, name ASC LIMIT :limit")
    fun observeTopFoods(limit: Int): Flow<List<FoodEntity>>

    @Query(
        """
        SELECT * FROM foods
        WHERE is_user_created = 1
        ORDER BY updated_at DESC
        LIMIT :limit
        """,
    )
    fun observeUserFoods(limit: Int = 200): Flow<List<FoodEntity>>

    /** Every custom food, unbounded, for a full backup export. */
    @Query("SELECT * FROM foods WHERE is_user_created = 1 ORDER BY updated_at DESC")
    suspend fun allUserFoods(): List<FoodEntity>

    /** Nudge a food's popularity after it is logged, bounded to 0..100. */
    @Query("UPDATE foods SET popularity = MIN(100, popularity + 1) WHERE id = :id")
    suspend fun incrementPopularity(id: String)

    /** Most recently touched foods from one source, for "recent scans" lists. */
    @Query(
        """
        SELECT * FROM foods
        WHERE source = :source
        ORDER BY updated_at DESC, name ASC
        LIMIT :limit
        """,
    )
    fun observeRecentBySource(source: String, limit: Int): Flow<List<FoodEntity>>

    @Query("UPDATE foods SET updated_at = :now WHERE id = :id")
    suspend fun touch(id: String, now: Long)

    // ---------------------------------------------------------------- search

    /**
     * Full-text search over the FTS4 index.
     *
     * FTS4 has no `bm25()` ranking function (that is FTS5-only, and Android ships
     * no FTS5). Ordering here is therefore a cheap, deterministic pre-filter —
     * popularity first, then the shortest name — which surfaces the food a user
     * most likely means among the candidates. Genuine relevance scoring happens
     * afterwards in `:core:domain`'s `FoodSearchRanker`, which is where fuzzy
     * matching, token overlap and source weighting live and are unit-tested.
     *
     * `@SkipQueryVerification` is required: `foods_fts` is a virtual table created
     * by raw DDL, so Room's compile-time verifier cannot resolve it and would
     * reject the query before it reaches SQLite. The SQL is exercised against a
     * real database by the FTS tests, which is stronger evidence than the
     * verifier would have provided.
     */
    @SkipQueryVerification
    @Query(
        """
        SELECT f.id, f.name, f.brand, f.barcode, f.serving_grams, f.grams_per_count,
               f.per100_calories_kcal, f.per100_protein_g, f.per100_carbs_g,
               f.per100_fat_g, f.per100_fiber_g,
               f.is_verified, f.is_user_created, f.popularity, f.source
        FROM foods_fts
        JOIN foods f ON f.rowid = foods_fts.rowid
        WHERE foods_fts MATCH :matchQuery
        ORDER BY f.popularity DESC, LENGTH(f.name) ASC, f.name ASC
        LIMIT :limit
        """,
    )
    suspend fun search(matchQuery: String, limit: Int): List<FoodSearchRow>

    @SkipQueryVerification
    @Query(
        """
        SELECT f.id, f.name, f.brand, f.barcode, f.serving_grams, f.grams_per_count,
               f.per100_calories_kcal, f.per100_protein_g, f.per100_carbs_g,
               f.per100_fat_g, f.per100_fiber_g,
               f.is_verified, f.is_user_created, f.popularity, f.source
        FROM foods_fts
        JOIN foods f ON f.rowid = foods_fts.rowid
        WHERE foods_fts MATCH :matchQuery
        ORDER BY f.popularity DESC, LENGTH(f.name) ASC, f.name ASC
        LIMIT :limit
        """,
    )
    fun searchFlow(matchQuery: String, limit: Int): Flow<List<FoodSearchRow>>

    /** Prefix browse used when the FTS expression yields nothing. */
    @Query(
        """
        SELECT * FROM foods
        WHERE name_normalized LIKE :prefix || '%'
        ORDER BY popularity DESC, LENGTH(name) ASC
        LIMIT :limit
        """,
    )
    suspend fun browseByPrefix(prefix: String, limit: Int): List<FoodEntity>

    /** Candidate pool for in-Kotlin fuzzy re-ranking of mid-word and typo queries. */
    @Query(
        """
        SELECT * FROM foods
        WHERE name_normalized LIKE '%' || :token || '%'
        ORDER BY popularity DESC
        LIMIT :limit
        """,
    )
    suspend fun containingToken(token: String, limit: Int): List<FoodEntity>

    // ---------------------------------------------------------------- paging

    @SkipQueryVerification
    @Query(
        """
        SELECT f.id, f.name, f.brand, f.barcode, f.serving_grams, f.grams_per_count,
               f.per100_calories_kcal, f.per100_protein_g, f.per100_carbs_g,
               f.per100_fat_g, f.per100_fiber_g,
               f.is_verified, f.is_user_created, f.popularity, f.source
        FROM foods_fts
        JOIN foods f ON f.rowid = foods_fts.rowid
        WHERE foods_fts MATCH :matchQuery
        ORDER BY f.popularity DESC, LENGTH(f.name) ASC, f.name ASC
        """,
    )
    suspend fun searchPaged(matchQuery: String): List<FoodSearchRow>
}
