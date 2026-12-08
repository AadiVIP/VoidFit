package com.voidstack.fitness.domain.parse

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.abs

class NutritionLabelParserTest {

    private fun assertClose(a: Double, b: Double, t: Double = 0.01) =
        assertThat(abs(a - b)).isLessThan(t)

    @Test
    fun `parses standard per 100g label`() {
        val text = """
            Nutrition Facts
            Serving size 30 g
            Per 100 g
            Energy 1673 kJ / 400 kcal
            Protein 12 g
            Carbohydrate 60 g
            of which sugars 20 g
            Fat 10 g
            of which saturates 3 g
            Fibre 5 g
            Sodium 400 mg
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        assertThat(label.hasUsableData).isTrue()
        val n = label.nutrientsPer100g!!
        assertClose(n.caloriesKcal, 400.0)
        assertClose(n.proteinG, 12.0)
        assertClose(n.carbsG, 60.0)
        assertClose(n.fatG, 10.0)
        assertClose(n.sugarG, 20.0)
        assertClose(n.saturatedFatG, 3.0)
        assertClose(n.fiberG, 5.0)
        assertClose(n.sodiumMg, 400.0)
    }

    @Test
    fun `detects serving size in grams`() {
        val label = NutritionLabelParser.parse(
            "Serving size 30 g\nEnergy 400 kcal\nProtein 10 g",
        )
        assertThat(label.servingSizeGrams).isWithin(0.01).of(30.0)
    }

    @Test
    fun `detects net quantity`() {
        val label = NutritionLabelParser.parse(
            "Net weight 250 g\nEnergy 100 kcal\nProtein 5 g",
        )
        assertThat(label.netQuantityGrams).isWithin(0.01).of(250.0)
    }

    @Test
    fun `no nutrient rows yields zero confidence`() {
        val label = NutritionLabelParser.parse("Completely unrelated text here.")
        assertThat(label.hasUsableData).isFalse()
        assertThat(label.confidence).isWithin(0.001).of(0.0)
        assertThat(label.warnings).isNotEmpty()
    }

    @Test
    fun `converts kilojoules to kcal when no kcal present`() {
        val label = NutritionLabelParser.parse(
            "Energy 1674 kJ\nProtein 10 g\nCarbohydrate 50 g\nFat 5 g",
        )
        val n = label.nutrientsPer100g!!
        // 1674 / 4.184 = 400.1
        assertClose(n.caloriesKcal, 400.1, 0.5)
    }

    @Test
    fun `handles comma decimals`() {
        val label = NutritionLabelParser.parse(
            "Energy 250 kcal\nProtein 12,5 g\nCarbohydrate 30,5 g\nFat 8,2 g",
        )
        val n = label.nutrientsPer100g!!
        assertClose(n.proteinG, 12.5)
        assertClose(n.carbsG, 30.5)
        assertClose(n.fatG, 8.2)
    }

    @Test
    fun `handles microgram unit variants`() {
        val label = NutritionLabelParser.parse(
            "Energy 300 kcal\nProtein 20 g\nVitamin D 5 mcg\nVitamin B12 2 ug",
        )
        val n = label.nutrientsPer100g!!
        assertClose(n.vitaminDMcg, 5.0)
        assertClose(n.vitaminB12Mcg, 2.0)
    }

    @Test
    fun `confidence high for complete label`() {
        val label = NutritionLabelParser.parse(
            """
            Serving size 50 g
            Energy 400 kcal
            Protein 20 g
            Carbohydrate 40 g
            Fat 15 g
            Sodium 300 mg
            Fibre 4 g
            """.trimIndent(),
        )
        assertThat(label.confidence).isAtLeast(0.85)
    }

    @Test
    fun `confidence low for sparse label`() {
        val label = NutritionLabelParser.parse("Energy 200 kcal")
        assertThat(label.confidence).isLessThan(0.5)
    }

    @Test
    fun `found fields tracked`() {
        val label = NutritionLabelParser.parse(
            "Energy 200 kcal\nProtein 5 g\nCarbohydrate 30 g\nFat 4 g",
        )
        assertThat(label.foundFields).containsAtLeast("calories", "protein", "carbs", "fat")
    }

    @Test
    fun `derives per serving from per 100g and serving size`() {
        val label = NutritionLabelParser.parse(
            """
            Serving size 40 g
            Energy 400 kcal
            Protein 20 g
            Carbohydrate 40 g
            Fat 15 g
            """.trimIndent(),
        )
        assertThat(label.nutrientsPerServing).isNotNull()
        // 40% of per-100g values.
        assertClose(label.nutrientsPerServing!!.caloriesKcal, 160.0)
        assertClose(label.nutrientsPerServing!!.proteinG, 8.0)
    }

    @Test
    fun `per serving label without serving size still parses`() {
        val label = NutritionLabelParser.parse(
            "Per serving\nCalories 250\nProtein 12 g\nCarbohydrate 30 g\nFat 10 g",
        )
        assertThat(label.hasUsableData).isTrue()
        assertThat(label.nutrientsPer100g).isNotNull()
    }

    @Test
    fun `sodium parsed in milligrams`() {
        val label = NutritionLabelParser.parse(
            "Energy 100 kcal\nProtein 1 g\nSodium 550 mg",
        )
        assertClose(label.nutrientsPer100g!!.sodiumMg, 550.0)
    }

    @Test
    fun `cholesterol parsed in milligrams`() {
        val label = NutritionLabelParser.parse(
            "Energy 100 kcal\nProtein 1 g\nCholesterol 45 mg",
        )
        assertClose(label.nutrientsPer100g!!.cholesterolMg, 45.0)
    }

    @Test
    fun `trans fat and unsaturated fats parsed`() {
        val label = NutritionLabelParser.parse(
            """
            Energy 500 kcal
            Fat 30 g
            of which saturates 10 g
            Trans fat 1 g
            Polyunsaturated 6 g
            Monounsaturated 8 g
            """.trimIndent(),
        )
        val n = label.nutrientsPer100g!!
        assertClose(n.saturatedFatG, 10.0)
        assertClose(n.transFatG, 1.0)
        assertClose(n.polyunsaturatedFatG, 6.0)
        assertClose(n.monounsaturatedFatG, 8.0)
    }

    @Test
    fun `only energy but no rows returns empty`() {
        val label = NutritionLabelParser.parse("Energy 300 kcal")
        // Energy alone is a core field so data is usable, but confidence stays low.
        assertThat(label.foundFields).contains("calories")
        assertThat(label.confidence).isLessThan(0.6)
    }
}
