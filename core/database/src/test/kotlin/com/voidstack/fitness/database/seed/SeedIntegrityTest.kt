package com.voidstack.fitness.database.seed

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.dao.SyncMetadataDao
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.database.entity.FoodSource
import com.voidstack.fitness.database.mapper.FoodMapper
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Integrity of the bundled corpus, asserted against the real shipped asset.
 *
 * These are not fixture tests: they read `assets/seed/foods_seed.json` exactly as
 * the app does at first launch. If a regeneration step drops rows, duplicates a
 * name, or produces nutrition that cannot be right, this fails before the asset
 * ever reaches a phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SeedIntegrityTest {

    private lateinit var context: Context
    private lateinit var db: VoidFitDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = DatabaseProvider.createInMemory(context)
    }

    @After
    fun tearDown() = db.close()

    private fun readDocument(): SeedDocument {
        val text = context.assets.open(SeedLoader.ASSET_PATH)
            .bufferedReader()
            .use { it.readText() }
        return SeedJson.format.decodeFromString(text)
    }

    @Test
    fun `asset parses and declares its own count correctly`() {
        val document = readDocument()
        assertThat(document.foods).isNotEmpty()
        assertThat(document.count).isEqualTo(document.foods.size)
        assertThat(document.version).isAtLeast(1)
    }

    @Test
    fun `corpus contains at least two hundred and fifty foods`() {
        assertThat(readDocument().foods.size).isAtLeast(250)
    }

    @Test
    fun `every food has a unique id`() {
        val ids = readDocument().foods.map { it.id }
        assertThat(ids).containsNoDuplicates()
    }

    @Test
    fun `every food has a unique case insensitive name`() {
        val names = readDocument().foods.map { it.name.trim().lowercase() }
        assertThat(names).containsNoDuplicates()
    }

    @Test
    fun `every id is prefixed with core_`() {
        // The prefix keeps seeded rows distinguishable from user and OFF rows, and
        // guarantees no collision with a generated uuid.
        val bad = readDocument().foods.filterNot { it.id.startsWith("core_") }
        assertThat(bad.map { it.id }).isEmpty()
    }

    @Test
    fun `every food has a non blank name and a usable serving weight`() {
        for (food in readDocument().foods) {
            assertThat(food.name.trim()).isNotEmpty()
            assertThat(food.servingGrams).isGreaterThan(0.0)
            assertThat(food.servingGrams).isAtMost(2000.0)
            assertThat(food.servingDescription.trim()).isNotEmpty()
        }
    }

    @Test
    fun `every food declares positive calories except allowed zero energy foods`() {
        val zero = readDocument().foods.filter { it.per100g.caloriesKcal <= 0.0 }
        // Salt is the only legitimate zero-energy entry: it is a seasoning with
        // no macronutrients, and excluding it keeps the Atwater check meaningful
        // for everything else.
        assertThat(zero.map { it.name }).containsExactly("Salt")
    }

    @Test
    fun `no nutrient is negative`() {
        for (food in readDocument().foods) {
            val n = food.per100g
            val fields = mapOf(
                "calories" to n.caloriesKcal,
                "protein" to n.proteinG,
                "carbs" to n.carbsG,
                "fat" to n.fatG,
                "fiber" to n.fiberG,
                "sugar" to n.sugarG,
                "satfat" to n.saturatedFatG,
                "sodium" to n.sodiumMg,
                "potassium" to n.potassiumMg,
            )
            for ((field, value) in fields) {
                assertThat(value).isAtLeast(0.0)
            }
        }
    }

    @Test
    fun `macronutrients never sum above one hundred grams`() {
        for (food in readDocument().foods) {
            val n = food.per100g
            val sum = n.proteinG + n.carbsG + n.fatG + n.alcoholG
            assertThat(sum).isAtMost(100.5)
        }
    }

    @Test
    fun `saturated fat never exceeds total fat`() {
        for (food in readDocument().foods) {
            assertThat(food.per100g.saturatedFatG)
                .isAtMost(food.per100g.fatG + 0.1)
        }
    }

    @Test
    fun `sugar never exceeds total carbohydrate`() {
        for (food in readDocument().foods) {
            assertThat(food.per100g.sugarG)
                .isAtMost(food.per100g.carbsG + 0.1)
        }
    }

    @Test
    fun `declared energy is consistent with the macronutrients`() {
        // Atwater with fibre at 2 kcal/g, allowing 25 percent for source rounding.
        for (food in readDocument().foods) {
            val n = food.per100g
            if (n.caloriesKcal <= 0.0) continue
            val implied = n.proteinG * 4.0 +
                (n.carbsG - n.fiberG).coerceAtLeast(0.0) * 4.0 +
                n.fiberG * 2.0 +
                n.fatG * 9.0 +
                n.alcoholG * 7.0
            val drift = kotlin.math.abs(n.caloriesKcal - implied)
            val allowed = maxOf(25.0, n.caloriesKcal * 0.25)
            assertThat(drift).isAtMost(allowed)
        }
    }

    @Test
    fun `indian staples are present`() {
        val names = readDocument().foods.map { it.name.lowercase() }.toSet()
        val required = listOf(
            "chapati", "phulka", "paratha", "basmati", "brown, raw", "toor dal",
            "rajma", "chole", "paneer", "curd", "ghee", "poha", "idli", "dosa",
            "sambar", "sattu", "besan", "oats", "egg", "chicken breast",
            "soy chunks", "tofu", "whey protein", "peanut butter", "almonds",
        )
        for (needle in required) {
            assertThat(names.any { it.contains(needle) }).isTrue()
        }
    }

    @Test
    fun `every category present in the corpus is a known category`() {
        val allowed = setOf(
            "Grains & Cereals", "Breads & Roti", "Pulses & Legumes", "Dairy & Eggs",
            "Meat & Poultry", "Fish & Seafood", "Soy & Plant Protein", "Vegetables",
            "Fruits", "Nuts & Seeds", "Fats & Oils", "Condiments & Spices",
            "Beverages", "Snacks", "Prepared Dishes", "Supplements",
        )
        for (food in readDocument().foods) {
            assertThat(food.category).isIn(allowed)
        }
    }

    @Test
    fun `countable foods declare grams per count`() {
        val document = readDocument()
        val eggs = document.foods.first { it.name.startsWith("Egg, whole") }
        assertThat(eggs.gramsPerCount).isEqualTo(50.0)
        val chapati = document.foods.first { it.name.startsWith("Chapati") }
        assertThat(chapati.gramsPerCount).isEqualTo(40.0)
    }

    @Test
    fun `all seeded foods are marked verified and core sourced`() {
        for (food in readDocument().foods) {
            assertThat(food.source).isEqualTo(FoodSource.CORE)
            assertThat(food.isVerified).isTrue()
            assertThat(food.isUserCreated).isFalse()
        }
    }

    // ------------------------------------------------------ loader behaviour

    @Test
    fun `loader inserts the whole corpus into an empty database`() = runTest {
        val loader = SeedLoader(context, db.foodDao(), db.syncMetadataDao())
        val inserted = loader.loadIfNeeded()
        assertThat(inserted).isAtLeast(250)
        assertThat(db.foodDao().count()).isEqualTo(inserted)
    }

    @Test
    fun `loader is idempotent across repeated launches`() = runTest {
        val loader = SeedLoader(context, db.foodDao(), db.syncMetadataDao())
        val first = loader.loadIfNeeded()
        val second = loader.loadIfNeeded()
        assertThat(first).isAtLeast(250)
        assertThat(second).isEqualTo(0)
        assertThat(db.foodDao().count()).isEqualTo(first)
    }

    @Test
    fun `loader stamps the asset version`() = runTest {
        SeedLoader(context, db.foodDao(), db.syncMetadataDao()).loadIfNeeded()
        val stamped = db.syncMetadataDao().value(SyncMetadataDaoKey)
        assertThat(stamped).isNotNull()
        assertThat(stamped!!.toInt()).isAtLeast(1)
    }

    @Test
    fun `seeded foods are immediately searchable`() = runTest {
        SeedLoader(context, db.foodDao(), db.syncMetadataDao()).loadIfNeeded()
        val hits = db.foodDao().search("\"paneer\"*", 10)
        assertThat(hits).isNotEmpty()
        val names = hits.map { it.name }
        assertThat(names.any { it.contains("Paneer", ignoreCase = true) }).isTrue()
    }

    @Test
    fun `seeded foods carry normalised names that search depends on`() = runTest {
        SeedLoader(context, db.foodDao(), db.syncMetadataDao()).loadIfNeeded()
        val paneer = db.foodDao().findByName("Paneer, full fat")
        assertThat(paneer).isNotNull()
        assertThat(paneer!!.nameNormalized).isEqualTo(FoodMapper.normalizeName(paneer.name))
        assertThat(paneer.nameNormalized).doesNotContain(",")
    }

    @Test
    fun `indian foods are searchable by their local name`() = runTest {
        SeedLoader(context, db.foodDao(), db.syncMetadataDao()).loadIfNeeded()
        for (term in listOf("idli", "rajma", "chole", "ghee", "poha", "sambar")) {
            val hits = db.foodDao().search("\"$term\"*", 10)
            assertThat(hits).isNotEmpty()
        }
    }

    private val SyncMetadataDaoKey get() = SyncMetadataDao.KEY_ASSET_SEED_VERSION
}
