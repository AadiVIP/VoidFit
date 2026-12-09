package com.voidstack.fitness.fasting

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.domain.calc.FastingCalculator
import com.voidstack.fitness.domain.calc.FastingProtocol
import com.voidstack.fitness.domain.calc.FastingSession
import com.voidstack.fitness.testing.FixedClock
import com.voidstack.fitness.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Instant
import org.junit.After
import org.junit.Rule
import org.junit.Test

/**
 * Fasting ViewModel behaviour: selection, start/complete messages, and the
 * start/end edit guards.
 *
 * These deliberately use `runBlocking`, not `runTest`: the ViewModel owns a
 * one-second ticker, and a virtual-time test would keep advancing that timer
 * forever at cleanup. Real time never advances here because nothing waits.
 */
class FastingViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val clock = FixedClock(millis = 1_735_732_800_000) // 2025-01-02T00:00Z
    private val collectors = CoroutineScope(Dispatchers.Unconfined)

    @After
    fun tearDown() {
        collectors.cancel()
    }

    private class Harness(
        val vm: FastingViewModel,
        val repository: FastingRepository,
        val active: MutableStateFlow<FastingSession?>,
    )

    private fun harness(initial: FastingSession? = null): Harness {
        val active = MutableStateFlow(initial)
        val repository = mockk<FastingRepository>(relaxed = true)
        every { repository.active } returns active
        every { repository.history } returns flowOf(emptyList())
        every { repository.prompt } returns MutableStateFlow(null)
        coEvery { repository.start(any(), any()) } answers {
            FastingCalculator.start(
                firstArg(),
                Instant.fromEpochMilliseconds(secondArg()),
                "test-session",
            )
        }
        val vm = FastingViewModel(repository, clock)
        val job: Job = collectors.launch { vm.state.collect {} }
        check(job.isActive)
        return Harness(vm, repository, active)
    }

    @Test
    fun `preset selection updates both the protocol and the custom field`() = runBlocking {
        val h = harness()
        assertThat(h.vm.state.value.selected).isEqualTo(FastingProtocol.DEFAULT)

        h.vm.selectPreset(FastingProtocol.PRESETS[3]) // 20:4

        val state = h.vm.state.value
        assertThat(state.selected.fastingHours).isEqualTo(20.0)
        assertThat(state.selected.eatingHours).isEqualTo(4.0)
        assertThat(state.customHours).isEqualTo("20")
    }

    @Test
    fun `custom hours become a custom protocol and ignore out-of-range values`() = runBlocking {
        val h = harness()

        h.vm.setCustomHours("18.5")
        assertThat(h.vm.state.value.customHours).isEqualTo("18.5")
        assertThat(h.vm.state.value.selected.id).isEqualTo("custom")
        assertThat(h.vm.state.value.selected.fastingHours).isEqualTo(18.5)

        // 30 hours is outside the supported 1..23 range; the text remains but
        // the runnable protocol keeps the last valid selection (18.5 h).
        h.vm.setCustomHours("30")
        assertThat(h.vm.state.value.customHours).isEqualTo("30")
        assertThat(h.vm.state.value.selected.fastingHours).isEqualTo(18.5)
    }

    @Test
    fun `start uses the selected protocol at the current clock instant`() = runBlocking {
        val h = harness()
        h.vm.selectPreset(FastingProtocol.PRESETS[2]) // 18:6

        h.vm.start()

        coVerify {
            h.repository.start(
                match { it.fastingHours == 18.0 && it.eatingHours == 6.0 },
                clock.nowMillis(),
            )
        }
    }

    @Test
    fun `complete reports when there is no active fast`() = runBlocking {
        val h = harness()
        coEvery { h.repository.complete(any()) } returns false

        h.vm.complete()

        assertThat(h.vm.state.value.message).isEqualTo("No active fast")
        h.vm.consumeMessage()
        assertThat(h.vm.state.value.message).isNull()
    }

    @Test
    fun `start edit targets the active session and reports a rejected value`() = runBlocking {
        val session = FastingCalculator.start(
            FastingProtocol.DEFAULT,
            Instant.fromEpochMilliseconds(clock.nowMillis() - 60_000),
            "active-1",
        )
        val h = harness(initial = session)
        coEvery { h.repository.updateStart(any(), any()) } returns false

        h.vm.updateStart(clock.nowMillis() + 3_600_000)

        coVerify { h.repository.updateStart("active-1", clock.nowMillis() + 3_600_000) }
        assertThat(h.vm.state.value.message).isEqualTo("Start must be before the end")
    }

    @Test
    fun `end edit is a no-op without an active session`() = runBlocking {
        val h = harness(initial = null)

        h.vm.updateEnd(clock.nowMillis() + 3_600_000)

        coVerify(exactly = 0) { h.repository.updateEnd(any(), any()) }
        assertThat(h.vm.state.value.message).isNull()
    }

    @Test
    fun `hours label hides a trailing zero`() = runBlocking {
        val h = harness()
        assertThat(h.vm.hoursLabel(16.0)).isEqualTo("16 h")
        assertThat(h.vm.hoursLabel(16.5)).isEqualTo("16.5 h")
    }
}
