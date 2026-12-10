package com.voidstack.fitness.ai

import com.voidstack.fitness.data.search.FoodSearchRepository
import com.voidstack.fitness.data.search.FoodSearchResult
import com.voidstack.fitness.data.search.SearchOrigin
import com.voidstack.fitness.database.mapper.FoodModel
import com.voidstack.fitness.domain.ai.AiEstimatedMacros
import com.voidstack.fitness.domain.ai.AiFoodDraft
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.testing.MainDispatcherRule
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

/**
 * The safety boundary as executable spec.
 *
 * Two properties matter and are tested from both sides: a local match always
 * wins over the model's numbers, and the model's numbers only survive when no
 * local row exists — flagged as an estimate.
 */
class AiFoodResolverTest {

    @get:Rule
    val main = MainDispatcherRule()

    private fun food(
        id: String = "f1",
        name: String = "Chicken breast",
        kcal: Double = 165.0,
        protein: Double = 31.0,
        servingGrams: Double = 100.0,
    ) = FoodModel(
        id = id,
        name = name,
        nameNormalized = name.lowercase(),
        brand = null,
        barcode = null,
        description = null,
        servingGrams = servingGrams,
        servingDescription = "100 g",
        gramsPerCount = null,
        per100g = Nutrients(
            caloriesKcal = kcal,
            proteinG = protein,
            carbsG = 0.0,
            fatG = 3.6,
        ),
        source = "usda",
        isVerified = true,
        isUserCreated = false,
        popularity = 10,
        category = null,
        aisle = null,
        dietTags = emptyList(),
        allergens = emptyList(),
        createdAt = 0,
        updatedAt = 0,
        remoteRevision = null,
    )

    private fun repository(vararg hits: FoodModel): FoodSearchRepository {
        val repo = mockk<FoodSearchRepository>(relaxed = true)
        coEvery { repo.searchLocal(any(), any()) } returns
            hits.mapIndexed { index, food ->
                FoodSearchResult(food, SearchOrigin.LOCAL, 1.0 - index * 0.1)
            }
        return repo
    }

    @Test
    fun `local match wins and the model's estimate is dropped`() = runTest {
        val resolver = AiFoodResolver(repository(food()))
        val draft = AiFoodDraft(
            query = "chicken breast",
            grams = 150.0,
            fallback = AiEstimatedMacros(kcal = 999.0),
        )

        val item = resolver.resolve(listOf(draft)).single()

        assertThat(item.hasMatch).isTrue()
        assertThat(item.usingEstimate).isFalse()
        assertThat(item.estimate).isNull()
        assertThat(item.calories).isWithin(0.01).of(165.0 * 1.5)
    }

    @Test
    fun `no match but fallback macros become an estimate`() = runTest {
        val resolver = AiFoodResolver(repository())
        val draft = AiFoodDraft(
            query = "grandma's casserole",
            grams = 200.0,
            fallback = AiEstimatedMacros(kcal = 180.0, proteinG = 9.0, carbsG = 14.0, fatG = 9.0),
        )

        val item = resolver.resolve(listOf(draft)).single()

        assertThat(item.hasMatch).isFalse()
        assertThat(item.usingEstimate).isTrue()
        // Per-100g estimate scaled to the requested 200 g.
        assertThat(item.calories).isWithin(0.01).of(360.0)
        assertThat(item.nutrients.proteinG).isWithin(0.01).of(18.0)
    }

    @Test
    fun `no match and no fallback is blocked with a reason`() = runTest {
        val resolver = AiFoodResolver(repository())
        val item = resolver.resolve(listOf(AiFoodDraft("mystery", 100.0))).single()

        assertThat(item.hasMatch).isFalse()
        assertThat(item.usingEstimate).isFalse()
        assertThat(item.blockedReason).isNotNull()
        assertThat(item.calories).isEqualTo(0.0)
    }

    @Test
    fun `portion totals disguised as per-100g are scaled back`() {
        val resolver = AiFoodResolver(repository())
        // 1200 kcal claimed "per 100 g" for a 300 g stew is a portion total.
        val nutrients = resolver.nutrientsFrom(
            AiEstimatedMacros(kcal = 1200.0, proteinG = 60.0),
            per100g = true,
            grams = 300.0,
        )

        assertThat(nutrients).isNotNull()
        assertThat(nutrients!!.caloriesKcal).isWithin(0.01).of(400.0)
        assertThat(nutrients.proteinG).isWithin(0.01).of(20.0)
    }

    @Test
    fun `plausible per-100g numbers are left alone`() {
        val resolver = AiFoodResolver(repository())
        val nutrients = resolver.nutrientsFrom(
            AiEstimatedMacros(kcal = 250.0, proteinG = 12.0),
            per100g = true,
            grams = 300.0,
        )
        assertThat(nutrients!!.caloriesKcal).isWithin(0.01).of(250.0)
    }

    @Test
    fun `macros alone derive calories`() {
        val resolver = AiFoodResolver(repository())
        // 20×4 + 30×4 + 10×9 = 290 kcal
        val nutrients = resolver.nutrientsFrom(
            AiEstimatedMacros(proteinG = 20.0, carbsG = 30.0, fatG = 10.0),
            per100g = true,
        )
        assertThat(nutrients!!.caloriesKcal).isWithin(0.01).of(290.0)
    }

    @Test
    fun `empty macros yield no estimate`() {
        val resolver = AiFoodResolver(repository())
        assertThat(resolver.nutrientsFrom(AiEstimatedMacros(), per100g = true)).isNull()
    }

    @Test
    fun `absurd grams are clamped`() = runTest {
        val resolver = AiFoodResolver(repository())
        val item = resolver.resolve(listOf(AiFoodDraft("rice", 999_999.0))).single()
        assertThat(item.grams).isAtMost(10_000.0)
    }

    @Test
    fun `a search failure does not drop the item`() = runTest {
        val repo = mockk<FoodSearchRepository>(relaxed = true)
        coEvery { repo.searchLocal(any(), any()) } throws IllegalStateException("db gone")
        val resolver = AiFoodResolver(repo)

        val item = resolver.resolve(listOf(AiFoodDraft("rice", 100.0))).single()

        assertThat(item.hasMatch).isFalse()
        assertThat(item.draft.query).isEqualTo("rice")
    }
}
