package com.voidstack.fitness.catalog

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.mapper.SavedMealItemModel
import com.voidstack.fitness.database.mapper.SavedMealModel
import com.voidstack.fitness.diary.BundleLine
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.testing.FixedClock
import com.voidstack.fitness.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.Rule
import org.junit.Test

/**
 * Logging a saved meal at a multiplier.
 *
 * The multiplier must scale every component — grams, quantity and each macro —
 * not just calories. Half a saved breakfast that keeps full protein is a
 * nutrition tracker lying to its user.
 */
class SavedMealsViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val clock = FixedClock(millis = 1_733_140_800_000) // 2024-12-02T12:00Z

    private val bundle = SavedMealBundle(
        meal = SavedMealModel(
            id = "m1",
            name = "Big breakfast",
            description = null,
            totalGrams = 130.0,
            itemCount = 2,
            nutrients = Nutrients(caloriesKcal = 220.0),
            createdAt = 0,
            updatedAt = 0,
        ),
        items = listOf(
            SavedMealItemModel(
                id = "i1",
                savedMealId = "m1",
                foodId = "f1",
                foodName = "Eggs",
                quantity = 2.0,
                unit = "serving",
                grams = 100.0,
                position = 0,
                nutrients = Nutrients(caloriesKcal = 140.0, proteinG = 12.0),
            ),
            SavedMealItemModel(
                id = "i2",
                savedMealId = "m1",
                foodId = null,
                foodName = "Toast",
                quantity = 1.0,
                unit = "slice",
                grams = 30.0,
                position = 1,
                nutrients = Nutrients(caloriesKcal = 80.0, proteinG = 3.0),
            ),
        ),
    )

    private fun viewModel(
        catalog: CatalogRepository,
        diary: DiaryRepository,
        savedMealId: String? = null,
    ) = SavedMealsViewModel(
        catalogRepository = catalog,
        diaryRepository = diary,
        clock = clock,
        savedStateHandle = SavedStateHandle(
            mapOf(
                "date" to "2024-12-02",
                "meal" to "Lunch",
                "savedMealId" to savedMealId.orEmpty(),
            ),
        ),
    )

    @Test
    fun `a route id opens that meal on arrival`() = runTest {
        val catalog = mockk<CatalogRepository>()
        every { catalog.observeSavedMeals() } returns flowOf(emptyList())
        coEvery { catalog.savedMeal("m1") } returns bundle
        val diary = mockk<DiaryRepository>(relaxed = true)

        val vm = viewModel(catalog, diary, savedMealId = "m1")
        advanceUntilIdle()

        assertThat(vm.state.value.openBundle?.meal?.id).isEqualTo("m1")
        assertThat(vm.state.value.loading).isFalse()
    }

    @Test
    fun `half a saved meal halves quantity grams and every macro`() = runTest {
        val catalog = mockk<CatalogRepository>()
        every { catalog.observeSavedMeals() } returns flowOf(emptyList())
        coEvery { catalog.savedMeal("m1") } returns bundle
        val diary = mockk<DiaryRepository>()
        val lines = slot<List<BundleLine>>()
        coEvery {
            diary.logBundle(any(), any(), capture(lines), any(), any(), any())
        } coAnswers { emptyList() }

        val vm = viewModel(catalog, diary)
        vm.open("m1")
        advanceUntilIdle()
        vm.log(0.5)
        advanceUntilIdle()

        val written = lines.captured
        assertThat(written).hasSize(2)

        val eggs = written[0]
        assertThat(eggs.name).isEqualTo("Eggs")
        assertThat(eggs.quantity).isWithin(0.001).of(1.0)
        assertThat(eggs.grams).isWithin(0.001).of(50.0)
        assertThat(eggs.nutrients.caloriesKcal).isWithin(0.001).of(70.0)
        assertThat(eggs.nutrients.proteinG).isWithin(0.001).of(6.0)

        val toast = written[1]
        assertThat(toast.quantity).isWithin(0.001).of(0.5)
        assertThat(toast.grams).isWithin(0.001).of(15.0)
        assertThat(toast.nutrients.caloriesKcal).isWithin(0.001).of(40.0)

        coVerify { diary.logBundle(LocalDate(2024, 12, 2), "Lunch", any(), any(), any(), any()) }
        assertThat(vm.state.value.saved).isTrue()
        assertThat(vm.state.value.saving).isFalse()
        assertThat(vm.state.value.message).contains("Big breakfast")
    }

    @Test
    fun `an absurd multiplier is clamped instead of logging nonsense`() = runTest {
        val catalog = mockk<CatalogRepository>()
        every { catalog.observeSavedMeals() } returns flowOf(emptyList())
        coEvery { catalog.savedMeal("m1") } returns bundle
        val diary = mockk<DiaryRepository>()
        val lines = slot<List<BundleLine>>()
        coEvery {
            diary.logBundle(any(), any(), capture(lines), any(), any(), any())
        } coAnswers { emptyList() }

        val vm = viewModel(catalog, diary)
        vm.open("m1")
        advanceUntilIdle()
        vm.log(0.0)
        advanceUntilIdle()

        // Floor is 5% of a serving, never zero and never negative.
        assertThat(lines.captured[0].grams).isWithin(0.001).of(5.0)
        assertThat(lines.captured[0].quantity).isWithin(0.001).of(0.1)
    }

    @Test
    fun `logging without an open bundle does nothing`() = runTest {
        val catalog = mockk<CatalogRepository>(relaxed = true)
        every { catalog.observeSavedMeals() } returns flowOf(emptyList())
        val diary = mockk<DiaryRepository>(relaxed = true)

        val vm = viewModel(catalog, diary)
        vm.log(1.0)
        advanceUntilIdle()

        assertThat(vm.state.value.saved).isFalse()
        coVerify(exactly = 0) { diary.logBundle(any(), any(), any(), any(), any(), any()) }
    }
}
