package com.voidstack.fitness.plans

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.database.dao.FoodDao
import com.voidstack.fitness.database.dao.RecipeDao
import com.voidstack.fitness.database.mapper.RecipeMapper
import com.voidstack.fitness.domain.plan.DietPreference
import com.voidstack.fitness.domain.plan.MealSlot
import com.voidstack.fitness.domain.plan.PlanTag
import com.voidstack.fitness.testing.FakeSettingsPreferences
import com.voidstack.fitness.testing.FixedClock
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The starter library is only useful if it is safe.
 *
 * These tests run against the real pre-populated asset, not invented rows: every
 * food id in the catalog must resolve, every recipe must produce nutrition, and
 * the solver must be able to fill all seven days and all four slots from the
 * resulting pool. A missing id must abort the whole insert rather than leave a
 * half-seeded library.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class StarterRecipeSeederTest {

    private lateinit var db: VoidFitDatabase
    private lateinit var foodDao: FoodDao
    private lateinit var recipeDao: RecipeDao
    private lateinit var preferences: FakeSettingsPreferences
    private lateinit var seeder: StarterRecipeSeeder

    private val dbName = "starter_recipe_seed_test.db"

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase(dbName)
        db = DatabaseProvider.create(context, assetDatabasePath = "db/food_core.db", name = dbName)
        foodDao = db.foodDao()
        recipeDao = db.recipeDao()
        preferences = FakeSettingsPreferences()
        seeder = StarterRecipeSeeder(
            foodDao = foodDao,
            recipeDao = recipeDao,
            preferences = preferences,
            clock = FixedClock(),
        )
    }

    @After
    fun tearDown() {
        db.close()
        ApplicationProvider.getApplicationContext<android.content.Context>().deleteDatabase(dbName)
    }

    @Test
    fun `seeds the full library against real foods`() = runTest {
        val result = seeder.seedIfNeeded()

        assertThat(result.missingFoodIds).isEmpty()
        assertThat(result.inserted).isEqualTo(StarterRecipeCatalog.recipes.size)
        assertThat(result.skipped).isEqualTo(0)
        assertThat(recipeDao.recipeCount()).isEqualTo(30)
        assertThat(preferences.current.starterRecipesSeeded).isTrue()
    }

    @Test
    fun `every recipe resolves its fk and has real nutrition`() = runTest {
        seeder.seedIfNeeded()

        val allFoodIds = foodDao.findByIds(StarterRecipeCatalog.requiredFoodIds.toList())
            .map { it.id }
            .toSet()
        assertThat(allFoodIds).containsExactlyElementsIn(StarterRecipeCatalog.requiredFoodIds)

        StarterRecipeCatalog.recipes.forEach { seed ->
            val entity = recipeDao.recipe(seed.id)
            assertThat(entity).isNotNull()
            entity!!
            assertThat(entity.isUserCreated).isFalse()
            assertThat(entity.servings).isEqualTo(seed.servings)
            assertThat(entity.prepMinutes).isEqualTo(seed.prepMinutes)
            assertThat(entity.mealSlots).isNotEmpty()
            assertThat(entity.dietTags).isNotEmpty()

            val ingredients = recipeDao.ingredients(seed.id)
            assertThat(ingredients).hasSize(seed.ingredients.size)
            ingredients.forEach { ingredient ->
                assertThat(ingredient.foodId).isNotNull()
                assertThat(foodDao.findById(ingredient.foodId!!)).isNotNull()
                assertThat(ingredient.gramsResolved).isGreaterThan(0.0)
            }

            val model = RecipeMapper.toModel(entity)
            assertThat(model.perServing.caloriesKcal).isGreaterThan(0.0)
            assertThat(model.perServing.proteinG).isAtLeast(0.0)
            assertThat(model.servingGrams).isGreaterThan(0.0)
        }
    }

    @Test
    fun `second run is idempotent and preserves the flag`() = runTest {
        val first = seeder.seedIfNeeded()
        val second = seeder.seedIfNeeded()

        assertThat(first.inserted).isEqualTo(30)
        assertThat(second.inserted).isEqualTo(0)
        assertThat(second.skipped).isEqualTo(30)
        assertThat(recipeDao.recipeCount()).isEqualTo(30)
        assertThat(preferences.current.starterRecipesSeeded).isTrue()
    }

    @Test
    fun `force reseeds an emptied library`() = runTest {
        seeder.seedIfNeeded()
        recipeDao.allRecipes().forEach { recipeDao.deleteRecipe(it.id) }
        assertThat(recipeDao.recipeCount()).isEqualTo(0)

        val passive = seeder.seedIfNeeded()
        assertThat(passive.inserted).isEqualTo(0)
        assertThat(recipeDao.recipeCount()).isEqualTo(0)

        val forced = seeder.seedIfNeeded(force = true)
        assertThat(forced.inserted).isEqualTo(30)
        assertThat(recipeDao.recipeCount()).isEqualTo(30)
    }

    @Test
    fun `all catalog requirements are represented`() {
        val recipes = StarterRecipeCatalog.recipes
        val allTags = recipes.flatMap { it.tags }.toSet()
        val allDiets = recipes.flatMap { it.diets }.toSet()
        val allSlots = recipes.flatMap { it.slots }.toSet()

        assertThat(allDiets).containsAtLeast(
            DietPreference.OMNIVORE,
            DietPreference.VEGETARIAN,
            DietPreference.EGGITARIAN,
            DietPreference.VEGAN,
            DietPreference.PESCATARIAN,
        )
        assertThat(allTags).containsAtLeast(PlanTag.HIGH_PROTEIN, PlanTag.LOW_CARB)
        assertThat(allSlots).containsExactlyElementsIn(MealSlot.entries)

        val names = recipes.map { it.name }
        assertThat(names).containsAtLeast(
            "Oats & Whey Bowl",
            "Paneer Bhurji + Roti",
            "Dal Tadka + Rice",
            "Chicken Breast + Basmati Rice",
            "Egg Omelette + Toast",
            "Poha with Peanuts",
            "Rajma Chawal",
            "Tofu Stir-Fry",
            "Greek Yogurt & Fruit",
            "Sattu Protein Drink",
            "Chole + Roti",
            "Besan Chilla",
        )
    }

    @Test
    fun `the seeded pool fills a full week`() = runTest {
        seeder.seedIfNeeded()
        val recipes = seeder.planRecipes()

        assertThat(recipes).hasSize(30)
        val plan = StarterRecipeSeeder.solveProbe(recipes)

        assertThat(plan.days).hasSize(7)
        plan.days.forEach { day ->
            assertThat(day.meals).hasSize(4)
            assertThat(day.meals.map { it.slot }).containsExactlyElementsIn(MealSlot.entries)
            day.meals.forEach { meal ->
                assertThat(recipes.map { it.id }).contains(meal.recipeId)
                assertThat(meal.servings).isAtLeast(0.5)
            }
        }
    }

    @Test
    fun `missing foods abort the seed and keep the flag false`() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val empty = DatabaseProvider.createInMemory(context)
        try {
            val emptySeeder = StarterRecipeSeeder(
                foodDao = empty.foodDao(),
                recipeDao = empty.recipeDao(),
                preferences = preferences,
                clock = FixedClock(),
            )
            val result = emptySeeder.seedIfNeeded()

            assertThat(result.missingFoodIds).isNotEmpty()
            assertThat(result.inserted).isEqualTo(0)
            assertThat(empty.recipeDao().recipeCount()).isEqualTo(0)
            assertThat(preferences.current.starterRecipesSeeded).isFalse()
        } finally {
            empty.close()
        }
    }
}
