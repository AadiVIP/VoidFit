package com.voidstack.fitness.quickadd

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.database.mapper.DiaryEntryModel
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.testing.FixedClock
import com.voidstack.fitness.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.Rule
import org.junit.Test

/** Quick-add form maths and the write it performs. */
class QuickAddViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val clock = FixedClock(millis = 1_733_140_800_000) // 2024-12-02T12:00Z

    @Test
    fun `calories win when both calories and macros are entered`() {
        val state = QuickAddState(
            date = LocalDate(2024, 12, 2),
            calories = "500",
            protein = "30",
            carbs = "40",
            fat = "10",
        )

        assertThat(state.effectiveCalories).isEqualTo(500.0)
        assertThat(state.nutrients.caloriesKcal).isEqualTo(500.0)
    }

    @Test
    fun `blank calories are derived from the macros`() {
        val state = QuickAddState(
            date = LocalDate(2024, 12, 2),
            protein = "10",
            carbs = "20",
            fat = "5",
        )

        // 10×4 + 20×4 + 5×9 = 165
        assertThat(state.effectiveCalories).isWithin(0.001).of(165.0)
        assertThat(state.canSave).isTrue()
    }

    @Test
    fun `empty form cannot be saved`() {
        val state = QuickAddState(date = LocalDate(2024, 12, 2))
        assertThat(state.canSave).isFalse()
        assertThat(state.effectiveCalories).isEqualTo(0.0)
    }

    @Test
    fun `numeric fields reject stray characters and repeated dots`() {
        val viewModel = QuickAddViewModel(
            diaryRepository = mockk(),
            clock = clock,
            savedStateHandle = SavedStateHandle(),
        )

        viewModel.setCalories("12.3.4 kcal")

        assertThat(viewModel.state.value.calories).isEqualTo("12.34")
    }

    @Test
    fun `decimal drafts are never rewritten while typing`() {
        val viewModel = QuickAddViewModel(
            diaryRepository = mockk(relaxed = true),
            clock = clock,
            savedStateHandle = SavedStateHandle(),
        )

        viewModel.setProtein("70.")
        assertThat(viewModel.state.value.protein).isEqualTo("70.")
        assertThat(viewModel.state.value.proteinValue).isEqualTo(70.0)

        viewModel.setCalories("0")
        assertThat(viewModel.state.value.calories).isEqualTo("0")
        assertThat(viewModel.state.value.caloriesError).isNotNull()
        assertThat(viewModel.state.value.canSave).isFalse()

        viewModel.setCalories("500")
        assertThat(viewModel.state.value.caloriesError).isNull()
        assertThat(viewModel.state.value.canSave).isTrue()
    }

    @Test
    fun `save writes to the date and meal from navigation`() = runTest {
        val repository = mockk<DiaryRepository>()
        val captured = mutableListOf<Nutrients>()
        coEvery {
            repository.quickAdd(any(), any(), any(), any(), any(), any())
        } coAnswers {
            captured += arg<Nutrients>(2)
            DiaryEntryModel(
                id = "e1",
                date = arg(0),
                timestamp = arg(3),
                meal = arg(1),
                mealPosition = 1,
                foodId = null,
                foodName = arg(4),
                brand = null,
                quantity = 1.0,
                unit = "serving",
                grams = 0.0,
                servings = 1.0,
                nutrients = arg(2),
                isQuickAdd = true,
                source = "USER",
                notes = null,
                clientRecordId = null,
                createdAt = 0,
                updatedAt = 0,
            )
        }

        val viewModel = QuickAddViewModel(
            diaryRepository = repository,
            clock = clock,
            savedStateHandle = SavedStateHandle(
                mapOf("date" to "2024-12-02", "meal" to "Lunch"),
            ),
        )
        viewModel.setCalories("500")
        viewModel.setProtein("30")
        viewModel.save()
        advanceUntilIdle()

        assertThat(viewModel.state.value.saved).isTrue()
        assertThat(captured).hasSize(1)
        assertThat(captured.single().caloriesKcal).isEqualTo(500.0)
        assertThat(captured.single().proteinG).isEqualTo(30.0)
        coVerify {
            repository.quickAdd(
                date = LocalDate(2024, 12, 2),
                meal = "Lunch",
                nutrients = any(),
                // 12:00 UTC on 2024-12-02.
                timestamp = 1_733_140_800_000L,
                label = "Quick add",
                now = any(),
            )
        }
    }

    @Test
    fun `a failing write surfaces the error instead of claiming success`() = runTest {
        val repository = mockk<DiaryRepository>()
        coEvery {
            repository.quickAdd(any(), any(), any(), any(), any(), any())
        } throws IllegalStateException("disk full")

        val viewModel = QuickAddViewModel(
            diaryRepository = repository,
            clock = clock,
            savedStateHandle = SavedStateHandle(),
        )
        viewModel.setCalories("100")
        viewModel.save()
        advanceUntilIdle()

        assertThat(viewModel.state.value.saved).isFalse()
        assertThat(viewModel.state.value.message).isEqualTo("disk full")
        assertThat(viewModel.state.value.saving).isFalse()
    }
}
