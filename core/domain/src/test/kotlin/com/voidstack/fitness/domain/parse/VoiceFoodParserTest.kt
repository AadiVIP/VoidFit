package com.voidstack.fitness.domain.parse

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.domain.calc.Dimension
import com.voidstack.fitness.domain.calc.FoodUnit
import org.junit.Test
import kotlin.math.abs

class VoiceFoodParserTest {

    @Test
    fun `parses simple grams and food`() {
        val mentions = VoiceFoodParser.parse("200g boiled rice")
        assertThat(mentions).hasSize(1)
        assertThat(mentions[0].quantity).isWithin(0.01).of(200.0)
        assertThat(mentions[0].unit).isEqualTo(FoodUnit.GRAM)
        assertThat(mentions[0].query).isEqualTo("boiled rice")
    }

    @Test
    fun `parses two foods joined by and`() {
        val mentions = VoiceFoodParser.parse("200g boiled rice and 2 eggs")
        assertThat(mentions).hasSize(2)
        assertThat(mentions[0].query).contains("rice")
        assertThat(mentions[1].query).contains("eggs")
        assertThat(mentions[1].quantity).isWithin(0.01).of(2.0)
    }

    @Test
    fun `parses count without unit`() {
        val mentions = VoiceFoodParser.parse("3 eggs")
        assertThat(mentions).hasSize(1)
        assertThat(mentions[0].quantity).isWithin(0.01).of(3.0)
        assertThat(mentions[0].unit).isNull()
    }

    @Test
    fun `parses cup of coffee`() {
        val mentions = VoiceFoodParser.parse("1 cup of coffee")
        assertThat(mentions).hasSize(1)
        assertThat(mentions[0].unit).isEqualTo(FoodUnit.CUP)
        assertThat(mentions[0].query).isEqualTo("coffee")
    }

    @Test
    fun `parses tablespoon of peanut butter`() {
        val mentions = VoiceFoodParser.parse("1 tbsp peanut butter")
        assertThat(mentions).hasSize(1)
        assertThat(mentions[0].unit).isEqualTo(FoodUnit.TABLESPOON)
        assertThat(mentions[0].query).isEqualTo("peanut butter")
    }

    @Test
    fun `parses slices of bread`() {
        val mentions = VoiceFoodParser.parse("3 slices of bread")
        assertThat(mentions).hasSize(1)
        assertThat(mentions[0].quantity).isWithin(0.01).of(3.0)
        assertThat(mentions[0].unit).isEqualTo(FoodUnit.SLICE)
    }

    @Test
    fun `strips leading i ate`() {
        val mentions = VoiceFoodParser.parse("I ate 150g chicken breast")
        assertThat(mentions[0].query).isEqualTo("chicken breast")
        assertThat(mentions[0].quantity).isWithin(0.01).of(150.0)
    }

    @Test
    fun `strips leading i had`() {
        val mentions = VoiceFoodParser.parse("I had 2 bananas")
        assertThat(mentions[0].query).contains("banana")
    }

    @Test
    fun `detects breakfast meal hint`() {
        val mentions = VoiceFoodParser.parse("2 eggs for breakfast")
        assertThat(mentions).hasSize(1)
        assertThat(mentions[0].mealHint).isEqualTo("Breakfast")
        assertThat(mentions[0].query).isEqualTo("eggs")
    }

    @Test
    fun `parses multiple comma separated items`() {
        val mentions = VoiceFoodParser.parse("200g rice, 150g chicken, 100g salad")
        assertThat(mentions).hasSize(3)
        assertThat(mentions.map { it.query }).containsExactly("rice", "chicken", "salad").inOrder()
    }

    @Test
    fun `parses spelled out numbers`() {
        val mentions = VoiceFoodParser.parse("two eggs")
        assertThat(mentions[0].quantity).isWithin(0.01).of(2.0)
    }

    @Test
    fun `parses half`() {
        val mentions = VoiceFoodParser.parse("half avocado")
        assertThat(mentions).hasSize(1)
        assertThat(mentions[0].quantity).isWithin(0.01).of(0.5)
    }

