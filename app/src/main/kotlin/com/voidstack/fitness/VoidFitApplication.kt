package com.voidstack.fitness

import android.app.Application
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.plans.StarterRecipeSeeder
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
class VoidFitApplication : Application() {

    @Inject
    lateinit var database: VoidFitDatabase

    @Inject
    lateinit var starterRecipeSeeder: StarterRecipeSeeder

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        DatabaseProvider.seedAsync(
            database = database,
            context = this,
        )
        appScope.launch {
            runCatching { starterRecipeSeeder.seedIfNeeded() }
        }
    }
}
