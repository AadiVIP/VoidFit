package com.voidstack.fitness.ai

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.data.search.FoodSearchRepository
import com.voidstack.fitness.domain.ai.AiEndpoint
import com.voidstack.fitness.domain.ai.AiErrorKind
import com.voidstack.fitness.domain.ai.AiProvider
import com.voidstack.fitness.domain.ai.AiProviderPreset
import com.voidstack.fitness.domain.ai.AiRequest
import com.voidstack.fitness.domain.ai.AiResult
import com.voidstack.fitness.testing.FakeSettingsPreferences
import com.voidstack.fitness.testing.MainDispatcherRule
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Rule
import org.junit.Test

/** In-memory keystore: same contract, no Android Keystore behind it. */
private class FakeKeyStore(private var stored: String? = null) : SecureKeyStore {
    override fun hasKey(): Boolean = stored != null
    override fun read(): String? = stored
    override fun write(key: String?) {
        stored = key?.takeIf { it.isNotBlank() }
    }
}

/** One canned answer for the probe. */
private class FakeProvider(
    private val result: AiResult = AiResult.Success("pong", latencyMs = 42),
    private val onCall: (AiEndpoint, AiRequest) -> Unit = { _, _ -> },
) : AiProvider {
    var calls = 0
        private set

    override suspend fun complete(endpoint: AiEndpoint, request: AiRequest): AiResult {
        calls++
        onCall(endpoint, request)
        return result
    }
}

/**
 * Settings behaviour: the toggle refuses to lie, presets prefill, and the key is
 * never read back into screen state.
 *
 * The screen state is a `stateIn(WhileSubscribed)` flow, so every test collects
 * it in the background — reading `.value` without a subscriber would only ever
 * see the initial value and silently pass a broken screen.
 */
class AiSettingsViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val preferences = FakeSettingsPreferences()
    private val secureStore = FakeKeyStore()
    private val repository = AiSettingsRepository(preferences, secureStore)
    private val provider = FakeProvider()
    private val service = AiService(repository, provider, AiFoodResolver(mockk<FoodSearchRepository>(relaxed = true)))

    private val collectors = CoroutineScope(Dispatchers.Unconfined)

    @After
    fun tearDown() {
        collectors.cancel()
    }

    private fun viewModel(): AiSettingsViewModel =
        AiSettingsViewModel(repository, service)

    /** Starts collecting the state so `WhileSubscribed` actually upstreams. */
    private fun AiSettingsViewModel.collecting(): AiSettingsViewModel {
        collectors.launch { state.collect {} }
        return this
    }

    @Test
    fun `default state is off and not ready`() = runTest {
        val state = viewModel().collecting().state.value
        assertThat(state.enabled).isFalse()
        assertThat(state.apiKeyPresent).isFalse()
        assertThat(state.canTest).isFalse()
        assertThat(state.visionReady).isFalse()
    }

    @Test
    fun `enabling without a key is refused with a message`() = runTest {
        val vm = viewModel().collecting()
        vm.setEnabled(true)

        assertThat(vm.state.value.enabled).isFalse()
        assertThat(vm.state.value.message).contains("API key")
    }

    @Test
    fun `enabling with a stored key works`() = runTest {
        secureStore.write("sk-abc")
        val vm = viewModel().collecting()
        vm.setEnabled(true)

        assertThat(vm.state.value.enabled).isTrue()
        assertThat(vm.state.value.message).contains("offline fallback")
    }

    @Test
    fun `enabling a keyless local server works`() = runTest {
        val vm = viewModel().collecting()
        vm.applyPreset(AiProviderPreset.OLLAMA)
        vm.setEnabled(true)

        assertThat(vm.state.value.enabled).isTrue()
        assertThat(vm.state.value.localServer).isTrue()
    }

    @Test
    fun `a stored key is masked and never surfaced`() = runTest {
        secureStore.write("sk-super-secret")
        val vm = viewModel().collecting()

        val state = vm.state.value
        assertThat(state.apiKeyPresent).isTrue()
        assertThat(state.apiKeyMask).isNotEmpty()
        assertThat(state.pendingKey).isEmpty()
        // The real key must not appear anywhere in the rendered state.
        assertThat(state.toString()).doesNotContain("sk-super-secret")
    }

    @Test
    fun `saving a key stores it encrypted and clears the pending field`() = runTest {
        val vm = viewModel().collecting()
        vm.setPendingKey("  sk-new  ")
        vm.saveKey()

        assertThat(secureStore.read()).isEqualTo("sk-new")
        assertThat(vm.state.value.pendingKey).isEmpty()
        assertThat(secureStore.hasKey()).isTrue()
    }

    @Test
    fun `saving a blank key is refused`() = runTest {
        val vm = viewModel().collecting()
        vm.saveKey()
        assertThat(vm.state.value.message).contains("Type a key")
        assertThat(secureStore.hasKey()).isFalse()
    }

    @Test
    fun `clearing the key removes it from the store`() = runTest {
        secureStore.write("sk-abc")
        val vm = viewModel().collecting()
        vm.clearKey()

        assertThat(secureStore.hasKey()).isFalse()
    }

    @Test
    fun `applying a preset swaps url and models`() = runTest {
        val vm = viewModel().collecting()
        vm.applyPreset(AiProviderPreset.NVIDIA_NIM)

        val state = vm.state.value
        assertThat(state.baseUrl).isEqualTo(AiProviderPreset.NVIDIA_NIM.baseUrl)
        assertThat(state.textModel).isEqualTo(AiProviderPreset.NVIDIA_NIM.defaultTextModel)
        assertThat(state.visionModel).isEqualTo(AiProviderPreset.NVIDIA_NIM.defaultVisionModel)
        assertThat(state.presetId).isEqualTo(AiProviderPreset.NVIDIA_NIM.id)
    }

    @Test
    fun `editing fields updates state before saving`() = runTest {
        val vm = viewModel().collecting()
        vm.setBaseUrl("https://example.invalid/v1")
        vm.setTextModel("my-model")
        vm.setVisionModel("my-vision")

        assertThat(vm.state.value.baseUrl).isEqualTo("https://example.invalid/v1")
        assertThat(vm.state.value.textModel).isEqualTo("my-model")
        assertThat(vm.state.value.visionModel).isEqualTo("my-vision")
    }

    @Test
    fun `saving fields persists them and marks ready with a key`() = runTest {
        secureStore.write("sk-abc")
        val vm = viewModel().collecting()
        vm.setBaseUrl("https://example.invalid/v1")
        vm.setTextModel("my-model")
        vm.saveFields()

        val saved = repository.current()
        assertThat(saved.baseUrl).isEqualTo("https://example.invalid/v1")
        assertThat(saved.textModel).isEqualTo("my-model")
        assertThat(vm.state.value.canTest).isTrue()
    }

    @Test
    fun `test connection reports success and latency`() = runTest {
        secureStore.write("sk-abc")
        val vm = viewModel().collecting()
        vm.testConnection()

        val probe = vm.state.value.probe
        assertThat(probe.running).isFalse()
        assertThat(probe.success).isTrue()
        assertThat(probe.statusLine).contains("42")
        assertThat(provider.calls).isEqualTo(1)
    }

    @Test
    fun `test connection surfaces the failure kind`() = runTest {
        secureStore.write("sk-abc")
        val failing = AiService(
            repository,
            FakeProvider(AiResult.Failure(AiErrorKind.UNAUTHORIZED)),
            AiFoodResolver(mockk(relaxed = true)),
        )
        val vm = AiSettingsViewModel(repository, failing).collecting()
        vm.testConnection()

        val probe = vm.state.value.probe
        assertThat(probe.success).isFalse()
        assertThat(probe.statusLine).contains("401")
    }

    @Test
    fun `test connection saves pending edits before probing`() = runTest {
        var seen: AiEndpoint? = null
        val capturing = AiService(
            repository,
            FakeProvider(onCall = { endpoint, _ -> seen = endpoint }),
            AiFoodResolver(mockk(relaxed = true)),
        )
        val vm = AiSettingsViewModel(repository, capturing).collecting()
        vm.setBaseUrl("https://example.invalid/v1")
        vm.setTextModel("typo-model")
        vm.setPendingKey("sk-typed")
        vm.testConnection()

        assertThat(seen!!.normalizedBaseUrl).isEqualTo("https://example.invalid/v1")
        assertThat(seen!!.apiKey).isEqualTo("sk-typed")
        assertThat(secureStore.read()).isEqualTo("sk-typed")
    }

    @Test
    fun `test connection is skipped when nothing is configured`() = runTest {
        val vm = viewModel().collecting()
        vm.setBaseUrl("")
        vm.setTextModel("")
        // Save so the blank URL is persisted, then probe.
        vm.saveFields()
        vm.testConnection()
        assertThat(provider.calls).isEqualTo(0)
    }
}
