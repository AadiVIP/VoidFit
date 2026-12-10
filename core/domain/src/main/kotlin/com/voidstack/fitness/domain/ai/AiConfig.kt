package com.voidstack.fitness.domain.ai

/**
 * The five one-tap providers, plus the escape hatch.
 *
 * `defaultTextModel` and `defaultVisionModel` are *hints*, deliberately not
 * hard requirements: every provider renames its models on its own schedule and
 * shipping a stale literal that 404s would make "Test Connection" fail on a
 * correct key. The fields stay editable, and the hints are only used to prefill
 * an empty form.
 */
enum class AiProviderPreset(
    val id: String,
    val label: String,
    val baseUrl: String,
    val defaultTextModel: String,
    val defaultVisionModel: String,
    val hint: String,
) {
    OPENROUTER(
        id = "openrouter",
        label = "OpenRouter",
        baseUrl = "https://openrouter.ai/api/v1",
        defaultTextModel = "google/gemini-2.0-flash-001",
        defaultVisionModel = "google/gemini-2.0-flash-001",
        hint = "One key for most models. Free tiers exist for some models.",
    ),
    GEMINI(
        id = "gemini",
        label = "Google Gemini (OpenAI-compatible)",
        baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        defaultTextModel = "gemini-2.0-flash",
        defaultVisionModel = "gemini-2.0-flash",
        hint = "Uses Google AI Studio keys through the OpenAI compatibility layer.",
    ),
    NVIDIA_NIM(
        id = "nvidia",
        label = "NVIDIA NIM",
        baseUrl = "https://integrate.api.nvidia.com/v1",
        defaultTextModel = "meta/llama-3.1-70b-instruct",
        defaultVisionModel = "meta/llama-3.2-11b-vision-instruct",
        hint = "Hosted NIM endpoints. Free credits for NVIDIA developer accounts.",
    ),
    OPENAI(
        id = "openai",
        label = "OpenAI",
        baseUrl = "https://api.openai.com/v1",
        defaultTextModel = "gpt-4o-mini",
        defaultVisionModel = "gpt-4o-mini",
        hint = "Direct OpenAI keys. Billed per token by OpenAI.",
    ),
    OLLAMA(
        id = "ollama",
        label = "Local Ollama / Custom",
        baseUrl = "http://127.0.0.1:11434/v1",
        defaultTextModel = "llama3.2",
        defaultVisionModel = "llava",
        hint = "Runs on this device, a PC or a LAN box. No key needed on a local server.",
    ),
    ;

    companion object {
        fun fromId(id: String?): AiProviderPreset? = entries.firstOrNull { it.id == id }

        /**
         * Guesses the preset from a base URL so reopening settings highlights the
         * right chip. Returns null for a hand-edited URL, which is correct: the
         * "Custom" chip exists precisely for URLs that match nothing.
         */
        fun fromBaseUrl(baseUrl: String?): AiProviderPreset? {
            val normalized = baseUrl?.trim()?.trimEnd('/') ?: return null
            if (normalized.isEmpty()) return null
            return entries.firstOrNull { it.baseUrl.trimEnd('/') == normalized }
        }
    }
}

/**
 * What the user configured, minus the secret.
 *
 * The API key is intentionally **not** a field here: this object is what
 * non-secret layers (DataStore preferences, the UI state, diagnostics, the JSON
 * backup) are allowed to see. The key lives only in the Keystore-backed store and
 * is exposed as a boolean ([apiKeyPresent]) plus a one-shot read inside the
 * provider factory.
 */
data class AiConfig(
    val enabled: Boolean = false,
    val presetId: String = AiProviderPreset.OPENROUTER.id,
    val baseUrl: String = AiProviderPreset.OPENROUTER.baseUrl,
    val textModel: String = AiProviderPreset.OPENROUTER.defaultTextModel,
    val visionModel: String = AiProviderPreset.OPENROUTER.defaultVisionModel,
    /** True when a key is stored. The key itself is never in this object. */
    val apiKeyPresent: Boolean = false,
) {
    /** Master switch and the minimum needed to send a text request. */
    val textReady: Boolean
        get() = enabled && baseUrl.isNotBlank() && textModel.isNotBlank() && keySatisfied()

    /** Photo scan and vision-label fallback additionally need a vision model. */
    val visionReady: Boolean
        get() = textReady && visionModel.isNotBlank()

    val preset: AiProviderPreset? get() = AiProviderPreset.fromId(presetId)

    /**
     * A local server needs no key; a hosted one does. Rather than hard-coding a
     * loopback check, a missing key is accepted only when the URL is clearly
     * local, which keeps a half-typed hosted config from looking "ready".
     */
    fun keySatisfied(): Boolean = apiKeyPresent || isLocalUrl(baseUrl)

    companion object {
        fun isLocalUrl(baseUrl: String): Boolean {
            val url = baseUrl.trim().lowercase()
            return url.startsWith("http://127.0.0.1") ||
                url.startsWith("http://localhost") ||
                url.startsWith("http://10.0.2.2") ||
                url.startsWith("http://[::1]") ||
                url.startsWith("https://127.0.0.1") ||
                url.startsWith("https://localhost")
        }
    }
}

/** Applies a preset, keeping the key and the enable state. */
fun AiConfig.applying(preset: AiProviderPreset): AiConfig = copy(
    presetId = preset.id,
    baseUrl = preset.baseUrl,
    textModel = preset.defaultTextModel,
    visionModel = preset.defaultVisionModel,
)
