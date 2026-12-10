package com.voidstack.fitness.plans

import androidx.test.core.app.ApplicationProvider
import androidx.lifecycle.viewModelScope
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
import com.voidstack.fitness.testing.MainDispatcherRule
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** State-machine tests for the grocery screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class GroceryListViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private lateinit var db: VoidFitDatabase
    private lateinit var repository: GroceryListRepository
    private lateinit var viewModel: GroceryListViewModel

    private val weekStart = LocalDate(2024, 12, 2)

    @Before
    fun setUp() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = DatabaseProvider.createInMemory(context)
        db.recipeDao().seedTestRecipes()
        repository = GroceryListRepository(db.recipeDao(), FixedClock())
        viewModel = GroceryListViewModel(repository)
    }

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        db.close()
    }

    private suspend fun storePlan() {
        val day = PlanDay(
            dayIndex = 0,
            meals = listOf(
                PlannedMeal(0, MealSlot.LUNCH, "r_lunch", "Test Dal Rice", 1.0),
            ),
            totals = Nutrients.EMPTY,
            calorieTarget = 620.0,
            proteinTarget = 32.0,
            carbTarget = 95.0,
            fatTarget = 14.0,
        )
        db.recipeDao().upsertPlan(
            MealPlanMapper.toEntity(
                id = "plan_vm",
                name = "VM week",
                startDate = weekStart,
                days = listOf(day),
                objective = 0.0,
                feasibility = "GOOD",
                diet = DietPreference.OMNIVORE,
                now = 1L,
            ),
        )
    }

    @Test
    fun `rebuild publishes the derived items`() = runTest {
        storePlan()
        viewModel.rebuildKeepingManual()

        val state = viewModel.state.first {
            it.items.isNotEmpty() && it.message?.contains("Rebuilt 2 item(s)") == true
        }
        assertThat(state.items.map { it.name }).containsAtLeast("Toor dal", "Basmati rice")
        assertThat(state.message).contains("Rebuilt 2 item(s)")
        assertThat(state.loading).isFalse()
    }

    @Test
    fun `manual items and their rebuild are exposed`() = runTest {
        storePlan()
        viewModel.rebuildKeepingManual()
        viewModel.state.first { it.items.isNotEmpty() }

        viewModel.addManual("Coffee", "1 bag")
        val withManual = viewModel.state.first { state ->
            state.items.any { item -> item.manual } &&
                state.message?.contains("Added Coffee") == true
        }
        assertThat(withManual.manualCount).isEqualTo(1)
        assertThat(withManual.message).contains("Added Coffee")

        viewModel.requestRebuild()
        assertThat(viewModel.state.value.confirmingRebuild).isTrue()
        assertThat(viewModel.state.value.manualCount).isEqualTo(1)

        viewModel.rebuildKeepingManual()
        val rebuilt = viewModel.state.first { state ->
            state.message?.contains("kept 1 manual") == true
        }
        assertThat(rebuilt.items.any { it.name == "Coffee" }).isTrue()
    }

    @Test
    fun `clear option wipes manual rows`() = runTest {
        storePlan()
        viewModel.rebuildKeepingManual()
        viewModel.state.first { it.items.isNotEmpty() }
        viewModel.addManual("Coffee", "1 bag")
        viewModel.state.first { state -> state.items.any { it.manual } }

        viewModel.rebuildClearingManual()
        val state = viewModel.state.first { state -> state.items.none { it.manual } }
        assertThat(state.items.any { it.name == "Coffee" }).isFalse()
        assertThat(state.confirmingRebuild).isFalse()
    }

    @Test
    fun `checking and clearing checked rows flows through the state`() = runTest {
        storePlan()
        viewModel.rebuildKeepingManual()
        val first = viewModel.state.first { it.items.isNotEmpty() }.items.first()

        viewModel.toggle(first.id, true)
        val checked = viewModel.state.first { it.checkedCount == 1 }
        assertThat(checked.progress).isGreaterThan(0f)

        viewModel.clearChecked()
        val cleared = viewModel.state.first { state ->
            state.items.isNotEmpty() && state.checkedCount == 0 &&
                state.message == "Cleared the checked items."
        }
        assertThat(cleared.items).hasSize(1)
    }

    @Test
    fun `editing a manual line updates it and delete removes it`() = runTest {
        viewModel.addManual("Coffee", "1 bag")
        val added = viewModel.state.first { it.items.any { item -> item.name == "Coffee" } }
            .items.first { it.manual }

        viewModel.beginEdit(added)
        assertThat(viewModel.state.value.editing?.id).isEqualTo(added.id)

        viewModel.saveEdit(added.id, "Coffee beans", "500 g")
        val edited = viewModel.state.first { state ->
            state.editing == null && state.items.any { it.id == added.id && it.display == "500 g" }
        }
        assertThat(edited.items.first { it.id == added.id }.display).isEqualTo("500 g")

        viewModel.delete(edited.items.first { it.id == added.id })
        // The list empties on the repository flow while the confirmation is set
        // by a separate coroutine; wait for both so the assertion cannot observe
        // the previous "Item updated." message.
        val deleted = viewModel.state.first { state ->
            state.items.isEmpty() && state.message?.contains("Removed Coffee beans") == true
        }
        assertThat(deleted.message).contains("Removed Coffee beans")
    }

    @Test
    fun `rebuild without a plan says so`() = runTest {
        viewModel.rebuildKeepingManual()
        val state = viewModel.state.first { it.message != null }
        assertThat(state.message).contains("Generate a meal plan first")
    }
}
