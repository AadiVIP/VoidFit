package com.voidstack.fitness.food

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.catalog.CatalogRepository
import com.voidstack.fitness.data.search.FoodSearchRepository
import com.voidstack.fitness.database.dao.FoodDao
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.testing.FixedClock
import com.voidstack.fitness.testing.MainDispatcherRule
import io.mockk.mockk
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

/** Food-detail portion drafts keep typing behaviour identical to onboarding. */
class FoodDetailViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val clock = FixedClock(millis = 1_733_140_800_000)

    private fun viewModel(): FoodDetailViewModel = FoodDetailViewModel(
        foodDao = mockk<FoodDao>(relaxed = true),
        catalogRepository = mockk<CatalogRepository>(relaxed = true),
        diaryRepository = mockk<DiaryRepository>(relaxed = true),
        clock = clock,
        savedStateHandle = SavedStateHandle(mapOf("foodId" to "missing")),
    )

    @Test
    fun `servings draft survives clearing and intermediate values`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()

        vm.setServingsInput("")
        assertThat(vm.state.value.servingsInput).isEmpty()
        assertThat(vm.state.value.amountError).isNotNull()

        vm.setServingsInput("1")
        assertThat(vm.state.value.servingsInput).isEqualTo("1")

        vm.setServingsInput("2.")
        assertThat(vm.state.value.servingsInput).isEqualTo("2.")
        assertThat(vm.state.value.servings).isEqualTo(2.0)

        vm.setServingsInput("0")
        assertThat(vm.state.value.servingsInput).isEqualTo("0")
        assertThat(vm.state.value.servings).isEqualTo(0.0)
        assertThat(vm.state.value.amountError).isNotNull()
    }

    @Test
    fun `grams draft is not clamped to a minimum`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()

        vm.setGramsInput("0")
        assertThat(vm.state.value.gramsInput).isEqualTo("0")
        assertThat(vm.state.value.grams).isEqualTo(0.0)

        vm.setGramsInput("0.")
        assertThat(vm.state.value.gramsInput).isEqualTo("0.")

        vm.setGramsInput("150")
        assertThat(vm.state.value.gramsInput).isEqualTo("150")
        assertThat(vm.state.value.grams).isEqualTo(150.0)
    }
}
