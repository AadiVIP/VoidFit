package com.voidstack.fitness.healthconnect

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.data.AppPreferences
import com.voidstack.fitness.data.HealthConnectSettings
import com.voidstack.fitness.database.dao.SyncMetadataDao
import com.voidstack.fitness.testing.FakeSettingsPreferences
import com.voidstack.fitness.testing.FakeSyncMetadataDao
import com.voidstack.fitness.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * ViewModel transitions: SDK detection, permission results, toggle persistence
 * and the three outcomes of a manual sync (did work, nothing to do, refused).
 */
class HealthConnectSettingsViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private lateinit var manager: HealthConnectSyncManager
    private lateinit var preferences: FakeSettingsPreferences
    private lateinit var metadata: FakeSyncMetadataDao
    private lateinit var viewModel: HealthConnectSettingsViewModel

    @Before
    fun setUp() {
        manager = mockk(relaxed = true)
        preferences = FakeSettingsPreferences()
        metadata = FakeSyncMetadataDao()
        coEvery { manager.sdkStatus() } returns HealthConnectSdkStatus.AVAILABLE
        coEvery { manager.grantedPermissions() } returns setOf(
            HealthConnectPermissions.READ_STEPS,
            HealthConnectPermissions.NUTRITION_WRITE,
        )
        viewModel = HealthConnectSettingsViewModel(manager, preferences, metadata)
    }

    @Test
    fun `initial state reads sdk status and grants`() = runTest {
        val state = viewModel.state.first { it.sdkStatus != null }

        assertThat(state.sdkStatus).isEqualTo(HealthConnectSdkStatus.AVAILABLE)
        assertThat(state.granted).containsExactly(
            HealthConnectPermissions.READ_STEPS,
            HealthConnectPermissions.NUTRITION_WRITE,
        )
        assertThat(state.grantedCount).isEqualTo(2)
        assertThat(state.sdkAvailable).isTrue()
    }

    @Test
    fun `master switch persists through preferences`() = runTest {
        viewModel.setEnabled(true)

        val state = viewModel.state.first { it.settings.enabled }

        assertThat(state.settings.enabled).isTrue()
        assertThat(preferences.current.healthConnect.enabled).isTrue()
    }

    @Test
    fun `granular toggles persist independently`() = runTest {
        viewModel.setWorkouts(false)
        viewModel.setBackgroundSync(true)

        val state = viewModel.state.first {
            !it.settings.importWorkouts && it.settings.backgroundSync
        }

        assertThat(state.settings.syncNutrition).isTrue()
        assertThat(state.settings.importSteps).isTrue()
        assertThat(preferences.current.healthConnect.importWorkouts).isFalse()
        assertThat(preferences.current.healthConnect.backgroundSync).isTrue()
    }

    @Test
    fun `permission result updates the matrix and posts a message`() = runTest {
        viewModel.onPermissionsResult(
            setOf(
                HealthConnectPermissions.READ_STEPS,
                HealthConnectPermissions.BACKGROUND_READ,
            ),
        )

        val state = viewModel.state.first {
            it.granted.contains(HealthConnectPermissions.BACKGROUND_READ)
        }

        assertThat(state.message).contains("granted")
        assertThat(state.grantedCount).isEqualTo(1)
    }

    @Test
    fun `empty permission result explains the refusal`() = runTest {
        viewModel.onPermissionsResult(emptySet())

        val state = viewModel.state.first { it.message != null }

        assertThat(state.message).contains("not granted")
    }

    @Test
    fun `sync now exposes the report and a completion message`() = runTest {
        coEvery { manager.syncNow(any()) } returns HealthConnectSyncReport(
            atMillis = 1_000L,
            sdkStatus = HealthConnectSdkStatus.AVAILABLE,
            enabled = true,
            pushedNutrition = 2,
            importedWorkouts = 1,
            importedStepDays = 1,
        )

        viewModel.syncNow()

        val state = viewModel.state.first { it.report != null && !it.syncing }

        assertThat(state.report!!.pushedNutrition).isEqualTo(2)
        assertThat(state.report!!.didAnything).isTrue()
        assertThat(state.message).isEqualTo("Sync complete.")
    }

    @Test
    fun `nothing-to-sync report has its own message`() = runTest {
        coEvery { manager.syncNow(any()) } returns HealthConnectSyncReport(
            atMillis = 1_000L,
            sdkStatus = HealthConnectSdkStatus.AVAILABLE,
            enabled = true,
        )

        viewModel.syncNow()

        val state = viewModel.state.first { it.report != null && !it.syncing }

        assertThat(state.message).isEqualTo("Nothing new to sync.")
    }

    @Test
    fun `skipped sync surfaces the reason instead of a generic error`() = runTest {
        coEvery { manager.syncNow(any()) } returns HealthConnectSyncReport(
            atMillis = 1_000L,
            sdkStatus = HealthConnectSdkStatus.UNAVAILABLE,
            enabled = true,
            skippedReason = "Health Connect is not available on this device.",
        )

        viewModel.syncNow()

        val state = viewModel.state.first { it.report != null && !it.syncing }

        assertThat(state.message).contains("not available")
    }

    @Test
    fun `thrown sync failure resets the progress flag`() = runTest {
        coEvery { manager.syncNow(any()) } throws SecurityException("denied")

        viewModel.syncNow()

        val state = viewModel.state.first { it.message?.contains("Sync failed") == true }

        assertThat(state.syncing).isFalse()
        assertThat(state.message).contains("denied")
    }

    @Test
    fun `persisted counters are exposed to the screen`() = runTest {
        metadata.set(SyncMetadataDao.KEY_HC_LAST_PUSHED, "4", 1_000L)
        metadata.set(SyncMetadataDao.KEY_HC_LAST_IMPORTED, "7", 1_000L)
        metadata.set(SyncMetadataDao.KEY_HC_LAST_DELETED, "2", 1_000L)
        metadata.set(SyncMetadataDao.KEY_HC_LAST_SYNC_AT, "123456", 1_000L)
        metadata.set(SyncMetadataDao.KEY_HC_LAST_ERROR, "Old failure", 1_000L)

        val state = viewModel.state.first { it.lastPushed == 4 }

        assertThat(state.lastImported).isEqualTo(7)
        assertThat(state.lastDeleted).isEqualTo(2)
        assertThat(state.lastSyncAt).isEqualTo(123_456L)
        assertThat(state.errorText).isEqualTo("Old failure")
    }

    @Test
    fun `disabled master still reports settings to the screen`() = runTest {
        preferences.setHealthConnect(HealthConnectSettings(enabled = false))

        val state = viewModel.state.first { !it.settings.enabled }

        assertThat(state.settings.enabled).isFalse()
        assertThat(state.errorText).isNull()
    }

    @Test
    fun `initial app preferences are preserved when only one toggle changes`() = runTest {
        preferences.setHealthConnect(
            HealthConnectSettings(
                enabled = true,
                syncNutrition = false,
                syncWater = false,
                syncBody = true,
                importWorkouts = false,
                importSteps = true,
                importScale = false,
            ),
        )

        viewModel.setSteps(false)

        val state = viewModel.state.first { !it.settings.importSteps }

        assertThat(state.settings.enabled).isTrue()
        assertThat(state.settings.syncNutrition).isFalse()
        assertThat(state.settings.syncWater).isFalse()
        assertThat(state.settings.syncBody).isTrue()
        assertThat(state.settings.importWorkouts).isFalse()
        assertThat(state.settings.importScale).isFalse()
    }

    @Suppress("unused")
    private fun defaults() = AppPreferences()
}
