package com.voidstack.fitness.ai

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.data.search.FoodSearchRepository
import com.voidstack.fitness.domain.ai.AiConfig
import com.voidstack.fitness.domain.ai.AiEndpoint
import com.voidstack.fitness.domain.ai.AiErrorKind
import com.voidstack.fitness.domain.ai.AiProvider
import com.voidstack.fitness.domain.ai.AiRequest
import com.voidstack.fitness.domain.ai.AiResult
import com.voidstack.fitness.domain.parse.VoiceFoodParser
import com.voidstack.fitness.testing.FakeSettingsPreferences
import com.voidstack.fitness.testing.MainDispatcherRule
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

/**
 * The fallback contract, from the outside.
 *
 * Every test here is one shape of "AI did not help" and asserts that the result
 * is exactly what the app would have produced before the AI layer existed.
 */
class AiServiceTest {

    @get:Rule
    val main = MainDispatcherRule()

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

    private fun prefs(configure: (AiConfig) -> AiConfig = { it }): FakeSettingsPreferences {
        val base = AiConfig(
            enabled = true,
            baseUrl = "https://example.invalid/v1",
            textModel = "test-model",
            visionModel = "test-vision",
        )
        return FakeSettingsPreferences(
            com.voidstack.fitness.data.AppPreferences(ai = configure(base)),
        )
    }

    private fun service(
        prefs: FakeSettingsPreferences,
        provider: AiProvider,
        key: String? = "sk-test",
    ): AiService {
        val repository = AiSettingsRepository(prefs, FakeKeyStore(key))
        return AiService(repository, provider, AiFoodResolver(mockk<FoodSearchRepository>(relaxed = true)))
    }

    @Test
    fun `ai off returns the deterministic parser and makes no call`() = runTest {
        val provider = StubProvider(AiResult.Success("[]", 1))
        val svc = service(prefs { it.copy(enabled = false) }, provider)

        val result = svc.analyzeText("200g rice and 2 eggs")

        assertThat(result).isInstanceOf(AiService.FoodLogResult.Fallback::class.java)
        val fallback = result as AiService.FoodLogResult.Fallback
        assertThat(fallback.mentions).isEqualTo(VoiceFoodParser.parse("200g rice and 2 eggs"))
        assertThat(fallback.notice).isNull()
        assertThat(provider.calls).isEqualTo(0)
    }

    @Test
    fun `missing key on a hosted provider falls back with a notice`() = runTest {
        val provider = StubProvider(AiResult.Success("[]", 1))
        val svc = service(prefs(), provider, key = null)

        val result = svc.analyzeText("200g rice") as AiService.FoodLogResult.Fallback

        assertThat(result.notice).contains("offline parser")
        assertThat(provider.calls).isEqualTo(0)
    }

    @Test
    fun `timeout falls back to the parser`() = runTest {
        val provider = StubProvider(AiResult.Failure(AiErrorKind.TIMEOUT))
        val svc = service(prefs(), provider)

        val result = svc.analyzeText("200g rice") as AiService.FoodLogResult.Fallback

        assertThat(result.mentions).isEqualTo(VoiceFoodParser.parse("200g rice"))
        assertThat(result.notice).contains("Could not reach")
    }

    @Test
    fun `rate limit falls back with its own sentence`() = runTest {
        val provider = StubProvider(AiResult.Failure(AiErrorKind.RATE_LIMITED))
        val svc = service(prefs(), provider)

        val result = svc.analyzeText("200g rice") as AiService.FoodLogResult.Fallback

        assertThat(result.notice).contains("rate limited")
    }

    @Test
    fun `an unreadable model answer falls back`() = runTest {
        val provider = StubProvider(AiResult.Success("I don't know.", 3))
        val svc = service(prefs(), provider)

        val result = svc.analyzeText("200g rice") as AiService.FoodLogResult.Fallback

        assertThat(result.mentions).isEqualTo(VoiceFoodParser.parse("200g rice"))
        assertThat(result.notice).contains("unreadable")
    }

    @Test
    fun `a good model answer produces review items`() = runTest {
        val provider = StubProvider(
            AiResult.Success("""[{"query":"rice","grams":200}]""", 12),
        )
        val svc = service(prefs(), provider)

        val result = svc.analyzeText("200g rice")

        assertThat(result).isInstanceOf(AiService.FoodLogResult.Ai::class.java)
        val ai = result as AiService.FoodLogResult.Ai
        assertThat(ai.analysis.items).hasSize(1)
        assertThat(ai.analysis.items.single().draft.query).isEqualTo("rice")
        assertThat(provider.calls).isEqualTo(1)
    }

    @Test
    fun `photo analysis is null when vision is not configured`() = runTest {
        val provider = StubProvider(AiResult.Success("[]", 1))
        val svc = service(prefs { it.copy(visionModel = "") }, provider)

        assertThat(svc.analyzePhoto("base64")).isNull()
        assertThat(provider.calls).isEqualTo(0)
    }

    @Test
    fun `photo analysis is null when AI is off`() = runTest {
        val provider = StubProvider(AiResult.Success("[]", 1))
        val svc = service(prefs { it.copy(enabled = false) }, provider)

        assertThat(svc.analyzePhoto("base64")).isNull()
    }

    @Test
    fun `coach reply reports not configured when AI is off`() = runTest {
        val provider = StubProvider(AiResult.Success("hi", 1))
        val svc = service(prefs { it.copy(enabled = false) }, provider)

        val result = svc.coachReply("{}", emptyList(), "how am I doing?")

        assertThat((result as AiResult.Failure).kind).isEqualTo(AiErrorKind.NOT_CONFIGURED)
        assertThat(provider.calls).isEqualTo(0)
    }

    @Test
    fun `test connection works without the master toggle`() = runTest {
        // A user should be able to verify a key before switching AI on.
        val provider = StubProvider(AiResult.Success("pong", 25))
        val svc = service(prefs { it.copy(enabled = false) }, provider)

        val result = svc.testConnection()

        assertThat(result).isInstanceOf(AiResult.Success::class.java)
        assertThat(provider.calls).isEqualTo(1)
    }

    @Test
    fun `test connection reports not configured with a blank url`() = runTest {
        val provider = StubProvider(AiResult.Success("pong", 25))
        val svc = service(prefs { it.copy(baseUrl = "", textModel = "") }, provider)

        val result = svc.testConnection()

        assertThat((result as AiResult.Failure).kind).isEqualTo(AiErrorKind.NOT_CONFIGURED)
    }

    @Test
    fun `a local server probes without a key`() = runTest {
        val provider = StubProvider(AiResult.Success("pong", 15))
        val prefs = FakeSettingsPreferences(
            com.voidstack.fitness.data.AppPreferences(
                ai = AiConfig(
                    enabled = true,
                    baseUrl = "http://127.0.0.1:11434/v1",
                    textModel = "llama3.2",
                    visionModel = "llava",
                ),
            ),
        )
        val repository = AiSettingsRepository(prefs, FakeKeyStore(null))
        val svc = AiService(repository, provider, AiFoodResolver(mockk(relaxed = true)))

        val result = svc.testConnection()

        assertThat(result).isInstanceOf(AiResult.Success::class.java)
        assertThat(provider.calls).isEqualTo(1)
    }
}
