package com.voidstack.fitness.database.fts

/**
 * The full-text index over `foods` and the triggers that keep it in sync.
 *
 * **FTS4, not FTS5.** Android's platform SQLite has never been compiled with the
 * FTS5 module (`no such module: fts5` on every shipped Android release; only a
 * bundled SQLite binding provides it). FTS3/FTS4 have been present since API 11,
 * so this DDL is guaranteed to work on every device the app supports without
 * shipping megabytes of native code.
 *
 * FTS4 supports everything search actually needs here: the `unicode61`
 * tokenizer with `remove_diacritics`, quoted-token prefix matching, column
 * filters and trigger-driven synchronisation. It does *not* provide `bm25()`;
 * ordering is therefore done with cheap indexed columns, and genuine relevance
 * re-ranking happens in `:core:domain`'s `FoodSearchRanker`, which scores in
 * Kotlin and is unit-tested independently of the database.
 *
 * Room has no annotation for virtual tables, so this is raw DDL. The identical
 * statements are emitted by `scripts/build_food_db.py` when it builds the
 * pre-populated asset database; `FtsSchemaTest` asserts the two never diverge.
 *
 * Design notes:
 *  - A standalone FTS4 table (not `content=`) is used deliberately. It stores
 *    only name/brand/description text, so the extra bytes are negligible, while
 *    deletes and updates stay simple and cannot desynchronise through
 *    external-content 'delete' command semantics.
 *  - `remove_diacritics=2` means "crème brûlée" matches a query for "creme".
 *  - The triggers fire on the real `foods` table, so a bulk seed insert and a
 *    single user edit both keep the index correct with no extra code.
 */
object FtsSchema {

    const val FTS_TABLE = "foods_fts"

    /** Columns indexed, in order. Matched by [createTableSql]. */
    val INDEXED_COLUMNS = listOf("name", "brand", "description")

    /**
     * FTS4 requires the tokenizer argument as `key=value` with the value quoted,
     * unlike FTS5's space-separated form. Getting this wrong is a hard parse
     * error, so it is spelled exactly as SQLite documents it.
     */
    val createTableSql: String = """
        CREATE VIRTUAL TABLE IF NOT EXISTS foods_fts USING fts4(
            name,
            brand,
            description,
            tokenize=unicode61 "remove_diacritics=2"
        )
    """.trimIndent()

    /** Fires after a food row is inserted, mirroring it into the index. */
    val insertTriggerSql: String = """
        CREATE TRIGGER IF NOT EXISTS foods_ai AFTER INSERT ON foods BEGIN
            INSERT INTO foods_fts(rowid, name, brand, description)
            VALUES (new.rowid, new.name, COALESCE(new.brand, ''), COALESCE(new.description, ''));
        END
    """.trimIndent()

    /** Removes the stale index row before re-inserting the updated text. */
    val updateTriggerSql: String = """
        CREATE TRIGGER IF NOT EXISTS foods_au AFTER UPDATE ON foods BEGIN
            DELETE FROM foods_fts WHERE rowid = old.rowid;
            INSERT INTO foods_fts(rowid, name, brand, description)
            VALUES (new.rowid, new.name, COALESCE(new.brand, ''), COALESCE(new.description, ''));
        END
    """.trimIndent()

    val deleteTriggerSql: String = """
        CREATE TRIGGER IF NOT EXISTS foods_ad AFTER DELETE ON foods BEGIN
            DELETE FROM foods_fts WHERE rowid = old.rowid;
        END
    """.trimIndent()

    /** Ordered so the table exists before its triggers reference it. */
    val allStatements: List<String> = listOf(
        createTableSql,
        insertTriggerSql,
        updateTriggerSql,
        deleteTriggerSql,
    )

    /** Trigger names, for introspection tests and safe teardown. */
    val TRIGGER_NAMES = listOf("foods_ai", "foods_au", "foods_ad")

    /** Repopulates the index from `foods`; used after a destructive migration. */
    const val REBUILD_SQL: String = """
        INSERT INTO foods_fts(rowid, name, brand, description)
        SELECT rowid, name, COALESCE(brand, ''), COALESCE(description, '')
        FROM foods
    """
}