    @Test
    fun `parses fraction`() {
        val mentions = VoiceFoodParser.parse("1/2 cup oats")
        assertThat(mentions).hasSize(1)
        assertThat(mentions[0].quantity).isWithin(0.01).of(0.5)
        assertThat(mentions[0].unit).isEqualTo(FoodUnit.CUP)
    }

    @Test
    fun `parses decimal with dot`() {
        val mentions = VoiceFoodParser.parse("1.5 cups milk")
        assertThat(mentions[0].quantity).isWithin(0.01).of(1.5)
    }

    @Test
    fun `parses decimal with comma`() {
        val mentions = VoiceFoodParser.parse("1,5 cups milk")
        assertThat(mentions[0].quantity).isWithin(0.01).of(1.5)
    }

    @Test
    fun `empty input returns empty list`() {
        assertThat(VoiceFoodParser.parse("")).isEmpty()
        assertThat(VoiceFoodParser.parse("   ")).isEmpty()
    }

    @Test
    fun `pure filler returns empty`() {
        assertThat(VoiceFoodParser.parse("I ate")).isEmpty()
    }

    @Test
    fun `grams precomputed for mass units`() {
        val mentions = VoiceFoodParser.parse("250g paneer")
        assertThat(mentions[0].grams).isNotNull()
        assertThat(mentions[0].grams!!).isWithin(0.01).of(250.0)
    }

    @Test
    fun `kilograms converted to grams`() {
        val mentions = VoiceFoodParser.parse("1 kg potatoes")
        assertThat(mentions[0].grams!!).isWithin(0.1).of(1000.0)
    }

    @Test
    fun `no grams for count mention`() {
        val mentions = VoiceFoodParser.parse("2 eggs")
        assertThat(mentions[0].grams).isNull()
    }

    @Test
    fun `parses x notation`() {
        val mentions = VoiceFoodParser.parse("2 x 100g chicken")
        assertThat(mentions).hasSize(1)
        assertThat(mentions[0].quantity).isWithin(0.01).of(200.0)
        assertThat(mentions[0].unit).isEqualTo(FoodUnit.GRAM)
    }

    @Test
    fun `multiplier for grams mention`() {
        val mention = VoiceFoodParser.parse("200g rice")[0]
        val mult = VoiceFoodParser.multiplierFor(mention, baseServingGrams = 100.0)
        assertThat(mult).isNotNull()
        assertThat(mult!!).isWithin(0.01).of(2.0)
    }

    @Test
    fun `multiplier for count mention uses grams per count`() {
        val mention = VoiceFoodParser.parse("2 eggs")[0]
        val mult = VoiceFoodParser.multiplierFor(
            mention, baseServingGrams = 100.0, gramsPerCount = 50.0,
        )
        assertThat(mult!!).isWithin(0.01).of(1.0)
    }

    @Test
    fun `multiplier null without quantity`() {
        val mention = VoiceFoodParser.parse("rice")[0]
        assertThat(VoiceFoodParser.multiplierFor(mention, 100.0)).isNull()
    }

    @Test
    fun `detect meal standalone`() {
        assertThat(VoiceFoodParser.detectMeal("something for lunch")).isEqualTo("Lunch")
        assertThat(VoiceFoodParser.detectMeal("just water")).isNull()
    }

    @Test
    fun `normalize meal capitalises`() {
        assertThat(VoiceFoodParser.normalizeMeal("dinner")).isEqualTo("Dinner")
        assertThat(VoiceFoodParser.normalizeMeal("snacks")).isEqualTo("Snacks")
    }

    @Test
    fun `ignores unknown unit-like token as food`() {
        val mentions = VoiceFoodParser.parse("2 blorps of goo")
        assertThat(mentions).hasSize(1)
        // "blorps" is not a unit, so it stays in the query.
        assertThat(mentions[0].query).contains("blorps")
    }

    @Test
    fun `query strips filler words`() {
        val mentions = VoiceFoodParser.parse("200g of the rice")
        assertThat(mentions[0].query).isEqualTo("rice")
    }

    @Test
    fun `handles with separator`() {
        val mentions = VoiceFoodParser.parse("1 cup coffee with 30ml milk")
        assertThat(mentions).hasSize(2)
        assertThat(mentions[1].quantity).isWithin(0.01).of(30.0)
        assertThat(mentions[1].unit!!.dimension).isEqualTo(Dimension.VOLUME)
    }
}
