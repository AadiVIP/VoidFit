package com.voidstack.fitness.healthconnect

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.data.AppPreferences
import com.voidstack.fitness.data.HealthConnectSettings
import com.voidstack.fitness.testing.FakeSettingsPreferences
import com.voidstack.fitness.testing.FixedClock
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Debounced foreground sync: fires on resume, throttles, and skips safely. */
class HealthConnectForegroundSyncTest {

    private val clock = FixedClock(millis = 1_733_011_200_000)

    private fun manager(
        granted: Set<String> = setOf(HealthConnectPermissions.READ_WEIGHT),
    ): HealthConnectSyncManager {
        val manager = mockk<HealthConnectSyncManager>()
        coEvery { manager.grantedPermissions() } returns granted
        coEvery { manager.syncNow(background = false) } returns HealthConnectSyncReport(
            atMillis = clock.nowMillis(),
            sdkStatus = HealthConnectSdkStatus.AVAILABLE,
            enabled = true,
        )
        return manager
    }

    private fun prefs(enabled: Boolean = true) = FakeSettingsPreferences(
        AppPreferences(healthConnect = HealthConnectSettings(enabled = enabled)),
    )

    @Test
    fun `resume triggers a sync when due`() = runTest {
        val manager = manager()
        val sync = HealthConnectForegroundSync(
            preferences = prefs(),
            syncManager = manager,
            clock = clock,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        sync.onAppResumed()
        advanceUntilIdle()

        coVerify(exactly = 1) { manager.syncNow(background = false) }
    }

    @Test
    fun `resume within the cooldown is skipped`() = runTest {
        val manager = manager()
        val sync = HealthConnectForegroundSync(
            preferences = prefs(),
            syncManager = manager,
            clock = clock,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        sync.onAppResumed()
        advanceUntilIdle()
        coVerify(exactly = 1) { manager.syncNow(background = false) }

        // Four minutes fifty-nine later: still inside the five-minute window.
        clock.millis += 4 * 60_000L + 59_000L
        sync.onAppResumed()
        advanceUntilIdle()
        coVerify(exactly = 1) { manager.syncNow(background = false) }

        // Five minutes exactly: due again.
        clock.millis += 1_000L
        sync.onAppResumed()
        advanceUntilIdle()
        coVerify(exactly = 2) { manager.syncNow(background = false) }
    }

    @Test
    fun `sync is skipped when master sync is off`() = runTest {
        val manager = manager()
        val sync = HealthConnectForegroundSync(
            preferences = prefs(enabled = false),
            syncManager = manager,
            clock = clock,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        assertThat(sync.syncIfDue()).isFalse()
        coVerify(exactly = 0) { manager.syncNow(background = false) }
    }

    @Test
    fun `sync is skipped when no read permission is granted`() = runTest {
        val manager = manager(granted = emptySet())
        val sync = HealthConnectForegroundSync(
            preferences = prefs(),
            syncManager = manager,
            clock = clock,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        assertThat(sync.syncIfDue()).isFalse()

        // A write-only grant does not satisfy "at least one read permission".
        val writeOnly = manager(granted = setOf(HealthConnectPermissions.WEIGHT_WRITE))
        val sync2 = HealthConnectForegroundSync(
            preferences = prefs(),
            syncManager = writeOnly,
            clock = clock,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        assertThat(sync2.syncIfDue()).isFalse()
        coVerify(exactly = 0) { manager.syncNow(background = false) }
        coVerify(exactly = 0) { writeOnly.syncNow(background = false) }
    }

    @Test
    fun `revoked permission during the check does not throw`() = runTest {
        val manager = mockk<HealthConnectSyncManager>()
        coEvery { manager.grantedPermissions() } throws SecurityException("permission revoked")
        val sync = HealthConnectForegroundSync(
            preferences = prefs(),
            syncManager = manager,
            clock = clock,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        assertThat(sync.syncIfDue()).isFalse()
        coVerify(exactly = 0) { manager.syncNow(background = false) }
    }

    @Test
    fun `a failing sync is swallowed and still throttles the next resume`() = runTest {
        val manager = mockk<HealthConnectSyncManager>()
        coEvery { manager.grantedPermissions() } returns setOf(HealthConnectPermissions.READ_WEIGHT)
        coEvery { manager.syncNow(background = false) } throws IllegalStateException("sdk gone")
        val sync = HealthConnectForegroundSync(
            preferences = prefs(),
            syncManager = manager,
            clock = clock,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        assertThat(sync.syncIfDue()).isTrue()
        assertThat(sync.syncIfDue()).isFalse()
        coVerify(exactly = 1) { manager.syncNow(background = false) }
    }
}
