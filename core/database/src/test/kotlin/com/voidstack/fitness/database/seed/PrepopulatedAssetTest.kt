package com.voidstack.fitness.database.seed

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.room.Room
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.VoidFitDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Proves the generated `food_core.db` asset is actually accepted by Room.
 *
 * This is the test the whole asset path exists for. A pre-populated database is
 * only usable if Room opens it without a destructive migration, which means the
 * `identity_hash` written by `scripts/build_food_db.py` must equal the one
 * compiled into the app. A mismatch would silently wipe a user's diary on first
 * launch, and no amount of schema-level testing would reveal it.
 *
 * `createFromAsset` copies the file into the app's database directory first, so
 * this exercises the real code path rather than opening the asset directly.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PrepopulatedAssetTest {

    private lateinit var context: Context
    private var db: VoidFitDatabase? = null

    private val assetPath = "db/food_core.db"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        db?.close()
        context.getDatabasePath("asset_probe.db").delete()
        context.getDatabasePath("asset_seed.db").delete()
    }

    /** True when the builder has been run and the asset is present. */
    private fun assetExists(): Boolean = try {
        context.assets.open(assetPath).close()
        true
    } catch (e: Exception) {
        false
    }

    @Test
    fun `the generated asset is present`() {
        // Fails loudly rather than skipping, so a missing asset cannot hide in CI.
        assertThat(assetExists()).isTrue()
    }

    @Test
    fun `room opens the prepopulated asset without a destructive migration`() = runTest {
        if (!assetExists()) return@runTest

        val opened = Room.databaseBuilder(
            context.applicationContext,
            VoidFitDatabase::class.java,
            "asset_probe.db",
        )
            .createFromAsset(assetPath)
            .addCallback(VoidFitDatabase.Companion.FtsBootstrapCallback())
            .allowMainThreadQueries()
            .build()
        db = opened

        // If the identity hash mismatched, Room would have thrown here.
        val count = opened.foodDao().count()
        assertThat(count).isAtLeast(250)
    }

    @Test
    fun `the asset corpus is searchable immediately after opening`() = runTest {
        if (!assetExists()) return@runTest

        val opened = Room.databaseBuilder(
            context.applicationContext,
            VoidFitDatabase::class.java,
            "asset_probe.db",
        )
            .createFromAsset(assetPath)
            .addCallback(VoidFitDatabase.Companion.FtsBootstrapCallback())
            .allowMainThreadQueries()
            .build()
        db = opened

        val hits = opened.foodDao().search("chicken*", 10)
        assertThat(hits).isNotEmpty()
        assertThat(hits.map { it.name }.any { it.contains("Chicken", ignoreCase = true) })
            .isTrue()
    }

    @Test
    fun `the asset already carries the seed version so loading is skipped`() = runTest {
        if (!assetExists()) return@runTest

        val opened = Room.databaseBuilder(
            context.applicationContext,
            VoidFitDatabase::class.java,
            "asset_probe.db",
        )
            .createFromAsset(assetPath)
            .addCallback(VoidFitDatabase.Companion.FtsBootstrapCallback())
            .allowMainThreadQueries()
            .build()
        db = opened

        val before = opened.foodDao().count()
        val loader = SeedLoader(context, opened.foodDao(), opened.syncMetadataDao())
        val inserted = loader.loadIfNeeded()

        // The asset is complete, so the JSON loader must do nothing.
        assertThat(inserted).isEqualTo(0)
        assertThat(opened.foodDao().count()).isEqualTo(before)
    }

    @Test
    fun `an empty database still seeds itself from the json corpus`() = runTest {
        // The JSON path must keep working independently of the asset: a build
        // without the asset must not end up with an empty food list.
        val opened = Room.inMemoryDatabaseBuilder(context, VoidFitDatabase::class.java)
            .addCallback(VoidFitDatabase.Companion.FtsBootstrapCallback())
            .allowMainThreadQueries()
            .build()
        db = opened

        val loader = SeedLoader(context, opened.foodDao(), opened.syncMetadataDao())
        val inserted = loader.loadIfNeeded()
        assertThat(inserted).isAtLeast(250)
    }

    @Test
    fun `the fts index in the asset matches its row count`() = runTest {
        if (!assetExists()) return@runTest

        val opened = Room.databaseBuilder(
            context.applicationContext,
            VoidFitDatabase::class.java,
            "asset_probe.db",
        )
            .createFromAsset(assetPath)
            .addCallback(VoidFitDatabase.Companion.FtsBootstrapCallback())
            .allowMainThreadQueries()
            .build()
        db = opened

        assertThat(opened.foodDao().countFtsRows()).isEqualTo(opened.foodDao().count())
    }
}
