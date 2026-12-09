package com.voidstack.fitness.catalog.prefill

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.domain.parse.ParsedLabel
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The scanner → custom-food hand-off.
 *
 * This is a process-death boundary encoded as a URL, so it has to survive a
 * round trip through navigation arguments without losing data or throwing on
 * malformed input. The parser is allowed to be partial; the form must still
 * open with whatever was read.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LabelPrefillTest {

    private val full = LabelPrefill(
        calories = 250.0,
        protein = 12.5,
        carbs = 30.0,
        fat = 8.0,
        fiber = 4.5,
        sugar = 6.0,
        saturatedFat = 2.0,
        sodiumMg = 180.0,
        servingGrams = 40.0,
        servingRaw = "1 bar (40 g)",
        confidence = 0.92,
        warnings = listOf("Sodium value looked low", "Serving size assumed"),
    )

    @Test
    fun `encode decode round trips every field`() {
        val decoded = LabelPrefill.decode(full.encode())

        assertThat(decoded).isNotNull()
        assertThat(decoded!!.calories).isEqualTo(250.0)
        assertThat(decoded.protein).isEqualTo(12.5)
        assertThat(decoded.carbs).isEqualTo(30.0)
        assertThat(decoded.fat).isEqualTo(8.0)
        assertThat(decoded.fiber).isEqualTo(4.5)
        assertThat(decoded.sugar).isEqualTo(6.0)
        assertThat(decoded.saturatedFat).isEqualTo(2.0)
        assertThat(decoded.sodiumMg).isEqualTo(180.0)
        assertThat(decoded.servingGrams).isEqualTo(40.0)
        assertThat(decoded.servingRaw).isEqualTo("1 bar (40 g)")
        assertThat(decoded.confidence).isWithin(0.0001).of(0.92)
        assertThat(decoded.warnings).containsExactly(
            "Sodium value looked low", "Serving size assumed",
        ).inOrder()
    }

    @Test
    fun `minimal scan survives with only calories`() {
        val decoded = LabelPrefill.decode(LabelPrefill(calories = 90.0).encode())

        assertThat(decoded).isNotNull()
        assertThat(decoded!!.calories).isEqualTo(90.0)
        assertThat(decoded.protein).isNull()
        assertThat(decoded.warnings).isEmpty()
    }

    @Test
    fun `malformed or empty payloads decode to null instead of throwing`() {
        assertThat(LabelPrefill.decode("")).isNull()
        assertThat(LabelPrefill.decode("v=2&cal=100")).isNull()
        assertThat(LabelPrefill.decode("v=1&p=5&f=3")).isNull() // no calories
        assertThat(LabelPrefill.decode("v=1&cal=not-a-number")).isNull()
        assertThat(LabelPrefill.decode("%%%")).isNull()
    }

    @Test
    fun `fromParsedLabel prefers the per-100g column`() {
        val label = ParsedLabel(
            nutrientsPer100g = Nutrients(caloriesKcal = 200.0, proteinG = 10.0),
            nutrientsPerServing = Nutrients(caloriesKcal = 80.0, proteinG = 4.0),
            servingSizeGrams = 40.0,
            servingSizeRaw = "40 g",
            netQuantityGrams = 160.0,
            foundFields = setOf("calories", "protein"),
            confidence = 0.8,
            warnings = emptyList(),
        )

        val prefill = LabelPrefill.fromParsedLabel(label)!!

        assertThat(prefill.calories).isEqualTo(200.0)
        assertThat(prefill.protein).isEqualTo(10.0)
        assertThat(prefill.servingGrams).isEqualTo(40.0)
    }

    @Test
    fun `fromParsedLabel converts a per-serving column using the serving weight`() {
        val label = ParsedLabel(
            nutrientsPer100g = null,
            nutrientsPerServing = Nutrients(caloriesKcal = 100.0, proteinG = 5.0),
            servingSizeGrams = 40.0,
            servingSizeRaw = "40 g",
            netQuantityGrams = null,
            foundFields = setOf("calories", "protein"),
            confidence = 0.7,
            warnings = listOf("Only a serving column was found"),
        )

        val prefill = LabelPrefill.fromParsedLabel(label)!!

        // 100 kcal per 40 g == 250 kcal per 100 g.
        assertThat(prefill.calories).isWithin(0.001).of(250.0)
        assertThat(prefill.protein).isWithin(0.001).of(12.5)
        assertThat(prefill.servingGrams).isEqualTo(40.0)
    }

    @Test
    fun `fromParsedLabel refuses a per-serving label with no serving weight`() {
        val label = ParsedLabel(
            nutrientsPer100g = null,
            nutrientsPerServing = Nutrients(caloriesKcal = 100.0),
            servingSizeGrams = null,
            servingSizeRaw = null,
            netQuantityGrams = null,
            foundFields = setOf("calories"),
            confidence = 0.5,
            warnings = emptyList(),
        )

        assertThat(LabelPrefill.fromParsedLabel(label)).isNull()
    }

    @Test
    fun `toState shows per-serving numbers for the declared serving`() {
        val state = full.toState()

        // 250 kcal/100 g × 40 g = 100 kcal per bar.
        assertThat(state.loaded).isTrue()
        assertThat(state.servingGrams).isEqualTo("40")
        assertThat(state.calories).isEqualTo("100")
        assertThat(state.protein).isEqualTo("5")
        assertThat(state.carbs).isEqualTo("12")
        assertThat(state.fat).isEqualTo("3.20")
        assertThat(state.prefillSource).isEqualTo("label")
        assertThat(state.warnings).hasSize(2)
    }

    @Test
    fun `toState falls back to 100 g when the label had no serving weight`() {
        val state = LabelPrefill(calories = 90.0, protein = 3.0).toState()

        assertThat(state.servingGrams).isEqualTo("100")
        assertThat(state.calories).isEqualTo("90")
        assertThat(state.protein).isEqualTo("3")
    }
}
