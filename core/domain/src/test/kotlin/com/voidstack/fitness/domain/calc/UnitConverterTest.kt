package com.voidstack.fitness.domain.calc

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.abs

class UnitConverterTest {

    private fun assertClose(a: Double, b: Double, t: Double = 0.01) =
        assertThat(abs(a - b)).isLessThan(t)

    @Test
    fun `gram is base unit`() {
        assertClose(UnitConverter.toBase(100.0, FoodUnit.GRAM), 100.0)
    }

    @Test
    fun `kilogram to grams`() {
        assertClose(UnitConverter.toBase(1.5, FoodUnit.KILOGRAM), 1500.0)
    }

    @Test
    fun `ounce to grams`() {
        assertClose(UnitConverter.toBase(1.0, FoodUnit.OUNCE), 28.3495, 0.001)
    }

    @Test
    fun `pound to grams`() {
        assertClose(UnitConverter.toBase(1.0, FoodUnit.POUND), 453.59237, 0.001)
    }

    @Test
    fun `litre to millilitres`() {
        assertClose(UnitConverter.toBase(2.0, FoodUnit.LITRE), 2000.0)
    }

    @Test
    fun `teaspoon to millilitres`() {
        assertClose(UnitConverter.toBase(1.0, FoodUnit.TEASPOON), 4.9289, 0.001)
    }

    @Test
    fun `tablespoon to millilitres`() {
        assertClose(UnitConverter.toBase(1.0, FoodUnit.TABLESPOON), 14.7868, 0.001)
    }

    @Test
    fun `cup to millilitres`() {
        assertClose(UnitConverter.toBase(1.0, FoodUnit.CUP), 236.588, 0.01)
    }

    @Test
    fun `three teaspoons equal one tablespoon`() {
        val tsp = UnitConverter.toBase(3.0, FoodUnit.TEASPOON)
        val tbsp = UnitConverter.toBase(1.0, FoodUnit.TABLESPOON)
        assertClose(tsp, tbsp, 0.02)
    }

    @Test
    fun `sixteen tablespoons equal one cup`() {
        val tbsp = UnitConverter.toBase(16.0, FoodUnit.TABLESPOON)
        val cup = UnitConverter.toBase(1.0, FoodUnit.CUP)
        assertClose(tbsp, cup, 0.05)
    }

    @Test
    fun `convert same dimension mass`() {
        val result = UnitConverter.convert(500.0, FoodUnit.GRAM, FoodUnit.KILOGRAM)
        assertThat(result).isNotNull()
        assertClose(result!!.baseValue, 0.5)
    }

    @Test
    fun `convert across dimensions returns null`() {
        assertThat(UnitConverter.convert(1.0, FoodUnit.GRAM, FoodUnit.CUP)).isNull()
    }

    @Test
    fun `grams to grams is identity`() {
        val r = UnitConverter.toGrams(250.0, FoodUnit.GRAM)
        assertClose(r.grams, 250.0)
        assertThat(r.exact).isTrue()
    }

    @Test
    fun `volume to grams uses default water density`() {
        val r = UnitConverter.toGrams(100.0, FoodUnit.MILLILITRE)
        assertClose(r.grams, 100.0)
    }

    @Test
    fun `volume to grams uses custom density`() {
        // Oil density ~0.92
        val r = UnitConverter.toGrams(100.0, FoodUnit.MILLILITRE, densityGPerMl = 0.92)
        assertClose(r.grams, 92.0)
    }

    @Test
    fun `count to grams requires per count weight`() {
        val r = UnitConverter.toGrams(2.0, FoodUnit.PIECE)
        assertThat(r.grams.isNaN()).isTrue()
        assertThat(r.exact).isFalse()
    }

    @Test
    fun `count to grams uses serving metadata`() {
        val serving = ServingInfo(unit = FoodUnit.PIECE, baseAmount = 1.0, gramsPerCount = 50.0)
        val r = UnitConverter.toGrams(3.0, FoodUnit.PIECE, serving)
        assertClose(r.grams, 150.0)
        assertThat(r.exact).isTrue()
    }

