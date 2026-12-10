package com.voidstack.fitness.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.domain.ai.AiConfig
import com.voidstack.fitness.domain.ai.AiErrorKind
import com.voidstack.fitness.domain.ai.AiProviderPreset
import com.voidstack.fitness.domain.ai.AiResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

/** The result of the "Test Connection" probe, ready to render. */
data class ConnectionProbe(
    val running: Boolean = false,
    val success: Boolean = false,
    val latencyMs: Long = 0,
    val statusLine: String = "",
    val detail: String? = null,
)

/** Screen state for AI settings. */
data class AiSettingsState(
    val loaded: Boolean = false,
    val enabled: Boolean = false,
    val presetId: String = AiProviderPreset.OPENROUTER.id,
    val baseUrl: String = AiProviderPreset.OPENROUTER.baseUrl,
    val textModel: String = AiProviderPreset.OPENROUTER.defaultTextModel,
    val visionModel: String = AiProviderPreset.OPENROUTER.defaultVisionModel,
    val apiKeyPresent: Boolean = false,
    /** Masked key shown in the field; the real key never enters the state. */
    val apiKeyMask: String = "",
    val showKey: Boolean = false,
    /** A key the user typed but has not saved yet. Cleared on save. */
    val pendingKey: String = "",
    val saving: Boolean = false,
    val probe: ConnectionProbe = ConnectionProbe(),
    val message: String? = null,
    val localServer: Boolean = false,
) {
    val preset: AiProviderPreset? get() = AiProviderPreset.fromId(presetId)

    /** Mirrors [AiConfig.textReady] so the screen can gate "Test Connection". */
    val canTest: Boolean
        get() = baseUrl.isNotBlank() &&
            textModel.isNotBlank() &&
            (apiKeyPresent || pendingKey.isNotBlank() || localServer)

    /** Photo scan and vision label need a distinct model id. */
    val visionReady: Boolean get() = canTest && visionModel.isNotBlank()
}

/**
 * State and actions for the optional BYOK settings screen.
 *
 * The key handling is the delicate part. Three rules:
 *
 *  1. A stored key is never read back into the UI — the field shows a fixed mask,
 *     and [AiSettingsState.pendingKey] only ever holds *new* input.
 *  2. Turning the master toggle on with no usable key is refused with a message,
 *     because a switch that silently does nothing is worse than a disabled one.
 *  3. Every settings write is serialised by a mutex, so two rapid field edits
 *     cannot both read the old config and clobber each other.
 */
