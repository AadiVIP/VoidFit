package com.voidstack.fitness.domain.ai

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Presets, readiness gating and the secret-free config contract. */
class AiConfigTest {

    @Test
    fun `default is off with no key`() {
        val config = AiConfig()
        assertThat(config.enabled).isFalse()
        assertThat(config.apiKeyPresent).isFalse()
        assertThat(config.textReady).isFalse()
        assertThat(config.visionReady).isFalse()
    }

    @Test
    fun `enabled with key and model is text ready`() {
        val config = AiConfig(
            enabled = true,
            baseUrl = "https://openrouter.ai/api/v1",
            textModel = "openai/gpt-4o-mini",
            visionModel = "openai/gpt-4o-mini",
            apiKeyPresent = true,
        )
        assertThat(config.textReady).isTrue()
        assertThat(config.visionReady).isTrue()
    }

    @Test
    fun `enabled without key is not ready for a hosted provider`() {
        val config = AiConfig(
            enabled = true,
            baseUrl = "https://openrouter.ai/api/v1",
            textModel = "openai/gpt-4o-mini",
            apiKeyPresent = false,
        )
        assertThat(config.textReady).isFalse()
    }

    @Test
    fun `a local server needs no key`() {
        val config = AiConfig(
            enabled = true,
            baseUrl = "http://127.0.0.1:11434/v1",
            textModel = "llama3.1",
            apiKeyPresent = false,
        )
        assertThat(config.textReady).isTrue()
        assertThat(config.keySatisfied()).isTrue()
    }

    @Test
    fun `vision readiness also requires a vision model`() {
        val config = AiConfig(
            enabled = true,
            baseUrl = "https://openrouter.ai/api/v1",
            textModel = "some/text-model",
            visionModel = "",
            apiKeyPresent = true,
        )
        assertThat(config.textReady).isTrue()
        assertThat(config.visionReady).isFalse()
    }

    @Test
    fun `disabled config is never ready even when fully filled`() {
        val config = AiConfig(
            enabled = false,
            baseUrl = "https://openrouter.ai/api/v1",
            textModel = "openai/gpt-4o-mini",
            visionModel = "openai/gpt-4o-mini",
            apiKeyPresent = true,
        )
        assertThat(config.textReady).isFalse()
        assertThat(config.visionReady).isFalse()
    }

    @Test
    fun `local url detection covers loopback and emulator host`() {
        assertThat(AiConfig.isLocalUrl("http://127.0.0.1:11434/v1")).isTrue()
        assertThat(AiConfig.isLocalUrl("http://localhost:11434/v1")).isTrue()
        assertThat(AiConfig.isLocalUrl("http://10.0.2.2:11434/v1")).isTrue()
        assertThat(AiConfig.isLocalUrl("http://[::1]:11434/v1")).isTrue()
        assertThat(AiConfig.isLocalUrl("https://openrouter.ai/api/v1")).isFalse()
        assertThat(AiConfig.isLocalUrl("http://my-lan-box:11434/v1")).isFalse()
    }

    @Test
    fun `applying a preset swaps url and model hints but keeps the switch`() {
        val before = AiConfig(
            enabled = true,
            presetId = AiProviderPreset.OPENROUTER.id,
            baseUrl = AiProviderPreset.OPENROUTER.baseUrl,
            textModel = "old-text",
            visionModel = "old-vision",
            apiKeyPresent = true,
        )

        val after = before.applying(AiProviderPreset.NVIDIA_NIM)

        assertThat(after.enabled).isTrue()
        assertThat(after.presetId).isEqualTo(AiProviderPreset.NVIDIA_NIM.id)
        assertThat(after.baseUrl).isEqualTo(AiProviderPreset.NVIDIA_NIM.baseUrl)
        assertThat(after.textModel).isEqualTo(AiProviderPreset.NVIDIA_NIM.defaultTextModel)
        assertThat(after.apiKeyPresent).isTrue()
    }

    @Test
    fun `every preset has an https base url except local`() {
        AiProviderPreset.entries
            .filter { it != AiProviderPreset.OLLAMA }
            .forEach { preset ->
                assertThat(preset.baseUrl).startsWith("https://")
            }
        assertThat(AiProviderPreset.OLLAMA.baseUrl).startsWith("http://127.0.0.1")
    }

    @Test
    fun `presets round-trip through id and base url`() {
        AiProviderPreset.entries.forEach { preset ->
            assertThat(AiProviderPreset.fromId(preset.id)).isEqualTo(preset)
        }
        assertThat(AiProviderPreset.fromBaseUrl(AiProviderPreset.OPENROUTER.baseUrl))
            .isEqualTo(AiProviderPreset.OPENROUTER)
        assertThat(AiProviderPreset.fromBaseUrl("https://example.invalid/v1")).isNull()
    }

    @Test
    fun `endpoint redacts the key in tostring`() {
        val endpoint = AiEndpoint("https://openrouter.ai/api/v1", "sk-secret-value")
        assertThat(endpoint.toString()).doesNotContain("sk-secret-value")
        assertThat(endpoint.toString()).contains("redacted")
    }

    @Test
    fun `endpoint normalises trailing slashes`() {
        assertThat(AiEndpoint("https://openrouter.ai/api/v1/", "k").normalizedBaseUrl)
            .isEqualTo("https://openrouter.ai/api/v1")
    }

    @Test
    fun `request requires a model and a message`() {
        val failures = runCatching {
            AiRequest(model = "", messages = listOf(AiMessage(AiRole.USER, "hi")))
        }
        assertThat(failures.isFailure).isTrue()

        val noMessages = runCatching { AiRequest(model = "m", messages = emptyList()) }
        assertThat(noMessages.isFailure).isTrue()
    }
}