    @Test
    fun `serving grams for mass serving`() {
        val serving = ServingInfo(unit = FoodUnit.GRAM, baseAmount = 150.0)
        assertClose(UnitConverter.servingGrams(serving), 150.0)
    }

    @Test
    fun `serving grams for volume serving applies density`() {
        val serving = ServingInfo(unit = FoodUnit.CUP, baseAmount = 1.0, densityGPerMl = 1.03)
        assertClose(UnitConverter.servingGrams(serving), 243.686, 0.01)
    }

    @Test
    fun `serving grams for count serving`() {
        val serving = ServingInfo(unit = FoodUnit.SLICE, baseAmount = 2.0, gramsPerCount = 30.0)
        assertClose(UnitConverter.servingGrams(serving), 60.0)
    }

    @Test
    fun `aggregate sums resolvable and reports unresolvable`() {
        val (total, unresolved) = UnitConverter.aggregateIngredients(
            listOf(
                Triple(200.0, FoodUnit.GRAM, null),
                Triple(0.3, FoodUnit.KILOGRAM, null),
                Triple(2.0, FoodUnit.PIECE, null),
            ),
        )
        assertClose(total, 500.0)
        assertThat(unresolved.size).isEqualTo(1)
    }

    @Test
    fun `humanize grams switches to kg above thousand`() {
        assertThat(UnitConverter.humanizeGrams(1500.0)).isEqualTo("1.50 kg")
    }

    @Test
    fun `humanize grams below hundred uses whole grams`() {
        assertThat(UnitConverter.humanizeGrams(250.0)).isEqualTo("250 g")
    }

    @Test
    fun `humanize ml switches to litres`() {
        assertThat(UnitConverter.humanizeMl(2500.0)).isEqualTo("2.50 L")
    }

    @Test
    fun `ml to fl oz conversion`() {
        assertClose(UnitConverter.mlToFlOz(1000.0), 33.814, 0.01)
    }

    @Test
    fun `fl oz to ml round trip`() {
        val ml = UnitConverter.flOzToMl(8.0)
        assertClose(ml, 236.588, 0.01)
        assertClose(UnitConverter.mlToFlOz(ml), 8.0, 0.001)
    }

    @Test
    fun `kg to lb conversion`() {
        assertClose(UnitConverter.kgToLb(1.0), 2.20462, 0.001)
    }

    @Test
    fun `lb to kg round trip`() {
        assertClose(UnitConverter.lbToKg(UnitConverter.kgToLb(75.0)), 75.0, 0.001)
    }

    @Test
    fun `cm to inches`() {
        assertClose(UnitConverter.cmToIn(180.0), 70.866, 0.01)
    }

    @Test
    fun `inches to cm round trip`() {
        assertClose(UnitConverter.inToCm(UnitConverter.cmToIn(170.0)), 170.0, 0.001)
    }

    @Test
    fun `unit parse handles aliases`() {
        assertThat(FoodUnit.parse("grams")).isEqualTo(FoodUnit.GRAM)
        assertThat(FoodUnit.parse("G")).isEqualTo(FoodUnit.GRAM)
        assertThat(FoodUnit.parse("lbs")).isEqualTo(FoodUnit.POUND)
        assertThat(FoodUnit.parse("tbsp")).isEqualTo(FoodUnit.TABLESPOON)
        assertThat(FoodUnit.parse("tablespoons")).isEqualTo(FoodUnit.TABLESPOON)
    }

    @Test
    fun `unit parse trims trailing period`() {
        assertThat(FoodUnit.parse("g.")).isEqualTo(FoodUnit.GRAM)
    }

    @Test
    fun `unit parse returns null for unknown token`() {
        assertThat(FoodUnit.parse("blorp")).isNull()
    }

    @Test
    fun `unit parse returns null for empty`() {
        assertThat(FoodUnit.parse("  ")).isNull()
    }

    @Test
    fun `units of dimension filtered correctly`() {
        val mass = FoodUnit.ofDimension(Dimension.MASS)
        assertThat(mass).containsAtLeast(FoodUnit.GRAM, FoodUnit.KILOGRAM, FoodUnit.OUNCE)
        assertThat(mass).doesNotContain(FoodUnit.CUP)
    }
}