@HiltViewModel
class AiSettingsViewModel @Inject constructor(
    private val repository: AiSettingsRepository,
    private val service: AiService,
) : ViewModel() {

    private val mutex = Mutex()
    private val local = MutableStateFlow(LocalEdits())
    private val messages = MutableStateFlow<String?>(null)
    private val probe = MutableStateFlow(ConnectionProbe())
    private var probeJob: Job? = null

    val state: StateFlow<AiSettingsState> = combine(
        repository.config,
        local,
        messages,
        probe,
    ) { config, edits, message, connection ->
        AiSettingsState(
            loaded = true,
            enabled = config.enabled,
            presetId = config.presetId,
            baseUrl = edits.baseUrl ?: config.baseUrl,
            textModel = edits.textModel ?: config.textModel,
            visionModel = edits.visionModel ?: config.visionModel,
            apiKeyPresent = config.apiKeyPresent,
            apiKeyMask = if (config.apiKeyPresent) MASK else "",
            showKey = edits.showKey,
            pendingKey = edits.pendingKey,
            saving = edits.saving,
            probe = connection,
            message = message,
            localServer = AiConfig.isLocalUrl(config.baseUrl),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AiSettingsState(),
    )

    // ---------------------------------------------------------------- edits

    fun setEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val config = repository.current()
            if (enabled && !config.keySatisfied() && local.value.pendingKey.isBlank()) {
                messages.value = "Add an API key first — or point the base URL at a local server."
                return@launch
            }
            mutex.withLock { repository.setEnabled(enabled) }
            messages.value = if (enabled) {
                "AI features unlocked. Every one still has an offline fallback."
            } else {
                "AI features off. Everything keeps working offline."
            }
        }
    }

    fun applyPreset(preset: AiProviderPreset) {
        viewModelScope.launch {
            mutex.withLock { repository.applyPreset(preset) }
            local.update { it.copy(baseUrl = null, textModel = null, visionModel = null) }
            messages.value = "${preset.label} preset applied. Check the model ids."
        }
    }

    fun setBaseUrl(value: String) {
        local.update { it.copy(baseUrl = value.trim()) }
        probe.value = ConnectionProbe()
    }

    fun setTextModel(value: String) {
        local.update { it.copy(textModel = value.trim()) }
    }

    fun setVisionModel(value: String) {
        local.update { it.copy(visionModel = value.trim()) }
    }

    fun setPendingKey(value: String) {
        local.update { it.copy(pendingKey = value.trim()) }
        probe.value = ConnectionProbe()
    }

    fun toggleShowKey() {
        local.update { it.copy(showKey = !it.showKey) }
    }

    /** Persists URL and model edits. Called from the Save button and on focus loss. */
    fun saveFields() {
        viewModelScope.launch {
            local.update { it.copy(saving = true) }
            mutex.withLock {
                val current = repository.current()
                val edits = local.value
                repository.save(
                    current.copy(
                        baseUrl = edits.baseUrl ?: current.baseUrl,
                        textModel = edits.textModel ?: current.textModel,
                        visionModel = edits.visionModel ?: current.visionModel,
                        // Keep the preset chip honest when the user hand-edits the
                        // URL to something that is not a known provider.
                        presetId = AiProviderPreset.fromBaseUrl(edits.baseUrl ?: current.baseUrl)?.id
                            ?: current.presetId,
                    ),
                )
            }
            local.update { it.copy(baseUrl = null, textModel = null, visionModel = null, saving = false) }
            messages.value = "Saved."
        }
    }

    fun saveKey() {
        viewModelScope.launch {
            val key = local.value.pendingKey
            if (key.isBlank()) {
                messages.value = "Type a key first."
                return@launch
            }
            val saved = repository.saveApiKey(key)
            local.update { it.copy(pendingKey = "", showKey = false) }
            messages.value = if (saved) {
                "API key stored, encrypted with the Android Keystore."
            } else {
                "Could not store the key in the Keystore on this device."
            }
        }
    }

    fun clearKey() {
        viewModelScope.launch {
            repository.clearApiKey()
            local.update { it.copy(pendingKey = "", showKey = false) }
            messages.value = "API key removed."
        }
    }

    /**
     * Runs the connection probe.
     *
     * Fields are saved first so the probe tests exactly what would be used later;
     * probing unsaved edits would report a success the app cannot reproduce.
     */
    fun testConnection() {
        if (probe.value.running) return
        probeJob?.cancel()
        probeJob = viewModelScope.launch {
            local.update { it.copy(saving = true) }
            mutex.withLock {
                val current = repository.current()
                val edits = local.value
                repository.save(
                    current.copy(
                        baseUrl = edits.baseUrl ?: current.baseUrl,
                        textModel = edits.textModel ?: current.textModel,
                        visionModel = edits.visionModel ?: current.visionModel,
                    ),
                )
                val pending = edits.pendingKey
                if (pending.isNotBlank()) repository.saveApiKey(pending)
            }
            local.update {
                it.copy(baseUrl = null, textModel = null, visionModel = null, pendingKey = "", saving = false)
            }

            probe.update { ConnectionProbe(running = true) }
            val result = runCatching { service.testConnection() }.getOrElse {
                AiResult.Failure(AiErrorKind.OFFLINE)
            }
            probe.value = when (result) {
                is AiResult.Success -> ConnectionProbe(
                    running = false,
                    success = true,
                    latencyMs = result.latencyMs,
                    statusLine = "Connected in ${result.latencyMs} ms",
                    detail = result.model?.let { model -> "Model: $model" },
                )
                is AiResult.Failure -> ConnectionProbe(
                    running = false,
                    success = false,
                    statusLine = result.userMessage,
                    detail = result.detail,
                )
            }
        }
    }

    fun consumeMessage() = messages.update { null }

    /** Non-secret edits pending save. Null means "use the persisted value". */
    private data class LocalEdits(
        val baseUrl: String? = null,
        val textModel: String? = null,
        val visionModel: String? = null,
        val pendingKey: String = "",
        val showKey: Boolean = false,
        val saving: Boolean = false,
    )

    private companion object {
        /** Fixed-width mask; the real key length is not leaked either. */
        const val MASK = "••••••••••••"
    }
}
