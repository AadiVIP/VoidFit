package com.voidstack.fitness.database.mapper

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.entity.DiaryEntryEntity
import com.voidstack.fitness.database.entity.FoodEntity
import com.voidstack.fitness.database.entity.FoodSource
import com.voidstack.fitness.database.entity.NutrientColumns
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.domain.search.SearchCandidate
import kotlinx.datetime.LocalDate
import org.junit.Test

/**
 * Mapper contracts.
 *
 * These are the cheapest tests in the suite and the ones that catch the bugs that
 * would otherwise surface as "my calories are wrong after a restart": a field
 * dropped in one direction, a unit conversion applied twice, a normalized name
 * that stops matching what search expects.
 */
class MapperTest {

    private fun fullNutrients(): Nutrients = Nutrients(
        caloriesKcal = 250.0,
        proteinG = 12.5,
        carbsG = 30.25,
        fatG = 8.75,
        fiberG = 4.5,
        sugarG = 6.25,
        addedSugarG = 2.0,
        sugarAlcoholG = 1.0,
        saturatedFatG = 3.5,
        transFatG = 0.25,
        polyunsaturatedFatG = 2.0,
        monounsaturatedFatG = 3.0,
        cholesterolMg = 15.0,
        sodiumMg = 420.0,
        potassiumMg = 350.0,
        vitaminAMcg = 120.0,
        vitaminCMg = 18.0,
        vitaminDMcg = 2.5,
        vitaminB12Mcg = 1.2,
        calciumMg = 180.0,
        ironMg = 3.5,
        magnesiumMg = 60.0,
        zincMg = 2.25,
        caffeineMg = 40.0,
        alcoholG = 0.5,
    )

    // ------------------------------------------------------- nutrient columns

    @Test
    fun `nutrient columns round trip preserves every field`() {
        val original = fullNutrients()
        val restored = NutrientColumns.from(original).toDomain()
        assertThat(restored).isEqualTo(original)
    }

    @Test
    fun `nutrient columns default to zero not null`() {
        val empty = NutrientColumns.EMPTY.toDomain()
        assertThat(empty).isEqualTo(Nutrients.EMPTY)
        assertThat(empty.caloriesKcal).isEqualTo(0.0)
    }

    // ------------------------------------------------------------ food mapper

    private fun fullFood(): FoodModel = FoodModel(
        id = "core_test",
        name = "Paneer, full fat",
        nameNormalized = FoodMapper.normalizeName("Paneer, full fat"),
        brand = null,
        barcode = null,
        description = "Fresh Indian cheese",
        servingGrams = 50.0,
        servingDescription = "1 cube set (50 g)",
        gramsPerCount = 50.0,
        per100g = fullNutrients(),
        source = FoodSource.CORE,
        isVerified = true,
        isUserCreated = false,
        popularity = 84,
        category = "Dairy & Eggs",
        aisle = "Dairy",
        // Stored form is sorted; the mapper canonicalises on write.
        dietTags = listOf("HIGH_PROTEIN", "VEGETARIAN"),
        allergens = listOf("MILK"),
        createdAt = 1_700_000_000_000L,
        updatedAt = 1_700_000_100_000L,
        remoteRevision = "rev1",
    )

    @Test
    fun `food entity and model round trip`() {
        val model = fullFood()
        val restored = FoodMapper.toModel(FoodMapper.toEntity(model))
        assertThat(restored).isEqualTo(model)
    }

    @Test
    fun `food mapper recomputes normalized name from the display name`() {
        // A stale normalized name would make the food unsearchable, so the mapper
        // must never trust the caller's copy.
        val hostile = fullFood().copy(nameNormalized = "totally wrong")
        val entity = FoodMapper.toEntity(hostile)
        assertThat(entity.nameNormalized).isEqualTo("paneer full fat")
    }

    @Test
    fun `normalize name strips diacritics and punctuation`() {
        assertThat(FoodMapper.normalizeName("Crème Brûlée")).isEqualTo("creme brulee")
        assertThat(FoodMapper.normalizeName("Jalapeño  Poppers!")).isEqualTo("jalapeno poppers")
        assertThat(FoodMapper.normalizeName("Dal (toor) — 2% fat")).isEqualTo("dal toor 2 fat")
    }

    @Test
    fun `normalize name collapses whitespace runs`() {
        assertThat(FoodMapper.normalizeName("chicken    breast")).isEqualTo("chicken breast")
        assertThat(FoodMapper.normalizeName("  leading and trailing  "))
            .isEqualTo("leading and trailing")
    }

    @Test
    fun `blank barcode becomes null so unique lookups do not match empty strings`() {
        val entity = FoodMapper.toEntity(fullFood().copy(barcode = "   "))
        assertThat(entity.barcode).isNull()
    }

    @Test
    fun `zero serving grams falls back to one hundred`() {
        val entity = FoodMapper.toEntity(fullFood().copy(servingGrams = 0.0))
        assertThat(entity.servingGrams).isEqualTo(100.0)
    }

    @Test
    fun `negative or zero grams per count is discarded`() {
        assertThat(FoodMapper.toEntity(fullFood().copy(gramsPerCount = 0.0)).gramsPerCount)
            .isNull()
        assertThat(FoodMapper.toEntity(fullFood().copy(gramsPerCount = -5.0)).gramsPerCount)
            .isNull()
    }

    @Test
    fun `diet tags are stored sorted and distinct`() {
        val entity = FoodMapper.toEntity(
            fullFood().copy(dietTags = listOf("VEGAN", "VEGETARIAN", "VEGAN")),
        )
        assertThat(entity.dietTags).isEqualTo("VEGAN,VEGETARIAN")
    }

