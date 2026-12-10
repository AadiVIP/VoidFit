package com.voidstack.fitness.healthconnect

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.HealthConnectSettings
import com.voidstack.fitness.data.SettingsPreferences
import com.voidstack.fitness.database.dao.SyncMetadataDao
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

/** Everything the sync centre renders, in one snapshot. */
data class HealthConnectState(
    val settings: HealthConnectSettings = HealthConnectSettings(),
    val sdkStatus: HealthConnectSdkStatus? = null,
    val granted: Set<String> = emptySet(),
    val lastSyncAt: Long? = null,
    val lastPushed: Int = 0,
    val lastImported: Int = 0,
    val lastDeleted: Int = 0,
    val lastError: String? = null,
    val syncing: Boolean = false,
    val report: HealthConnectSyncReport? = null,
    val message: String? = null,
) {
    val sdkAvailable: Boolean get() = sdkStatus == HealthConnectSdkStatus.AVAILABLE
    val grantedCount: Int get() = HealthConnectPermissions.ALL_PERMISSIONS.count { it in granted }
    val permissionCount: Int get() = HealthConnectPermissions.ALL_PERMISSIONS.size
    val hasAnyPermission: Boolean get() = granted.isNotEmpty()
    val errorText: String?
        get() = report?.errors?.firstOrNull() ?: lastError
}

/**
 * State and actions for the Health Connect centre.
 *
 * There are three independent sources of truth and the UI needs all of them:
 * preferences (what the user asked for), sync metadata (what actually happened
 * last time) and the live SDK/permission status (what the platform will allow
 * right now). Runtime status lives in a separate flow because reading it is a
 * suspend call, not a database observation.
 */
@HiltViewModel
class HealthConnectSettingsViewModel @Inject constructor(
    private val syncManager: HealthConnectSyncManager,
    private val preferences: SettingsPreferences,
    private val syncMetadataDao: SyncMetadataDao,
) : ViewModel() {

    private data class Runtime(
        val sdkStatus: HealthConnectSdkStatus? = null,
        val granted: Set<String> = emptySet(),
        val syncing: Boolean = false,
        val report: HealthConnectSyncReport? = null,
        val message: String? = null,
    )

    private val runtime = MutableStateFlow(Runtime())
    private val settingsMutex = Mutex()

    val state: StateFlow<HealthConnectState> = combine(
        preferences.preferences,
        syncMetadataDao.observeAll(),
        runtime,
    ) { prefs, metadata, live ->
        val values = metadata.associate { it.key to it.value }
        HealthConnectState(
            settings = prefs.healthConnect,
            sdkStatus = live.sdkStatus,
            granted = live.granted,
            lastSyncAt = values[SyncMetadataDao.KEY_HC_LAST_SYNC_AT]?.toLongOrNull(),
            lastPushed = values[SyncMetadataDao.KEY_HC_LAST_PUSHED]?.toIntOrNull() ?: 0,
            lastImported = values[SyncMetadataDao.KEY_HC_LAST_IMPORTED]?.toIntOrNull() ?: 0,
            lastDeleted = values[SyncMetadataDao.KEY_HC_LAST_DELETED]?.toIntOrNull() ?: 0,
            lastError = values[SyncMetadataDao.KEY_HC_LAST_ERROR],
            syncing = live.syncing,
            report = live.report,
            message = live.message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HealthConnectState(),
    )

    init {
        refresh()
    }

    /** Re-reads SDK availability and the current permission grant. */
    fun refresh() {
        viewModelScope.launch {
            val status = syncManager.sdkStatus()
            val granted = syncManager.grantedPermissions()
            runtime.update { it.copy(sdkStatus = status, granted = granted) }
        }
    }

    fun consumeMessage() {
        runtime.update { it.copy(message = null) }
    }

    fun onPermissionsResult(granted: Set<String>) {
        runtime.update {
            it.copy(
                granted = granted,
                message = if (granted.isEmpty()) {
                    "Health Connect permissions were not granted."
                } else {
                    "${granted.size} Health Connect permissions granted."
                },
            )
        }
    }

    fun setEnabled(enabled: Boolean) = update { copy(enabled = enabled) }

    fun setNutrition(enabled: Boolean) = update { copy(syncNutrition = enabled) }

    fun setWater(enabled: Boolean) = update { copy(syncWater = enabled) }

    fun setBody(enabled: Boolean) = update { copy(syncBody = enabled) }

    fun setWorkouts(enabled: Boolean) = update { copy(importWorkouts = enabled) }

    fun setSteps(enabled: Boolean) = update { copy(importSteps = enabled) }

    fun setScale(enabled: Boolean) = update { copy(importScale = enabled) }

    fun setBackgroundSync(enabled: Boolean) = update { copy(backgroundSync = enabled) }

    fun syncNow() {
        if (state.value.syncing) return
        viewModelScope.launch {
            runtime.update { it.copy(syncing = true, message = null) }
            val report = runCatching { syncManager.syncNow(background = false) }
                .getOrElse { error ->
                    runtime.update {
                        it.copy(
                            syncing = false,
                            message = "Sync failed: ${error.message ?: "unknown error"}",
                        )
                    }
                    return@launch
                }
            val message = when {
                report.skippedReason != null -> report.skippedReason
                report.errors.isNotEmpty() -> report.errors.first()
                report.didAnything -> "Sync complete."
                else -> "Nothing new to sync."
            }
            val granted = syncManager.grantedPermissions()
            val sdk = syncManager.sdkStatus()
            runtime.update {
                it.copy(
                    syncing = false,
                    report = report,
                    message = message,
                    granted = granted,
                    sdkStatus = sdk,
                )
            }
        }
    }

    /**
     * Serialises read-modify-write cycles.
     *
     * Reading `state.value` here would be a lost-update bug: two quick toggles
     * can both see the old snapshot and the second write silently restores the
     * first switch. The stored preferences are the authority, so each update
     * reads them under the mutex.
     */
    private fun update(transform: HealthConnectSettings.() -> HealthConnectSettings) {
        viewModelScope.launch {
            settingsMutex.withLock {
                val current = preferences.preferences.first().healthConnect
                preferences.setHealthConnect(current.transform())
            }
        }
    }
}
