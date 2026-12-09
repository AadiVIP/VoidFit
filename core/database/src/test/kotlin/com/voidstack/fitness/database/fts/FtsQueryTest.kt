package com.voidstack.fitness.database.fts

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * The MATCH-expression builder.
 *
 * FTS4's grammar is subtly different from FTS5's: a *quoted* term is matched
 * literally, so `"chick"*` does not mean "prefix chick". These tests pin the
 * bare-token form the index actually needs, and prove that hostile input cannot
 * change the shape of the query.
 */
class FtsQueryTest {

    @Test
    fun `single word becomes a bare prefix term`() {
        assertThat(FtsQuery.build("chicken")).isEqualTo("chicken*")
    }

    @Test
    fun `multiple words become implicit AND prefix terms`() {
        assertThat(FtsQuery.build("chicken breast")).isEqualTo("chicken* breast*")
    }

    @Test
    fun `tokens are lowercased`() {
        assertThat(FtsQuery.build("CHICKEN Breast")).isEqualTo("chicken* breast*")
    }

    @Test
    fun `punctuation is stripped rather than quoted`() {
        // The index tokenizer splits on punctuation too, so "free-range" is
        // indexed as two words and must be queried as two words.
        assertThat(FtsQuery.build("free-range")).isEqualTo("free* range*")
        assertThat(FtsQuery.build("paneer, full fat")).isEqualTo("paneer* full* fat*")
        // "M&M" splits into two identical tokens, which collapse in the query
        // expression but are both reported by tokenize().
        assertThat(FtsQuery.build("M&M's")).isEqualTo("m* s*")
        assertThat(FtsQuery.tokenize("M&M's")).containsExactly("m", "m", "s").inOrder()
    }

    @Test
    fun `diacritics are preserved for the tokenizer to fold`() {
        // The index uses remove_diacritics=2, so the query may keep the accent
        // and still match; stripping it here would also work but loses nothing.
        assertThat(FtsQuery.build("crème brûlée")).isEqualTo("crème* brûlée*")
    }

    @Test
    fun `no quotes survive so a phrase cannot be formed`() {
        val built = FtsQuery.build("\"chicken breast\"")!!
        assertThat(built).doesNotContain("\"")
        assertThat(built).isEqualTo("chicken* breast*")
    }

    @Test
    fun `fts operators are reduced to literal terms`() {
        // Uppercase OR/AND/NOT/NEAR are operators in FTS4. Lowercasing plus the
        // prefix star turns them into harmless literal terms.
        assertThat(FtsQuery.build("paneer OR butter")).isEqualTo("paneer* or* butter*")
        assertThat(FtsQuery.build("a AND b")).isEqualTo("a* and* b*")
        assertThat(FtsQuery.build("NOT sugar")).isEqualTo("not* sugar*")
        assertThat(FtsQuery.build("NEAR/2")).isEqualTo("near* 2*")
    }

    @Test
    fun `column filter syntax cannot be injected`() {
        // "name:paneer" would be a column filter; the colon must vanish.
        assertThat(FtsQuery.build("name:paneer")).isEqualTo("name* paneer*")
        assertThat(FtsQuery.build("name:paneer")).doesNotContain(":")
    }

    @Test
    fun `unbalanced parentheses and stars are removed`() {
        assertThat(FtsQuery.build("((paneer))")).isEqualTo("paneer*")
        assertThat(FtsQuery.build("***")).isNull()
        assertThat(FtsQuery.build("paneer^")).isEqualTo("paneer*")
    }

    @Test
    fun `blank and punctuation-only input yields null`() {
        assertThat(FtsQuery.build("")).isNull()
        assertThat(FtsQuery.build("   ")).isNull()
        assertThat(FtsQuery.build("- - -")).isNull()
        assertThat(FtsQuery.build("!!!")).isNull()
    }

    @Test
    fun `token count is capped`() {
        val many = (1..40).joinToString(" ") { "word$it" }
        val built = FtsQuery.build(many)!!
        assertThat(built.split(' ')).hasSize(FtsQuery.MAX_TOKENS)
    }

    @Test
    fun `repeated tokens are collapsed`() {
        assertThat(FtsQuery.build("rice rice rice")).isEqualTo("rice*")
    }

    @Test
    fun `tokenize mirrors the index tokenizer`() {
        assertThat(FtsQuery.tokenize("Chicken, breast")).containsExactly("chicken", "breast")
        assertThat(FtsQuery.tokenize("M&M")).containsExactly("m", "m")
        assertThat(FtsQuery.tokenize("2% milk")).containsExactly("2", "milk")
        assertThat(FtsQuery.tokenize("  ")).isEmpty()
    }

    @Test
    fun `a pasted blob cannot build an unbounded term`() {
        val built = FtsQuery.build("a".repeat(5000))!!
        // One token, truncated to the documented maximum, plus the prefix star.
        assertThat(built).isEqualTo("a".repeat(FtsQuery.MAX_TOKEN_LENGTH) + "*")
        assertThat(built.length).isAtMost(FtsQuery.MAX_TOKEN_LENGTH + 1)
    }

    @Test
    fun `a very long multi word paste is bounded in both dimensions`() {
        val built = FtsQuery.build((1..500).joinToString(" ") { "x".repeat(200) })!!
        // Every term is identical, so de-duplication collapses them to one.
        assertThat(built.split(' ')).hasSize(1)
        assertThat(built.length).isAtMost(FtsQuery.MAX_TOKEN_LENGTH + 1)
    }
}
