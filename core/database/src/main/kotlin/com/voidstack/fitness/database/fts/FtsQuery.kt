package com.voidstack.fitness.database.fts

/**
 * Converts free user text into a safe SQLite FTS4 `MATCH` expression.
 *
 * FTS4's grammar is fussier than FTS5's in one important way: a quoted term is
 * matched *literally*, so `"chick"*` means "the exact word chick, then a separate
 * term" rather than "the prefix chick". Prefix search therefore only works on
 * bare tokens. That makes the usual "quote everything for safety" advice wrong
 * here — quoting silently disables the feature search depends on.
 *
 * Safety is instead achieved by reduction: every token is stripped to letters and
 * digits, lowercased, and emitted as `token*`. That is provably safe because:
 *
 *  - `"`, `*`, `:`, `-`, `(`, `)`, `^` and `%` are removed, so no term can
 *    become a phrase, a column filter or a NEAR clause.
 *  - Lowercase `and`/`or`/`not`/`near` are ordinary tokens to FTS4 (only the
 *    uppercase forms are operators), and appending `*` makes them prefix terms
 *    regardless.
 *  - Diacritics are handled by the index tokenizer (`remove_diacritics=2`), so
 *    "creme" still finds "crème".
 *
 * The result is that a hostile query can only ever be a set of literal prefixes,
 * never a different query shape.
 */
object FtsQuery {

    /** Characters that survive as part of a token. Everything else separates. */
    private fun isWordChar(c: Char): Boolean = c.isLetterOrDigit()

    /**
     * Builds a MATCH expression, or null when the input holds no usable token
     * (in which case the caller should fall back to a non-FTS listing).
     *
     * All terms must match: `"chicken breast"` becomes `chicken* breast*`, which
     * FTS4 treats as an implicit AND.
     */
    fun build(input: String): String? {
        // Repeating a term adds nothing to an implicit-AND query, so identical
        // tokens are collapsed before the expression is assembled.
        val tokens = tokenize(input).distinct()
        if (tokens.isEmpty()) return null
        return tokens.joinToString(" ") { "$it*" }
    }

    /**
     * Splits on anything that is not a letter or digit, lowercased and capped.
     *
     * Punctuation inside a word is split rather than kept, because the index
     * tokenizer does the same: "free-range" is indexed as "free" and "range",
     * and "M&M" as "m" and "m". Matching the tokenizer is the only way a query
     * term can reliably line up with an indexed term.
     */
    fun tokenize(input: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        fun flush() {
            if (sb.isNotEmpty()) {
                out += sb.toString()
                sb.setLength(0)
            }
        }
        for (raw in input) {
            val c = if (raw.isUpperCase()) raw.lowercaseChar() else raw
            if (isWordChar(c)) sb.append(c) else flush()
        }
        flush()
        // A 24-token query is not a search; it is a pasted recipe. Cap the count
        // so the expression stays small and the index stays fast, and cap each
        // token's length so a pasted blob cannot build a 5000-character term.
        // Length is capped here so a pasted blob cannot build an enormous term.
        // De-duplication happens in [build], not here: `tokenize` reports what the
        // splitter produced, which is also what the sweeper reuses.
        return out.take(MAX_TOKENS).map { it.take(MAX_TOKEN_LENGTH) }
    }

    const val MAX_TOKENS = 12

    /**
     * Longest token kept. FTS4 prefix terms are expanded against the index, so a
     * very long term is pure cost; no real food name has a 64-character word.
     */
    const val MAX_TOKEN_LENGTH = 64
}
