package com.voidstack.fitness.domain.ai

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** The voice/photo parser: tolerant numbers, dropped junk, honest notices. */
class AiFoodParserTest {

    @Test
    fun `parses a clean array`() {
        val raw = """
            [
              {"query":"boiled rice","grams":200,"meal_hint":"lunch"},
              {"query":"chicken breast","grams":150}
            ]
        """.trimIndent()

        val parse = AiFoodParser.parse(raw)
        assertThat(parse.drafts).hasSize(2)
        assertThat(parse.drafts[0].query).isEqualTo("boiled rice")
        assertThat(parse.drafts[0].grams).isEqualTo(200.0)
        assertThat(parse.drafts[0].mealHint).isEqualTo("lunch")
        assertThat(parse.notice).isNull()
    }

    @Test
    fun `grams written as a string are read`() {
        val parse = AiFoodParser.parse("""[{"query":"oats","grams":"60"}]""")
        assertThat(parse.drafts.single().grams).isEqualTo(60.0)
    }

    @Test
    fun `decimal comma is read as a decimal point`() {
        val parse = AiFoodParser.parse("""[{"query":"oats","grams":"62,5"}]""")
        assertThat(parse.drafts.single().grams).isEqualTo(62.5)
    }

    @Test
    fun `missing grams falls back to one serving`() {
        val parse = AiFoodParser.parse("""[{"query":"oats"}]""")
        assertThat(parse.drafts.single().grams).isEqualTo(AiFoodParser.DEFAULT_GRAMS)
    }

    @Test
    fun `zero or negative grams fall back to one serving`() {
        assertThat(AiFoodParser.parse("""[{"query":"oats","grams":0}]""").drafts.single().grams)
            .isEqualTo(AiFoodParser.DEFAULT_GRAMS)
        assertThat(AiFoodParser.parse("""[{"query":"oats","grams":-40}]""").drafts.single().grams)
            .isEqualTo(AiFoodParser.DEFAULT_GRAMS)
    }

    @Test
    fun `fallback macros are captured and marked estimated`() {
        val parse = AiFoodParser.parse(
            """[{"query":"mystery stew","grams":300,"fallback_kcal":120,"fallback_protein_g":8}]""",
        )
        val draft = parse.drafts.single()
        assertThat(draft.fallback.kcal).isEqualTo(120.0)
        assertThat(draft.fallback.proteinG).isEqualTo(8.0)
        assertThat(draft.fallback.carbsG).isNull()
        assertThat(draft.estimated).isTrue()
    }

    @Test
    fun `no fallback macros means not estimated`() {
        val parse = AiFoodParser.parse("""[{"query":"rice","grams":100}]""")
        assertThat(parse.drafts.single().estimated).isFalse()
    }

    @Test
    fun `unnamed items are dropped and counted`() {
        val raw = """[{"query":"rice"},{"grams":50},{"query":"beans"}]"""
        val parse = AiFoodParser.parse(raw)
        assertThat(parse.drafts).hasSize(2)
        assertThat(parse.notice).contains("1 item")
    }

    @Test
    fun `empty array yields an empty parse`() {
        val parse = AiFoodParser.parse("[]")
        assertThat(parse.isEmpty).isTrue()
    }

    @Test
    fun `prose with no json yields an empty parse`() {
        val parse = AiFoodParser.parse("There is no food in this picture.")
        assertThat(parse.isEmpty).isTrue()
        assertThat(parse.notice).isNotNull()
    }

    @Test
    fun `blank input yields an empty parse instead of throwing`() {
        assertThat(AiFoodParser.parse(null).isEmpty).isTrue()
        assertThat(AiFoodParser.parse("").isEmpty).isTrue()
    }

    @Test
    fun `alternative key names are accepted`() {
        val raw = """{"foods":[{"name":"apple","weight":180,"protein_g":0.3}]}"""
        val draft = AiFoodParser.parse(raw).drafts.single()
        assertThat(draft.query).isEqualTo("apple")
        assertThat(draft.grams).isEqualTo(180.0)
        assertThat(draft.fallback.proteinG).isEqualTo(0.3)
    }
}
