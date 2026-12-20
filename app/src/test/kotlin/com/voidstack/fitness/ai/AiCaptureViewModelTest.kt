package com.voidstack.fitness.ai

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.data.search.FoodSearchRepository
import com.voidstack.fitness.database.mapper.FoodModel
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.domain.ai.AiFoodDraft
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.testing.FixedClock
import com.voidstack.fitness.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

/**
 * The AI review sheet's grams field must behave like every other numeric draft:
 * clearing it works, "1" stays "1", and an out-of-range value blocks the confirm
 * button instead of being clamped under the user's fingers.
 */
class AiCaptureViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val clock = FixedClock(millis = 1_733_140_800_000)

    private fun food() = FoodModel(
        id = "f1",
        name = "Boiled rice",
        nameNormalized = "boiled rice",
        brand = null,
        barcode = null,
        description = null,
        servingGrams = 100.0,
        servingDescription = "100 g",
        gramsPerCount = null,
        per100g = Nutrients(caloriesKcal = 130.0, proteinG = 2.7, carbsG = 28.0, fatG = 0.3),
        source = "usda",
        isVerified = true,
        isUserCreated = false,
        popularity = 5,
        category = null,
        aisle = null,
        dietTags = emptyList(),
        allergens = emptyList(),
        createdAt = 0,
        updatedAt = 0,
        remoteRevision = null,
    )

    @Test
    fun `grams draft is not clamped and gates confirm`() = runTest {
        val service = mockk<AiService>()
        val settings = mockk<AiSettingsRepository>()
        coEvery { settings.visionAvailable() } returns true
        val item = AiReviewItem(
            draft = AiFoodDraft(query = "rice", grams = 200.0),
            candidates = listOf(food()),
            grams = 200.0,
        )
        coEvery { service.analyzePhoto(any()) } returns AiAnalysis(items = listOf(item))

        val vm = AiCaptureViewModel(
            service = service,
            settingsRepository = settings,
            diaryRepository = mockk<DiaryRepository>(relaxed = true),
            clock = clock,
        )
        advanceUntilIdle()
        vm.analyzeBase64("base64", AiCaptureSource.PHOTO)
        advanceUntilIdle()
        assertThat(vm.state.value.items).hasSize(1)

        vm.setGramsInput(0, "")
        assertThat(vm.state.value.items.single().gramsInput).isEmpty()
        assertThat(vm.state.value.items.single().gramsError).isNotNull()
        assertThat(vm.state.value.readyToSave).isFalse()

        vm.setGramsInput(0, "1")
        assertThat(vm.state.value.items.single().gramsInput).isEqualTo("1")

        vm.setGramsInput(0, "183")
        assertThat(vm.state.value.items.single().gramsInput).isEqualTo("183")
        assertThat(vm.state.value.items.single().grams).isEqualTo(183.0)
        assertThat(vm.state.value.items.single().gramsError).isNull()
        assertThat(vm.state.value.readyToSave).isTrue()

        vm.setGramsInput(0, "0")
        assertThat(vm.state.value.items.single().gramsInput).isEqualTo("0")
        assertThat(vm.state.value.items.single().gramsError).isNotNull()
        assertThat(vm.state.value.readyToSave).isFalse()
    }

    @Test
    fun `decimal grams intermediate is preserved`() = runTest {
        val service = mockk<AiService>()
        val settings = mockk<AiSettingsRepository>()
        coEvery { settings.visionAvailable() } returns true
        val item = AiReviewItem(
            draft = AiFoodDraft(query = "rice", grams = 200.0),
            candidates = listOf(food()),
            grams = 200.0,
        )
        coEvery { service.analyzePhoto(any()) } returns AiAnalysis(items = listOf(item))

        val vm = AiCaptureViewModel(
            service = service,
            settingsRepository = settings,
            diaryRepository = mockk<DiaryRepository>(relaxed = true),
            clock = clock,
        )
        advanceUntilIdle()
        vm.analyzeBase64("base64", AiCaptureSource.PHOTO)
        advanceUntilIdle()

        vm.setGramsInput(0, "12.")
        assertThat(vm.state.value.items.single().gramsInput).isEqualTo("12.")
        assertThat(vm.state.value.items.single().grams).isEqualTo(12.0)
        vm.setGramsInput(0, "12.5")
        assertThat(vm.state.value.items.single().gramsInput).isEqualTo("12.5")
        assertThat(vm.state.value.items.single().grams).isEqualTo(12.5)
    }
}
