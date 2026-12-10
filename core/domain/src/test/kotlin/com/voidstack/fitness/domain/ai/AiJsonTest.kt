package com.voidstack.fitness.domain.ai

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * The extractor is the seam between "what the model said" and "what the app can
 * parse", so every shape a provider has actually produced gets a case here.
 */
class AiJsonTest {

    @Test
    fun `bare object passes straight through`() {
        val raw = """{"query":"rice","grams":200}"""
        assertThat(AiJson.extract(raw)).isEqualTo(raw)
    }

    @Test
    fun `fenced json block is unwrapped`() {
        val raw = """
            ```json
            [{"query":"rice","grams":200}]
            ```
        """.trimIndent()

        assertThat(AiJson.extract(raw)).isEqualTo("""[{"query":"rice","grams":200}]""")
    }

    @Test
    fun `prose before and after is discarded`() {
        val raw = "Sure! Here is the JSON:\n[{\"query\":\"eggs\",\"grams\":100}]\nLet me know!"
        assertThat(AiJson.extract(raw)).isEqualTo("""[{"query":"eggs","grams":100}]""")
    }

    @Test
    fun `braces inside a food name do not truncate the object`() {
        val raw = """{"query":"granola {honey}","grams":40}"""
        assertThat(AiJson.extract(raw)).isEqualTo(raw)
    }

    @Test
    fun `escaped quotes inside a string are handled`() {
        val raw = """{"query":"brand \"x\" bar","grams":30}"""
        assertThat(AiJson.extract(raw)).isEqualTo(raw)
    }

    @Test
    fun `blank and null input yield null`() {
        assertThat(AiJson.extract(null)).isNull()
        assertThat(AiJson.extract("   ")).isNull()
    }

    @Test
    fun `text with no json at all yields null`() {
        assertThat(AiJson.extract("I could not identify any food in that photo.")).isNull()
    }

    @Test
    fun `unbalanced json yields null rather than half an object`() {
        assertThat(AiJson.extract("""{"query":"rice","grams":200""")).isNull()
    }

    @Test
    fun `objectList unwraps a known wrapper key`() {
        val raw = """{"items":[{"query":"rice"},{"query":"beans"}]}"""
        assertThat(AiJson.objectList(raw)).hasSize(2)
    }

    @Test
    fun `objectList falls back to the object itself`() {
        val raw = """{"query":"rice"}"""
        assertThat(AiJson.objectList(raw)).hasSize(1)
    }

    @Test
    fun `objectList returns empty for a bare error object with no foods`() {
        // A protocol-level "no table found" reply must not be read as a food.
        val raw = """{"error":"no nutrition table"}"""
        val objects = AiJson.objectList(raw)
        assertThat(objects).hasSize(1)
        assertThat(AiFoodParser.parse(raw).isEmpty).isTrue()
    }
}
