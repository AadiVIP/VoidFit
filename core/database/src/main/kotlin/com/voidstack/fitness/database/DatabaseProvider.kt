package com.voidstack.fitness.database

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import com.voidstack.fitness.database.seed.SeedLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Construction and first-run seeding for [VoidFitDatabase].
 *
 * Kept out of an object graph (Hilt is wired in `:app` at Phase 3) so the
 * database module stays a plain library that a unit test can build in one line.
 */
object DatabaseProvider {

    /**
     * Builds the database.
     *
     * @param assetDatabasePath a pre-populated asset to copy on first open (see
     *        `scripts/build_food_db.py`), or null to create an empty schema and
     *        seed from JSON.
     */
    fun create(
        context: Context,
        assetDatabasePath: String? = null,
        name: String = VoidFitDatabase.NAME,
    ): VoidFitDatabase {
        val builder = Room.databaseBuilder(context.applicationContext, VoidFitDatabase::class.java, name)
            .addCallback(VoidFitDatabase.Companion.FtsBootstrapCallback())
            // Foreign keys are off by default in SQLite; the recipe and saved-meal
            // cascade deletes depend on them being enforced.
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)

        if (assetDatabasePath != null) {
            builder.createFromAsset(assetDatabasePath)
        }
        return builder.build()
    }

    /**
     * Seeds the corpus off the main thread.
     *
     * Exposed as a scope-taking function rather than a suspend function so the
     * application class can fire it during `onCreate` without blocking startup;
     * the UI observes an empty-then-populated `Flow` either way.
     */
    fun seedAsync(
        database: VoidFitDatabase,
        context: Context,
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    ) {
        val loader = SeedLoader(
            context = context.applicationContext,
            foodDao = database.foodDao(),
            syncMetadataDao = database.syncMetadataDao(),
        )
        scope.launch { loader.loadIfNeeded() }
    }

    /** In-memory database for tests. FTS is installed by the same callback. */
    fun createInMemory(context: Context): VoidFitDatabase =
        Room.inMemoryDatabaseBuilder(context, VoidFitDatabase::class.java)
            .addCallback(VoidFitDatabase.Companion.FtsBootstrapCallback())
            .allowMainThreadQueries()
            .build()
}
