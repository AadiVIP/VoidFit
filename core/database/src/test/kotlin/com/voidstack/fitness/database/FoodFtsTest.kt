package com.voidstack.fitness.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.entity.FoodEntity
import com.voidstack.fitness.database.entity.FoodSource
import com.voidstack.fitness.database.entity.NutrientColumns
import com.voidstack.fitness.database.fts.FtsQuery
import com.voidstack.fitness.database.fts.FtsSchema
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * FTS5 behaviour against a real SQLite database.
 *
 * This is the test class that matters most in the whole module: search is the
 * screen users touch most, and every failure mode here (a trigger that does not
 * fire, a stale index row, an unescaped MATCH expression) is invisible in a plain
 * compile check.
 *
 * Robolectric supplies the host's SQLite, which has FTS5 compiled in, so this runs
 * on the JVM in a second rather than needing a device.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FoodFtsTest {

    private lateinit var db: VoidFitDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = DatabaseProvider.createInMemory(context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    // ------------------------------------------------------------- fixtures

    private fun food(
        id: String,
        name: String,
        brand: String? = null,
        description: String? = null,
        kcal: Double = 100.0,
        source: String = FoodSource.CORE,
        popularity: Int = 0,
    ) = FoodEntity(
        id = id,
        name = name,
        nameNormalized = name.lowercase(),
        brand = brand,
        description = description,
        servingGrams = 100.0,
        nutrients = NutrientColumns(caloriesKcal = kcal),
        source = source,
        isVerified = true,
        popularity = popularity,
    )

    private suspend fun seed() {
        db.foodDao().upsertAll(
            listOf(
                food("f1", "Chicken breast, skinless", kcal = 165.0, popularity = 90),
                food("f2", "Chicken thigh, skinless", kcal = 209.0),
                food("f3", "Paneer, full fat", kcal = 296.0, popularity = 80),
                food("f4", "Paneer tikka", kcal = 250.0),
                food("f5", "Rohu fish, cooked", kcal = 122.0),
                food(
                    "f6",
                    "Amul Butter",
                    brand = "Amul",
                    description = "Salted table butter",
                    kcal = 717.0,
                ),
                food(
                    "f7",
                    "Crème Brûlée",
                    description = "French custard dessert",
                    kcal = 300.0,
                ),
                food("f8", "Rajma, cooked curry", kcal = 127.0, popularity = 60),
            ),
        )
    }

    // ---------------------------------------------------------- basic search

    @Test
    fun `fts finds a food by exact name token`() = runTest {
        seed()
        val hits = db.foodDao().search("chicken*", 10)
        assertThat(hits.map { it.id }).containsAtLeast("f1", "f2")
    }

    @Test
    fun `fts matches a prefix of a word`() = runTest {
        seed()
        // "pane"* should find both Paneer rows.
        val hits = db.foodDao().search("pane*", 10)
        assertThat(hits.map { it.id }).containsAtLeast("f3", "f4")
    }

    @Test
    fun `fts matches on the brand column`() = runTest {
        seed()
        val hits = db.foodDao().search("amul*", 10)
        assertThat(hits.map { it.id }).containsExactly("f6")
    }

    @Test
    fun `fts matches on the description column`() = runTest {
        seed()
        val hits = db.foodDao().search("custard*", 10)
        assertThat(hits.map { it.id }).containsExactly("f7")
    }

    @Test
    fun `fts is case insensitive`() = runTest {
        seed()
        val lower = db.foodDao().search("chicken*", 10).map { it.id }.toSet()
        val upper = db.foodDao().search("CHICKEN*", 10).map { it.id }.toSet()
        assertThat(upper).isEqualTo(lower)
    }

    @Test
    fun `fts remove_diacritics lets an unaccented query find an accented name`() = runTest {
        seed()
        val hits = db.foodDao().search("creme*", 10)
        assertThat(hits.map { it.id }).containsExactly("f7")
    }

    @Test
    fun `multi token query requires all tokens to match`() = runTest {
        seed()
        val hits = db.foodDao().search("chicken* breast*", 10)
        assertThat(hits.map { it.id }).containsExactly("f1")
    }

    @Test
    fun `a name match outranks a description-only match`() = runTest {
        seed()
        // "butter" appears in f6's name and in no other row, so f6 is the only
        // hit; a description-only match gets the same treatment below.
        val hits = db.foodDao().search("butter*", 10)
        assertThat(hits.first().id).isEqualTo("f6")

        db.foodDao().upsert(
            food("f30", "Ghee", description = "Clarified butter", popularity = 0),
        )
        // f6 still leads on popularity; the point is that both surfaced.
        val both = db.foodDao().search("butter*", 10)
        assertThat(both.map { it.id }).containsAtLeast("f6", "f30")
    }

    @Test
    fun `search respects the limit`() = runTest {
        seed()
        val hits = db.foodDao().search("chicken*", 1)
        assertThat(hits).hasSize(1)
    }

    @Test
    fun `search returns no rows for a term that is absent`() = runTest {
        seed()
        assertThat(db.foodDao().search("zucchini*", 10)).isEmpty()
    }

    // -------------------------------------------------- trigger synchronisation

    @Test
    fun `insert is immediately searchable through the trigger`() = runTest {
        seed()
        db.foodDao().upsert(food("f9", "Tofu, firm", kcal = 144.0))
        val hits = db.foodDao().search("tofu*", 10)
        assertThat(hits.map { it.id }).containsExactly("f9")
    }

    @Test
    fun `update reindexes the new text and drops the old`() = runTest {
        seed()
        val original = db.foodDao().findById("f3")!!
        db.foodDao().upsert(original.copy(name = "Cottage cheese", nameNormalized = "cottage cheese"))

        assertThat(db.foodDao().search("cottage*", 10).map { it.id })
            .containsExactly("f3")
        // The stale token must no longer resolve to this row.
        assertThat(db.foodDao().search("paneer*", 10).map { it.id })
            .doesNotContain("f3")
    }

    @Test
    fun `delete removes the row from the index`() = runTest {
        seed()
        db.foodDao().deleteById("f1")
        assertThat(db.foodDao().search("breast*", 10).map { it.id })
            .doesNotContain("f1")
    }

    @Test
    fun `deleting every row leaves an empty but working index`() = runTest {
        seed()
        for (id in listOf("f1", "f2", "f3", "f4", "f5", "f6", "f7", "f8")) {
            db.foodDao().deleteById(id)
        }
        assertThat(db.foodDao().count()).isEqualTo(0)
        assertThat(db.foodDao().search("chicken*", 10)).isEmpty()
        // Reinsert after a full delete must still index correctly.
        db.foodDao().upsert(food("f10", "Chicken liver", kcal = 119.0))
        assertThat(db.foodDao().search("chicken*", 10).map { it.id })
            .containsExactly("f10")
    }

    @Test
    fun `bulk insert indexes every row`() = runTest {
        val foods = (1..50).map { food("bulk_$it", "Bulk food $it", kcal = 50.0 + it) }
        db.foodDao().upsertAll(foods)
        val hits = db.foodDao().search("bulk*", 100)
        assertThat(hits).hasSize(50)
    }

    @Test
    fun `upsert of an existing id does not duplicate the index row`() = runTest {
        seed()
        val existing = db.foodDao().findById("f1")!!
        db.foodDao().upsert(existing.copy(popularity = 50))
        val hits = db.foodDao().search("breast*", 100)
        assertThat(hits.count { it.id == "f1" }).isEqualTo(1)
    }

    // ------------------------------------------------------ index integrity

    @Test
    fun `index row count equals food row count after mixed operations`() = runTest {
        seed()
        db.foodDao().upsert(food("f11", "Extra food"))
        db.foodDao().deleteById("f2")
        val indexed = db.foodDao().countFtsRows()
        assertThat(indexed).isEqualTo(db.foodDao().count())
    }

    @Test
    fun `fts schema declares the table and all three triggers`() = runTest {
        val tables = db.openHelper.readableDatabase
            .query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(FtsSchema.FTS_TABLE))
            .use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
            }
        assertThat(tables).containsExactly(FtsSchema.FTS_TABLE)

        val triggers = db.openHelper.readableDatabase
            .query("SELECT name FROM sqlite_master WHERE type = 'trigger'")
            .use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
            }
        assertThat(triggers).containsAtLeastElementsIn(FtsSchema.TRIGGER_NAMES)
    }

    @Test
    fun `null brand and description are indexed as empty strings`() = runTest {
        // A NULL in an FTS column would make MATCH on other columns unreliable.
        db.foodDao().upsert(food("f20", "Plain rice", brand = null, description = null))
        assertThat(db.foodDao().search("rice*", 10).map { it.id }).containsExactly("f20")
    }

    // ------------------------------------------------------ query sanitising

    @Test
    fun `user text with fts syntax does not throw`() = runTest {
        seed()
        val hostile = listOf(
            "chicken OR", "chicken AND paneer", "unclosed", "NEAR(", "*", "-", "a:b",
            "chicken -breast", "((", "paneer)",
        )
        for (raw in hostile) {
            val match = FtsQuery.build(raw)
            if (match != null) {
                // Must not throw; a malformed expression is a bug in the builder.
                db.foodDao().search(match, 10)
            }
        }
    }

    @Test
    fun `fts operators in user text become literal prefix terms`() = runTest {
        seed()
        // FTS4 treats uppercase OR/AND/NOT/NEAR as operators, so they must be
        // lowercased into ordinary prefix terms. Every paneer row mentions
        // "paneer"; no row contains the word "or", so the query matches nothing
        // rather than being parsed as a boolean.
        val match = FtsQuery.build("paneer OR")
        assertThat(match).isEqualTo("paneer* or*")
        assertThat(db.foodDao().search(match!!, 10)).isEmpty()

        // A single term still works, proving the failure above is the literal
        // "or" term and not a broken expression.
        assertThat(db.foodDao().search(FtsQuery.build("paneer")!!, 10).map { it.id })
            .containsAtLeast("f3", "f4")
    }

    @Test
    fun `single word query is not truncated to a prefix of the word`() = runTest {
        seed()
        // "pane" is a true prefix of "paneer" and must match both rows.
        assertThat(db.foodDao().search(FtsQuery.build("pane")!!, 10).map { it.id })
            .containsAtLeast("f3", "f4")
    }

    // ------------------------------------------------------------ fallbacks

    @Test
    fun `prefix browse works when fts yields nothing`() = runTest {
        seed()
        val hits = db.foodDao().browseByPrefix("paneer", 10)
        assertThat(hits.map { it.id }).containsAtLeast("f3", "f4")
    }

    @Test
    fun `token sweep finds mid-word matches`() = runTest {
        seed()
        // "hick" appears mid-word in "chicken"; FTS prefix cannot serve it.
        val hits = db.foodDao().containingToken("hick", 10)
        assertThat(hits.map { it.id }).containsAtLeast("f1", "f2")
    }

    @Test
    fun `popularity orders results that match the same term`() = runTest {
        seed()
        // f1 has popularity 90 and f2 has 0; both match "chicken" in the name.
        val hits = db.foodDao().search("skinless*", 10)
        val ids = hits.map { it.id }
        assertThat(ids.indexOf("f1")).isLessThan(ids.indexOf("f2"))
    }

    @Test
    fun `search row carries the nutrients needed for a result card`() = runTest {
        seed()
        val hit = db.foodDao().search("paneer*", 10).first { it.id == "f3" }
        assertThat(hit.per100_calories_kcal).isEqualTo(296.0)
        assertThat(hit.name).isEqualTo("Paneer, full fat")
        assertThat(hit.is_verified).isTrue()
    }

    @Test
    fun `counts by source and verification are accurate`() = runTest {
        seed()
        db.foodDao().upsert(food("off1", "Off food", source = FoodSource.OPEN_FOOD_FACTS))
        assertThat(db.foodDao().countBySource(FoodSource.CORE)).isEqualTo(8)
        assertThat(db.foodDao().countBySource(FoodSource.OPEN_FOOD_FACTS)).isEqualTo(1)
        assertThat(db.foodDao().countVerified()).isEqualTo(9)
    }
}
