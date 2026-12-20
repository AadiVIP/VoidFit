package com.voidstack.fitness.voicelog

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.ai.AiFoodResolver
import com.voidstack.fitness.ai.AiService
import com.voidstack.fitness.ai.AiSettingsRepository
import com.voidstack.fitness.ai.SecureKeyStore
import com.voidstack.fitness.data.AppPreferences
import com.voidstack.fitness.data.search.FoodSearchRepository
import com.voidstack.fitness.data.search.FoodSearchResult
import com.voidstack.fitness.data.search.SearchOrigin
import com.voidstack.fitness.database.mapper.FoodModel
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.domain.ai.AiConfig
import com.voidstack.fitness.domain.ai.AiEndpoint
import com.voidstack.fitness.domain.ai.AiProvider
import com.voidstack.fitness.domain.ai.AiRequest
import com.voidstack.fitness.domain.ai.AiResult
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.domain.parse.VoiceFoodParser
import com.voidstack.fitness.testing.FakeSettingsPreferences
import com.voidstack.fitness.testing.FixedClock
import com.voidstack.fitness.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

/**
 * The voice screen is the flagship fallback, so it gets the strictest test in
 * the suite: with AI off, its output must equal the deterministic parser's
 * output exactly — not "similarly shaped".
 */
class VoiceLogViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val clock = FixedClock(millis = 1_733_140_800_000)

    private class FakeKeyStore(private val key: String?) : SecureKeyStore {
        override fun hasKey(): Boolean = !key.isNullOrBlank()
        override fun read(): String? = key
        override fun write(key: String?) = Unit
    }

    private class StubProvider(private val result: AiResult) : AiProvider {
        var calls = 0
            private set

        override suspend fun complete(endpoint: AiEndpoint, request: AiRequest): AiResult {
            calls++
            return result
        }
    }

    private fun food(name: String = "Boiled rice", kcal: Double = 130.0) = FoodModel(
        id = "f1",
        name = name,
        nameNormalized = name.lowercase(),
        brand = null,
        barcode = null,
        description = null,
        servingGrams = 100.0,
        servingDescription = "100 g",
        gramsPerCount = null,
        per100g = Nutrients(caloriesKcal = kcal, proteinG = 2.7, carbsG = 28.0, fatG = 0.3),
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

    private fun searchRepo(vararg hits: FoodModel): FoodSearchRepository {
        val repo = mockk<FoodSearchRepository>(relaxed = true)
        coEvery { repo.searchLocal(any(), any()) } returns
            hits.map { FoodSearchResult(it, SearchOrigin.LOCAL, 1.0) }
        return repo
    }

    private fun settings(ai: AiConfig) = FakeSettingsPreferences(AppPreferences(ai = ai))

    private fun viewModel(
        searchRepository: FoodSearchRepository = searchRepo(food()),
        aiConfig: AiConfig = AiConfig(enabled = false),
        provider: AiProvider = StubProvider(AiResult.Success("[]", 1)),
        key: String? = null,
        diary: DiaryRepository = mockk(relaxed = true),
    ): VoiceLogViewModel {
        val repository = AiSettingsRepository(settings(aiConfig), FakeKeyStore(key))
        val service = AiService(repository, provider, AiFoodResolver(searchRepository))
        return VoiceLogViewModel(
            searchRepository = searchRepository,
            diaryRepository = diary,
            clock = clock,
            aiService = service,
            aiSettings = repository,
            savedStateHandle = SavedStateHandle(mapOf("date" to "2024-12-02", "meal" to "Lunch")),
        )
    }

    @Test
    fun `ai off produces the deterministic parse and no network call`() = runTest {
        val provider = StubProvider(AiResult.Success("[]", 1))
        val vm = viewModel(provider = provider)

        vm.setInput("200g boiled rice and 2 eggs")
        vm.parse()

        val mentions = vm.state.value.mentions
        val expected = VoiceFoodParser.parse("200g boiled rice and 2 eggs")
        assertThat(mentions.map { it.mention.query }).isEqualTo(expected.map { it.query })
        assertThat(mentions.map { it.grams }).isEqualTo(
            expected.map { it.grams ?: it.quantity?.times(100.0) ?: 100.0 },
        )
        assertThat(vm.state.value.aiUsed).isFalse()
        assertThat(vm.state.value.aiAvailable).isFalse()
        assertThat(provider.calls).isEqualTo(0)
    }

    @Test
    fun `ai failure falls back to the deterministic parse with a notice`() = runTest {
        val provider = StubProvider(
            AiResult.Failure(com.voidstack.fitness.domain.ai.AiErrorKind.TIMEOUT),
        )
        val vm = viewModel(
            aiConfig = AiConfig(
                enabled = true,
                baseUrl = "https://example.invalid/v1",
                textModel = "m",
                visionModel = "m",
            ),
            provider = provider,
            key = "sk-test",
        )

        vm.setInput("200g boiled rice")
        vm.parse()

        assertThat(vm.state.value.mentions).isNotEmpty()
        assertThat(vm.state.value.aiUsed).isFalse()
        assertThat(vm.state.value.notice).contains("offline parser")
        assertThat(provider.calls).isEqualTo(1)
    }

    @Test
    fun `blank input clears mentions without resolving`() = runTest {
        val vm = viewModel()
        vm.setInput("   ")
        vm.parse()

        assertThat(vm.state.value.mentions).isEmpty()
        assertThat(vm.state.value.resolving).isFalse()
    }

    @Test
    fun `logging writes one diary row per included match`() = runTest {
        val diary = mockk<DiaryRepository>(relaxed = true)
        val vm = viewModel(diary = diary)

        vm.setInput("200g boiled rice")
        vm.parse()
        vm.log()

        coVerify(exactly = 1) {
            diary.logFood(
                date = any(),
                meal = any(),
                portion = any(),
                food = any(),
                timestamp = any(),
                now = any(),
            )
        }
        assertThat(vm.state.value.saved).isTrue()
    }

    @Test
    fun `an unmatched mention without an estimate cannot be saved`() = runTest {
        val vm = viewModel(searchRepository = searchRepo())

        vm.setInput("200g unobtainium")
        vm.parse()

        assertThat(vm.state.value.mentions.single().saveable).isFalse()
        assertThat(vm.state.value.readyToSave).isFalse()
    }

    @Test
    fun `total calories come from the matched food`() = runTest {
        val vm = viewModel()

        vm.setInput("200g boiled rice")
        vm.parse()

        assertThat(vm.state.value.totalCalories).isWithin(0.5).of(260.0)
    }

    @Test
    fun `grams field can be cleared and retyped without snapping back`() = runTest {
        val vm = viewModel()
        vm.setInput("200g boiled rice")
        vm.parse()
        assertThat(vm.state.value.mentions.single().grams).isEqualTo(200.0)

        vm.setGramsInput(0, "")
        assertThat(vm.state.value.mentions.single().gramsInput).isEmpty()
        assertThat(vm.state.value.mentions.single().gramsError).isNotNull()
        assertThat(vm.state.value.readyToSave).isFalse()

        vm.setGramsInput(0, "1")
        assertThat(vm.state.value.mentions.single().gramsInput).isEqualTo("1")
        assertThat(vm.state.value.mentions.single().grams).isEqualTo(1.0)
        assertThat(vm.state.value.mentions.single().gramsError).isNull()

        vm.setGramsInput(0, "18")
        assertThat(vm.state.value.mentions.single().gramsInput).isEqualTo("18")
        assertThat(vm.state.value.mentions.single().grams).isEqualTo(18.0)
        assertThat(vm.state.value.readyToSave).isTrue()

        // Zero is kept as typed and flagged — it is never rewritten to 1.
        vm.setGramsInput(0, "0")
        assertThat(vm.state.value.mentions.single().gramsInput).isEqualTo("0")
        assertThat(vm.state.value.mentions.single().grams).isEqualTo(0.0)
        assertThat(vm.state.value.mentions.single().gramsError).isNotNull()
        assertThat(vm.state.value.readyToSave).isFalse()
    }
}