    @Test
    fun `diet tags survive a round trip as a set`() {
        val entity = FoodMapper.toEntity(fullFood().copy(dietTags = listOf("VEGAN", "GLUTEN_FREE")))
        val restored = FoodMapper.toModel(entity)
        assertThat(restored.dietTags).containsExactly("VEGAN", "GLUTEN_FREE")
    }

    @Test
    fun `portion maths scales from per hundred grams`() {
        val model = fullFood()
        val half = model.forGrams(50.0)
        assertThat(half.caloriesKcal).isEqualTo(model.per100g.caloriesKcal * 0.5)
        assertThat(half.proteinG).isEqualTo(model.per100g.proteinG * 0.5)
    }

    @Test
    fun `serving maths uses the declared serving weight`() {
        val model = fullFood() // 50 g serving
        val twoServings = model.forServings(2.0)
        assertThat(twoServings.caloriesKcal)
            .isEqualTo(model.per100g.caloriesKcal) // 2 × 50 g = 100 g
    }

    @Test
    fun `zero gram portion yields empty nutrients rather than NaN`() {
        val result = fullFood().forGrams(0.0)
        assertThat(result).isEqualTo(Nutrients.EMPTY)
    }

    @Test
    fun `search candidate maps source to the domain enum`() {
        assertThat(
            fullFood().copy(source = FoodSource.OPEN_FOOD_FACTS).toSearchCandidate().source,
        ).isEqualTo(SearchCandidate.Source.OPEN_FOOD_FACTS)
        assertThat(
            fullFood().copy(source = FoodSource.USER).toSearchCandidate().source,
        ).isEqualTo(SearchCandidate.Source.USER)
        assertThat(
            fullFood().copy(source = FoodSource.CORE).toSearchCandidate().source,
        ).isEqualTo(SearchCandidate.Source.CORE)
    }

    @Test
    fun `user food helper sets the correct ownership flags`() {
        val user = FoodMapper.userFood(
            id = "user_1",
            name = "My protein shake",
            per100g = Nutrients(caloriesKcal = 120.0, proteinG = 20.0),
        )
        assertThat(user.isUserCreated).isTrue()
        assertThat(user.isVerified).isFalse()
        assertThat(user.source).isEqualTo(FoodSource.USER)
        assertThat(user.nameNormalized).isEqualTo("my protein shake")
    }

    // ----------------------------------------------------------- diary mapper

    @Test
    fun `diary entry round trip preserves the date`() {
        val date = LocalDate(2026, 12, 9)
        val model = DiaryEntryModel(
            id = "entry_1",
            date = date,
            timestamp = 1_700_000_000_000L,
            meal = "Breakfast",
            mealPosition = 1,
            foodId = "core_eggs",
            foodName = "Egg, whole, chicken",
            brand = null,
            quantity = 2.0,
            unit = "count",
            grams = 100.0,
            servings = 2.0,
            nutrients = fullNutrients(),
            isQuickAdd = false,
            source = FoodSource.CORE,
            notes = "with salt",
            clientRecordId = "diary_entry_1",
            createdAt = 1L,
            updatedAt = 2L,
        )
        val restored = DiaryMapper.toModel(DiaryMapper.toEntity(model))
        assertThat(restored).isEqualTo(model)
        assertThat(restored.date).isEqualTo(date)
    }

    @Test
    fun `diary date round trips through epoch days without a timezone shift`() {
        // A date stored as epoch days must come back as the same calendar date.
        val dates = listOf(
            LocalDate(1970, 1, 1),
            LocalDate(2026, 2, 28),
            LocalDate(2024, 2, 29),
            LocalDate(2038, 1, 19),
        )
        for (date in dates) {
            val entity = DiaryMapper.toEntity(sampleDiary(date))
            assertThat(DiaryMapper.toModel(entity).date).isEqualTo(date)
        }
    }

    private fun sampleDiary(date: LocalDate) = DiaryEntryModel(
        id = "e",
        date = date,
        timestamp = 0,
        meal = "Lunch",
        mealPosition = 2,
        foodId = null,
        foodName = "Quick add",
        brand = null,
        quantity = 1.0,
        unit = "serving",
        grams = 0.0,
        servings = 1.0,
        nutrients = Nutrients(caloriesKcal = 200.0),
        isQuickAdd = true,
        source = FoodSource.USER,
        notes = null,
        clientRecordId = null,
        createdAt = 0,
        updatedAt = 0,
    )

    @Test
    fun `client record id is deterministic per entry`() {
        assertThat(DiaryMapper.clientRecordIdFor("abc"))
            .isEqualTo(DiaryMapper.clientRecordIdFor("abc"))
        assertThat(DiaryMapper.clientRecordIdFor("abc"))
            .isNotEqualTo(DiaryMapper.clientRecordIdFor("def"))
    }

    // ------------------------------------------------------ saved meal mapper

    @Test
    fun `saved meal round trip preserves totals`() {
        val model = SavedMealModel(
            id = "meal_1",
            name = "Protein oats",
            description = null,
            totalGrams = 320.0,
            itemCount = 3,
            nutrients = fullNutrients(),
            createdAt = 10L,
            updatedAt = 20L,
        )
        assertThat(SavedMealMapper.toModel(SavedMealMapper.toEntity(model))).isEqualTo(model)
    }

    @Test
    fun `saved meal item round trip preserves absolute nutrients`() {
        val model = SavedMealItemModel(
            id = "item_1",
            savedMealId = "meal_1",
            foodId = "core_oats",
            foodName = "Oats, rolled",
            quantity = 40.0,
            unit = "g",
            grams = 40.0,
            position = 0,
            nutrients = Nutrients(caloriesKcal = 155.6, proteinG = 6.76),
        )
        assertThat(SavedMealMapper.itemToModel(SavedMealMapper.itemToEntity(model)))
            .isEqualTo(model)
    }
}
