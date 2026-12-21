package com.voidstack.fitness.healthconnect

import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.data.SettingsPreferences
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Debounced foreground sync for smart-scale imports.
 *
 * The background worker only runs every six hours (and not at all unless the
 * user opted into background sync). A scale reading should show up the next time
 * the app is opened, so every [androidx.lifecycle.Lifecycle.Event.ON_RESUME]
 * checks whether a sync is due: master sync enabled, at least one read
 * permission granted, and at least [COOLDOWN_MILLIS] since the last attempt.
 *
 * Everything runs on the IO dispatcher and every failure is swallowed — a
 * revoked permission or a missing SDK must never take down a resume.
 */
class HealthConnectForegroundSync(
    private val preferences: SettingsPreferences,
    private val syncManager: HealthConnectSyncManager,
    private val clock: AppClock,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val mutex = Mutex()
    private var lastAttemptAt: Long? = null

    /** Called from the activity's resume observer. Never blocks the caller. */
    fun onAppResumed() {
        scope.launch {
            runCatching { syncIfDue() }
        }
    }

    /**
     * Runs one foreground sync when due.
     *
     * @return true when a sync was actually started, false when it was skipped
     *         (sync off, no read permission granted, or still inside cooldown).
     */
    suspend fun syncIfDue(): Boolean = mutex.withLock {
        val now = clock.nowMillis()
        val last = lastAttemptAt
        if (last != null && now - last in 0 until COOLDOWN_MILLIS) return@withLock false

        val settings = runCatching { preferences.preferences.first().healthConnect }
            .getOrNull() ?: return@withLock false
        if (!settings.enabled) return@withLock false

        val granted = runCatching { syncManager.grantedPermissions() }.getOrDefault(emptySet())
        if (granted.none { it in HealthConnectPermissions.READ_PERMISSIONS }) return@withLock false

        // Stamp before the call so a slow or failing sync still throttles the
        // next resume instead of retrying on every activity transition.
        lastAttemptAt = now
        runCatching { syncManager.syncNow(background = false) }
        true
    }

    companion object {
        /** Minimum gap between foreground sync attempts. */
        const val COOLDOWN_MILLIS: Long = 5 * 60 * 1000L
    }
}
