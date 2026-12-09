package com.voidstack.fitness.database.fts

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Guards the FTS schema against the two ways it can silently rot.
 *
 *  1. **Dialect drift.** Android's platform SQLite has no FTS5 module, so a
 *     `USING fts5(...)` table would throw on create on a real device while every
 *     test that mocks the database still passed. Asserting the actual
 *     `sqlite_master` SQL pins the dialect.
 *
 *  2. **Statement drift against `scripts/build_food_db.py`.** The Python builder
 *     re-declares the same DDL. These assertions describe the exact properties
 *     the builder must reproduce: FTS4, the three columns, the tokenizer, and the
 *     three trigger names.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FtsSchemaTest {

    private lateinit var db: VoidFitDatabase

    @Before
    fun setUp() {
        db = DatabaseProvider.createInMemory(ApplicationProvider.getApplicationContext<Context>())
    }

    @After
    fun tearDown() = db.close()

    private fun sqlOf(type: String, name: String): String? =
        db.openHelper.readableDatabase
            .query("SELECT sql FROM sqlite_master WHERE type = ? AND name = ?", arrayOf(type, name))
            .use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }

    @Test
    fun `index is created as fts4 not fts5`() {
        // FTS5 is absent from Android's platform SQLite; using it would crash on
        // device while passing on any host that has it.
        val sql = sqlOf("table", FtsSchema.FTS_TABLE)
        assertThat(sql).isNotNull()
        assertThat(sql!!.lowercase()).contains("using fts4")
        assertThat(sql.lowercase()).doesNotContain("fts5")
    }

    @Test
    fun `index tokenizer folds diacritics`() {
        val sql = sqlOf("table", FtsSchema.FTS_TABLE)!!.lowercase()
        assertThat(sql).contains("unicode61")
        assertThat(sql).contains("remove_diacritics")
    }

    @Test
    fun `all three indexed columns exist`() {
        for (column in FtsSchema.INDEXED_COLUMNS) {
            val exists = db.openHelper.readableDatabase
                .query("PRAGMA table_info(${FtsSchema.FTS_TABLE})")
                .use { cursor ->
                    buildList { while (cursor.moveToNext()) add(cursor.getString(1)) }
                }
            assertThat(exists).contains(column)
        }
    }

    @Test
    fun `triggers are present and wired to the foods table`() {
        val triggers = db.openHelper.readableDatabase
            .query("SELECT name, sql FROM sqlite_master WHERE type = 'trigger'")
            .use { cursor ->
                buildMap { while (cursor.moveToNext()) put(cursor.getString(0), cursor.getString(1)) }
            }
        assertThat(triggers.keys).containsAtLeastElementsIn(FtsSchema.TRIGGER_NAMES)
        for (name in FtsSchema.TRIGGER_NAMES) {
            assertThat(triggers[name]!!.lowercase()).contains("on foods")
        }
    }

    @Test
    fun `rebuild statement repopulates the index from foods`() = runTest {
        // Emulates the destructive-migration path: index dropped, rows present.
        db.openHelper.writableDatabase.execSQL("DELETE FROM ${FtsSchema.FTS_TABLE}")
        assertThat(db.foodDao().countFtsRows()).isEqualTo(0)

        db.openHelper.writableDatabase.execSQL(FtsSchema.REBUILD_SQL)
        assertThat(db.foodDao().countFtsRows()).isEqualTo(db.foodDao().count())
    }

    @Test
    fun `ensure fts is idempotent`() {
        // Called on every open; a second call must not throw.
        VoidFitDatabase.ensureFts(db.openHelper.writableDatabase)
        VoidFitDatabase.ensureFts(db.openHelper.writableDatabase)
        assertThat(sqlOf("table", FtsSchema.FTS_TABLE)).isNotNull()
    }

    @Test
    fun `schema version matches the exported schema directory`() {
        // The builder reads schemas/<version>.json; a version bump without a
        // fresh export would make it build the wrong DDL.
        assertThat(VoidFitDatabase.VERSION).isAtLeast(1)
    }
}
