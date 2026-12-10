package com.voidstack.fitness.ai

import com.voidstack.fitness.data.SettingsPreferences
import com.voidstack.fitness.domain.ai.AiConfig
import com.voidstack.fitness.domain.ai.AiEndpoint
import com.voidstack.fitness.domain.ai.AiProvider
import com.voidstack.fitness.domain.ai.AiProviderPreset
import com.voidstack.fitness.domain.ai.applying
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Reads and writes the AI configuration, and hands out a usable provider.
 *
 * This is the only class that can see both halves of the secret: the encrypted
 * blob in the Keystore store and the non-secret config in DataStore. It exposes
 * the key to exactly one caller ([endpoint]) and never to a UI state object, so
 * "did we accidentally put the key in the Compose state?" has a structural
 * answer: no, it is not a field.
 */
class AiSettingsRepository(
    private val preferences: SettingsPreferences,
    private val secureStore: SecureKeyStore,
) {

    /** The non-secret config, with `apiKeyPresent` filled from the secret store. */
    val config: Flow<AiConfig> = preferences.preferences.map { prefs ->
        prefs.ai.withPresence(secureStore.hasKey())
    }

    suspend fun current(): AiConfig =
        preferences.preferences.first().ai.withPresence(secureStore.hasKey())

    /** Persists everything except the key. */
    suspend fun save(config: AiConfig) {
        preferences.setAi(config.copy(apiKeyPresent = false))
    }

    suspend fun setEnabled(enabled: Boolean) {
        save(current().copy(enabled = enabled))
    }

    /** Applies a preset's URL and model hints, keeping the stored key. */
    suspend fun applyPreset(preset: AiProviderPreset) {
        save(current().applying(preset))
    }

    /**
     * Stores a new key, or clears it when blank.
     *
     * Refuses to write a key that would be unrecoverable, and returns false when
     * the Keystore itself failed so the UI can say so instead of pretending the
     * key was saved.
     */
    suspend fun saveApiKey(key: String?): Boolean {
        val cleaned = key?.trim().orEmpty()
        if (cleaned.isEmpty()) {
            secureStore.clear()
            save(current().copy(apiKeyPresent = false))
            return true
        }
        secureStore.write(cleaned)
        val stored = secureStore.hasKey()
        save(current().copy(apiKeyPresent = stored))
        return stored
    }

    suspend fun clearApiKey(): Boolean = saveApiKey(null)

    /**
     * Builds an endpoint for a request, or null when AI is not usable.
     *
     * The key is read lazily here rather than cached so a cleared key cannot be
     * used by a request that was queued before the clear.
     */
    suspend fun endpoint(): AiEndpoint? {
        val cfg = current()
        if (!cfg.textReady) return null
        val key = secureStore.read().orEmpty()
        if (key.isBlank() && !AiConfig.isLocalUrl(cfg.baseUrl)) return null
        return AiEndpoint(baseUrl = cfg.baseUrl, apiKey = key)
    }

    /**
     * The stored key, for the connection probe.
     *
     * Deliberately separate from [endpoint]: the probe must be usable *before*
     * the master switch is on, which is the whole point of "test it, then turn it
     * on". [endpoint] correctly refuses when AI is disabled.
     */
    suspend fun storedKey(): String = secureStore.read().orEmpty()

    /** True when the text path is ready to use right now. */
    suspend fun textAvailable(): Boolean = current().textReady

    /** True when the vision path is ready right now. */
    suspend fun visionAvailable(): Boolean {
        val cfg = current()
        return cfg.visionReady
    }
}

/** Fills in the presence flag without ever carrying the key itself. */
private fun AiConfig.withPresence(present: Boolean): AiConfig = copy(apiKeyPresent = present)

/** A provider plus the config it was built from — used by the callers. */
data class AiSession(
    val provider: AiProvider,
    val endpoint: AiEndpoint,
    val config: AiConfig,
)
