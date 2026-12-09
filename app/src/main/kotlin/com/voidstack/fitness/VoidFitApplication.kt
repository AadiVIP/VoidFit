package com.voidstack.fitness

import android.app.Application
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import dagger.hilt.android.HiltAndroidApp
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

    override fun onCreate() {
        super.onCreate()
        DatabaseProvider.seedAsync(
            database = database,
            context = this,
        )
    }
}
