package com.voidstack.fitness.healthconnect

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.voidstack.fitness.data.HealthConnectSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Background delta sync.
 *
 * The manager does the permission and SDK checks itself; this worker only exists
 * so WorkManager can keep the cadence when the app is not open. A revoked
 * background-read permission is treated as "skip the pull", never as a failure,
 * so the job does not spin in a retry loop.
 */
@HiltWorker
class HealthConnectSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val syncManager: HealthConnectSyncManager,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = runCatching {
        syncManager.syncNow(background = true)
        Result.success()
    }.getOrElse { Result.retry() }
}

/**
 * Owns the periodic work request.
 *
 * `UPDATE` is deliberate: toggling a granular import option should not reset the
 * cadence or create a second chain of workers. One unique name means turning the
 * master switch off genuinely cancels everything.
 */
@Singleton
class HealthConnectSyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    fun update(settings: HealthConnectSettings) {
        runCatching {
            val workManager = WorkManager.getInstance(context)
            // The Background sync switch is a real off switch: without it the
            // worker would still wake every six hours and burn battery on a
            // pull the user explicitly disabled.
            if (!settings.enabled || !settings.backgroundSync) {
                workManager.cancelUniqueWork(PERIODIC_NAME)
                return@runCatching
            }
            val request = PeriodicWorkRequestBuilder<HealthConnectSyncWorker>(
                REPEAT_HOURS,
                TimeUnit.HOURS,
                FLEX_HOURS,
                TimeUnit.HOURS,
            )
                .setConstraints(
                    Constraints.Builder()
                        .setRequiresBatteryNotLow(true)
                        .build(),
                )
                .build()
            workManager.enqueueUniquePeriodicWork(
                PERIODIC_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }
    }

    private companion object {
        const val PERIODIC_NAME = "voidfit_health_connect_sync"
        const val REPEAT_HOURS = 6L
        const val FLEX_HOURS = 1L
    }
}
