package com.voidstack.fitness.plans

import androidx.test.core.app.ApplicationProvider
import androidx.lifecycle.viewModelScope
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.catalog.CatalogRepository
import com.voidstack.fitness.data.UserSettingsRepository
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.domain.plan.DietPreference
import com.voidstack.fitness.domain.plan.MealSlot
import com.voidstack.fitness.domain.plan.PlanTag
import com.voidstack.fitness.goals.GoalsProvider
import com.voidstack.fitness.testing.FakeSettingsPreferences
import com.voidstack.fitness.testing.FixedClock
import com.voidstack.fitness.testing.MainDispatcherRule
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The planner screen's state machine.
 *
 * These assert what the user sees: generated weeks arrive without a manual
 * refresh, preferences map to solver filters, solver warnings survive into the
 * UI, and a second tap on "Log" asks before duplicating a diary row.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PlansViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private lateinit var db: VoidFitDatabase
    private lateinit var clock: FixedClock
    private lateinit var repository: MealPlanRepository
    private lateinit var groceryRepository: GroceryListRepository
    private lateinit var viewModel: PlansViewModel

    @Before
    fun setUp() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = DatabaseProvider.createInMemory(context)
        db.recipeDao().seedTestRecipes()
        clock = FixedClock()
        val goals = GoalsProvider(
            UserSettingsRepository(db.profileDao()),
            db.profileDao(),
            FakeSettingsPreferences(),
        )
        repository = MealPlanRepository(
            recipeDao = db.recipeDao(),
            diaryDao = db.diaryDao(),
            diaryRepository = DiaryRepository(db.diaryDao()),
            goalsProvider = goals,
            clock = clock,
        )
        groceryRepository = GroceryListRepository(db.recipeDao(), clock)
        viewModel = PlansViewModel(
            repository = repository,
            groceryRepository = groceryRepository,
            seeder = StarterRecipeSeeder(
                foodDao = db.foodDao(),
                recipeDao = db.recipeDao(),
                preferences = FakeSettingsPreferences(),
                clock = clock,
            ),
            catalogRepository = CatalogRepository(db.foodDao(), db.recipeDao()),
            clock = clock,
        )
    }

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        db.close()
    }

    @Test
    fun `init loads the recipe and saved meal libraries`() = runTest {
        val state = viewModel.state.first { !it.loading }
        assertThat(state.recipes).hasSize(4)
        assertThat(state.tab).isEqualTo(PlansTab.MEAL_PLAN)
        assertThat(state.preferences.diet).isEqualTo(DietPreference.OMNIVORE)
    }

    @Test
    fun `generate publishes a persisted week and rebuilds the grocery list`() = runTest {
        viewModel.generateWeek()

        val state = viewModel.state.first { it.plan != null && !it.generating }
        assertThat(state.plan!!.days).hasSize(7)
        assertThat(state.plan!!.days.all { it.meals.size == 4 }).isTrue()
        assertThat(state.message).contains("Generated")
        assertThat(db.recipeDao().allGroceryItems()).isNotEmpty()
        assertThat(state.hasRecipes).isTrue()
    }

    @Test
    fun `solver notes reach the banner state`() = runTest {
        db.recipeDao().allRecipes().forEach { db.recipeDao().deleteRecipe(it.id) }
        db.recipeDao().seedTestRecipes(
            listOf(
                defaultTestRecipes().first().copy(
                    id = "only_one",
                    calories = 50.0,
                    protein = 1.0,
                    carbs = 5.0,
                    fat = 1.0,
                ),
            ),
        )

        viewModel.generateWeek()

        val state = viewModel.state.first { it.plan != null && !it.generating }
        assertThat(state.plan!!.hasWarnings).isTrue()
        assertThat(state.plan!!.isPartial).isTrue()
        assertThat(state.feasibility).isEqualTo(com.voidstack.fitness.domain.plan.MealPlan.Feasibility.PARTIAL)
        assertThat(state.solverNotes.any { it.contains("repeat limit raised") }).isTrue()
    }

    @Test
    fun `preferences drive the solver filters and meal prep state`() = runTest {
        viewModel.applyStyle("High-Protein")
        assertThat(viewModel.state.value.preferences.requiredTags).contains(PlanTag.HIGH_PROTEIN)
        assertThat(viewModel.state.value.preferences.diet).isEqualTo(DietPreference.OMNIVORE)

        viewModel.applyStyle("Vegetarian")
        assertThat(viewModel.state.value.preferences.diet).isEqualTo(DietPreference.VEGETARIAN)
        assertThat(viewModel.state.value.preferences.requiredTags).isEmpty()

        viewModel.toggleAllergen("dairy")
        assertThat(viewModel.state.value.preferences.excludedAllergens).contains("dairy")
        viewModel.toggleAllergen("dairy")
        assertThat(viewModel.state.value.preferences.excludedAllergens).doesNotContain("dairy")

        viewModel.setMaxPrepMinutes(15)
        assertThat(viewModel.state.value.preferences.maxPrepMinutes).isEqualTo(15)

        viewModel.setMealPrep(true)
        viewModel.setBatchDays(4)
        assertThat(viewModel.state.value.preferences.mealPrep).isTrue()
        assertThat(viewModel.state.value.preferences.batchDays).isEqualTo(4)

        viewModel.toggleSlot(MealSlot.SNACKS)
        assertThat(viewModel.state.value.preferences.slots).doesNotContain(MealSlot.SNACKS)
        viewModel.toggleSlot(MealSlot.SNACKS)
        assertThat(viewModel.state.value.preferences.slots).contains(MealSlot.SNACKS)
    }

    @Test
    fun `meal prep generation publishes batch instructions`() = runTest {
        viewModel.setMealPrep(true)
        viewModel.setBatchDays(3)

        viewModel.generateWeek()
        val state = viewModel.state.first { it.plan != null && !it.generating }

        assertThat(state.plan!!.notes.any { it.contains("Meal-prep mode") }).isTrue()
        assertThat(state.prepBatches).isNotEmpty()
        assertThat(state.prepBatches.sumOf { it.servings }).isGreaterThan(0.0)
    }

    @Test
    fun `a logged slot marks itself and re-logging needs confirmation`() = runTest {
        viewModel.generateWeek()
        viewModel.state.first { it.plan != null && !it.generating }
        val plan = viewModel.state.value.plan!!

        viewModel.requestLogSlot(0, MealSlot.BREAKFAST)
        val logged = viewModel.state.first { it.loggedKeys.isNotEmpty() }
        val breakfast = plan.days[0].meals.first { it.slot == MealSlot.BREAKFAST }
        assertThat(logged.loggedKeys).contains(
            loggedSlotKey(plan.weekStart, 0, MealSlot.BREAKFAST, breakfast.recipeId),
        )

        viewModel.requestLogSlot(0, MealSlot.BREAKFAST)
        assertThat(viewModel.state.value.pendingRelog).isNotNull()
        assertThat(db.diaryDao().entriesForDay(plan.weekStart.toEpochDays().toLong())).hasSize(1)

        viewModel.confirmRelog()
        val done = viewModel.state.first { it.message?.contains("Re-logged") == true }
        assertThat(db.diaryDao().entriesForDay(plan.weekStart.toEpochDays().toLong())).hasSize(2)
        assertThat(done.message).contains("Re-logged")
    }

    @Test
    fun `tab and week navigation update the visible state`() = runTest {
        viewModel.setTab(PlansTab.GROCERY)
        assertThat(viewModel.state.value.tab).isEqualTo(PlansTab.GROCERY)

        val start = viewModel.state.value.weekStart
        viewModel.nextWeek()
        assertThat(viewModel.state.value.weekStart).isEqualTo(start.plusDays(7))
        viewModel.previousWeek()
        assertThat(viewModel.state.value.weekStart).isEqualTo(start)
        viewModel.selectDay(4)
        assertThat(viewModel.state.value.selectedDayIndex).isEqualTo(4)
    }

    private fun kotlinx.datetime.LocalDate.plusDays(days: Int): kotlinx.datetime.LocalDate =
        kotlinx.datetime.LocalDate.fromEpochDays(toEpochDays() + days)
}
