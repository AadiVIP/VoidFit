package com.voidstack.fitness.domain.ai

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** The vision label fallback must produce the same review type as OCR. */
class AiLabelParserTest {

    @Test
    fun `reads a per-100g table`() {
        val raw = """
            {"calories":250,"protein_g":10,"carbs_g":30,"fat_g":9,
             "fiber_g":3,"sugar_g":5,"saturated_fat_g":2,"sodium_mg":400}
        """.trimIndent()

        val parsed = AiLabelParser.parse(raw)
        assertThat(parsed).isNotNull()
        val label = parsed!!
        assertThat(label.nutrientsPer100g!!.caloriesKcal).isEqualTo(250.0)
        assertThat(label.nutrientsPer100g!!.proteinG).isEqualTo(10.0)
        assertThat(label.nutrientsPer100g!!.sodiumMg).isEqualTo(400.0)
        assertThat(label.foundFields).containsAtLeast("calories", "protein", "carbs", "fat")
        assertThat(label.hasUsableData).isTrue()
        assertThat(label.confidence).isGreaterThan(0.0)
    }

    @Test
    fun `kilojoules are converted to kilocalories`() {
        val parsed = AiLabelParser.parse("""{"energy_kj":1046}""")
        assertThat(parsed!!.nutrientsPer100g!!.caloriesKcal).isWithin(0.5).of(250.0)
    }

    @Test
    fun `per-serving values are derived from the per-100g table`() {
        // The prompt asks the model for per-100 g values; serving_grams lets the
        // review form show the per-serving number the user can check.
        val raw = """{"calories":150,"protein_g":5,"serving_grams":50}"""
        val parsed = AiLabelParser.parse(raw)!!
        assertThat(parsed.nutrientsPer100g!!.caloriesKcal).isWithin(0.01).of(150.0)
        assertThat(parsed.nutrientsPerServing!!.caloriesKcal).isWithin(0.01).of(75.0)
        assertThat(parsed.servingSizeGrams).isEqualTo(50.0)
    }

    @Test
    fun `serving text is kept for display`() {
        val raw = """{"calories":100,"serving_text":"1 cup (240 ml)","serving_grams":240}"""
        val parsed = AiLabelParser.parse(raw)!!
        assertThat(parsed.servingSizeRaw).isEqualTo("1 cup (240 ml)")
    }

    @Test
    fun `explicit error object yields an unusable label with the message`() {
        val parsed = AiLabelParser.parse("""{"error":"no nutrition table visible"}""")
        assertThat(parsed).isNotNull()
        assertThat(parsed!!.hasUsableData).isFalse()
        assertThat(parsed.warnings.single()).contains("no nutrition table")
    }

    @Test
    fun `prose with no json yields null`() {
        assertThat(AiLabelParser.parse("I cannot read this label.")).isNull()
    }

    @Test
    fun `blank input yields null`() {
        assertThat(AiLabelParser.parse(null)).isNull()
        assertThat(AiLabelParser.parse("")).isNull()
    }

    @Test
    fun `a json object with no nutrient keys is unusable`() {
        val parsed = AiLabelParser.parse("""{"product":"mystery bar"}""")
        assertThat(parsed).isNotNull()
        assertThat(parsed!!.hasUsableData).isFalse()
    }

    @Test
    fun `fenced json is accepted`() {
        val raw = "```json\n{\"calories\":90,\"protein_g\":2,\"carbs_g\":12,\"fat_g\":3}\n```"
        assertThat(AiLabelParser.parse(raw)!!.hasUsableData).isTrue()
    }
}
