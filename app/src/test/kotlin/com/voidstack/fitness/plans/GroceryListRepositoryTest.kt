package com.voidstack.fitness.plans

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.database.mapper.MealPlanMapper
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.domain.plan.DietPreference
import com.voidstack.fitness.domain.plan.MealSlot
import com.voidstack.fitness.domain.plan.PlanDay
import com.voidstack.fitness.domain.plan.PlannedMeal
import com.voidstack.fitness.testing.FixedClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Aggregation rules for the shopping list.
 *
 * A grocery list is only trustworthy if its quantities follow the plan's real
 * servings. The fixture deliberately has a two-serving recipe eaten at 1× and 2×
 * so the scaling maths and the `g`/`kg` normalisation are both exercised, and a
 * manual line proves rebuilds never silently discard the user's own items.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class GroceryListRepositoryTest {

    private lateinit var db: VoidFitDatabase
    private lateinit var repository: GroceryListRepository

    private val weekStart = LocalDate(2024, 12, 2)

    @Before
    fun setUp() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = DatabaseProvider.createInMemory(context)
        db.recipeDao().seedTestRecipes(
            listOf(
                TestRecipe(
                    id = "r_lunch",
                    name = "Two Serving Dal",
                    slot = MealSlot.LUNCH,
                    calories = 600.0,
                    protein = 30.0,
                    carbs = 80.0,
                    fat = 15.0,
                    servings = 2,
                    ingredients = listOf(
                        TestIngredient("Rolled oats", 100.0, "Pantry"),
                        TestIngredient("Milk", 200.0, "Dairy & Eggs"),
                        TestIngredient("Basmati rice", 1500.0, "Pantry"),
                    ),
                ),
            ),
        )
        repository = GroceryListRepository(db.recipeDao(), FixedClock())
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun storePlan() {
        val days = listOf(2.0, 4.0).mapIndexed { index, servings ->
            PlanDay(
                dayIndex = index,
                meals = listOf(
                    PlannedMeal(
                        dayIndex = index,
                        slot = MealSlot.LUNCH,
                        recipeId = "r_lunch",
                        recipeName = "Two Serving Dal",
                        servings = servings,
                    ),
                ),
                totals = Nutrients.EMPTY,
                calorieTarget = 600.0,
                proteinTarget = 30.0,
                carbTarget = 80.0,
                fatTarget = 15.0,
            )
        }
        db.recipeDao().upsertPlan(
            MealPlanMapper.toEntity(
                id = "plan_grocery",
                name = "Grocery week",
                startDate = weekStart,
                days = days,
                objective = 0.0,
                feasibility = "GOOD",
                diet = DietPreference.OMNIVORE,
                now = 1L,
            ),
        )
    }

    @Test
    fun `rebuild scales servings and normalises units`() = runTest {
        storePlan()
        val result = repository.rebuildFromLatestPlan()

        assertThat(result).isInstanceOf(GroceryRebuildResult.Rebuilt::class.java)
        val rebuilt = result as GroceryRebuildResult.Rebuilt
        assertThat(rebuilt.items).isEqualTo(3)

        val items = repository.observeItems().first()
        val oats = items.first { it.name == "Rolled oats" }
        val milk = items.first { it.name == "Milk" }
        val rice = items.first { it.name == "Basmati rice" }

        // Recipe yields 2 servings; day 0 eats 2× (100 g oats), day 1 eats 4× (200 g).
        assertThat(oats.totalGrams).isEqualTo(300.0)
        assertThat(oats.display).isEqualTo("300 g")
        assertThat(milk.totalGrams).isEqualTo(600.0)
        assertThat(rice.totalGrams).isEqualTo(4500.0)
        assertThat(rice.display).isEqualTo("4.50 kg")

        assertThat(oats.sourceRecipes).containsExactly("Two Serving Dal")
        assertThat(items.map { it.aisle }.distinct()).containsExactly("Pantry", "Dairy & Eggs")
    }

    @Test
    fun `manual items survive a rebuild and checked state survives too`() = runTest {
        storePlan()
        repository.rebuildFromLatestPlan()
        val manual = repository.addManual("Bananas", "6")
        assertThat(manual).isNotNull()

        val oats = repository.observeItems().first().first { it.name == "Rolled oats" }
        repository.setChecked(oats.id, true)

        val second = repository.rebuildFromLatestPlan(keepManual = true)
        assertThat((second as GroceryRebuildResult.Rebuilt).manualKept).isEqualTo(1)
        val items = repository.observeItems().first()
        assertThat(items.map { it.name }).contains("Bananas")
        assertThat(items.first { it.name == "Rolled oats" }.checked).isTrue()
        assertThat(items.first { it.name == "Bananas" }.manual).isTrue()
    }

    @Test
    fun `clear option removes manual items`() = runTest {
        storePlan()
        repository.rebuildFromLatestPlan()
        repository.addManual("Bananas", "6")

        val result = repository.rebuildFromLatestPlan(keepManual = false)
        assertThat((result as GroceryRebuildResult.Rebuilt).manualKept).isEqualTo(0)
        assertThat(repository.observeItems().first().map { it.name }).doesNotContain("Bananas")
    }

    @Test
    fun `editing and deleting manual items is explicit`() = runTest {
        val manual = repository.addManual("Coffee", "1 bag")!!
        assertThat(repository.updateManual(manual.id, "Coffee beans", "500 g")).isTrue()
        val updated = repository.observeItems().first().first { it.id == manual.id }
        assertThat(updated.name).isEqualTo("Coffee beans")
        assertThat(updated.display).isEqualTo("500 g")

        assertThat(repository.updateManual(manual.id, "  ", "1")).isFalse()
        repository.delete(manual.id)
        assertThat(repository.observeItems().first()).isEmpty()
    }

    @Test
    fun `clear checked only removes checked rows`() = runTest {
        storePlan()
        repository.rebuildFromLatestPlan()
        val items = repository.observeItems().first()
        repository.setChecked(items.first().id, true)

        repository.clearChecked()

        val left = repository.observeItems().first()
        assertThat(left).hasSize(items.size - 1)
        assertThat(left.none { it.checked }).isTrue()
    }

    @Test
    fun `no plan explains the empty rebuild`() = runTest {
        val result = repository.rebuildFromLatestPlan()
        assertThat(result).isEqualTo(GroceryRebuildResult.NoPlan)
        assertThat(repository.describe(result)).contains("Generate a meal plan first")
    }
}
