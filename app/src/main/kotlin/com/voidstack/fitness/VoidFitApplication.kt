package com.voidstack.fitness

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.voidstack.fitness.data.SettingsPreferences
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.healthconnect.HealthConnectSyncScheduler
import com.voidstack.fitness.plans.StarterRecipeSeeder
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Application entry point.
 *
 * The seed check runs here rather than on first screen because it is a repair
 * step: the APK already ships a populated database asset, and this only fires if
 * a restored backup left rows missing. Kicking it off at startup means it is done
 * long before anyone scrolls to the bottom of a search.
 */
@HiltAndroidApp
class VoidFitApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var database: VoidFitDatabase

    @Inject
    lateinit var starterRecipeSeeder: StarterRecipeSeeder

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var preferences: SettingsPreferences

    @Inject
    lateinit var syncScheduler: HealthConnectSyncScheduler

    /**
     * WorkManager is initialised on demand by this provider, not by the default
     * startup initializer (removed in the manifest), so Hilt can supply the
     * worker factory.
     */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        DatabaseProvider.seedAsync(
            database = database,
            context = this,
        )
        appScope.launch {
            preferences.preferences
                .map { it.healthConnect }
                .distinctUntilChanged()
                .collect { syncScheduler.update(it) }
        }
        appScope.launch {
            runCatching { starterRecipeSeeder.seedIfNeeded() }
        }
    }
}
