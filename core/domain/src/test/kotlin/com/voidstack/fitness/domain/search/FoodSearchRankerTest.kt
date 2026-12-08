package com.voidstack.fitness.domain.search

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FoodSearchRankerTest {

    private fun candidate(
        id: String,
        name: String,
        brand: String? = null,
        verified: Boolean = false,
        popularity: Int = 0,
    ) = SearchCandidate(
        id = id, name = name, brand = brand,
        isVerified = verified, popularity = popularity,
    )

    private val foods = listOf(
        candidate("1", "Chicken Breast", verified = true),
        candidate("2", "Chicken Thigh"),
        candidate("3", "Brown Rice"),
        candidate("4", "White Rice"),
        candidate("5", "Boiled Egg"),
        candidate("6", "Whole Wheat Bread"),
        candidate("7", "Greek Yogurt"),
        candidate("8", "Almond Milk", brand = "Silk"),
        candidate("9", "Banana"),
        candidate("10", "Paneer"),
    )

    @Test
    fun `exact name ranks first`() {
        val results = FoodSearchRanker.rank("banana", foods)
        assertThat(results.first().candidate.name).isEqualTo("Banana")
        assertThat(results.first().matchType).isEqualTo(RankedResult.MatchType.EXACT)
    }

    @Test
    fun `prefix match works`() {
        val results = FoodSearchRanker.rank("chick", foods)
        assertThat(results).isNotEmpty()
        assertThat(results.first().candidate.name).contains("Chicken")
    }

    @Test
    fun `multi token query matches`() {
        val results = FoodSearchRanker.rank("brown rice", foods)
        assertThat(results.first().candidate.name).isEqualTo("Brown Rice")
    }

    @Test
    fun `brand is searchable`() {
        val results = FoodSearchRanker.rank("silk", foods)
        assertThat(results).isNotEmpty()
        assertThat(results.first().candidate.name).isEqualTo("Almond Milk")
    }

    @Test
    fun `typo matches via fuzzy`() {
        val results = FoodSearchRanker.rank("bananna", foods)
        assertThat(results).isNotEmpty()
        assertThat(results.first().candidate.name).isEqualTo("Banana")
        assertThat(results.first().matchType).isEqualTo(RankedResult.MatchType.FUZZY)
    }

    @Test
    fun `nonsense query returns nothing`() {
        val results = FoodSearchRanker.rank("xqzvw", foods)
        assertThat(results).isEmpty()
    }

    @Test
    fun `empty query returns nothing`() {
        assertThat(FoodSearchRanker.rank("", foods)).isEmpty()
    }

    @Test
    fun `limit respected`() {
        val results = FoodSearchRanker.rank("rice", foods, limit = 1)
        assertThat(results).hasSize(1)
    }

    @Test
    fun `verified food outranks unverified on tie`() {
        val tie = listOf(
            candidate("a", "Apple", verified = false),
            candidate("b", "Apple", verified = true),
        )
        val results = FoodSearchRanker.rank("apple", tie)
        assertThat(results.first().candidate.id).isEqualTo("b")
    }

    @Test
    fun `popularity breaks ties`() {
        val tie = listOf(
            candidate("a", "Mango", popularity = 10),
            candidate("b", "Mango", popularity = 90),
        )
        val results = FoodSearchRanker.rank("mango", tie)
        assertThat(results.first().candidate.id).isEqualTo("b")
    }

    @Test
    fun `fuzzy disabled returns only direct matches`() {
        val results = FoodSearchRanker.rank("bananna", foods, allowFuzzy = false)
        assertThat(results).isEmpty()
    }

    @Test
    fun `levenshtein distance correct`() {
        assertThat(FoodSearchRanker.levenshtein("kitten", "sitting")).isEqualTo(3)
        assertThat(FoodSearchRanker.levenshtein("", "abc")).isEqualTo(3)
        assertThat(FoodSearchRanker.levenshtein("abc", "")).isEqualTo(3)
        assertThat(FoodSearchRanker.levenshtein("same", "same")).isEqualTo(0)
    }

    @Test
    fun `normalize lowercases and strips punctuation`() {
        assertThat(FoodSearchRanker.normalize("Chicken, Breast!")).isEqualTo("chicken breast")
        assertThat(FoodSearchRanker.normalize("Crème Brûlée")).isEqualTo("creme brulee")
    }

    @Test
    fun `normalize collapses whitespace`() {
        assertThat(FoodSearchRanker.normalize("a    b")).isEqualTo("a b")
    }

    @Test
    fun `fuzzy score rejects dissimilar`() {
        assertThat(FoodSearchRanker.fuzzyScore("apple", "zzzzz")).isWithin(0.001).of(0.0)
    }

    @Test
    fun `fuzzy score accepts near match`() {
        assertThat(FoodSearchRanker.fuzzyScore("chicken", "chiken")).isGreaterThan(0.5)
    }

    @Test
    fun `suggestions return distinct names`() {
        val suggestions = FoodSearchRanker.suggestions("chick", foods)
        assertThat(suggestions).contains("Chicken Breast")
        assertThat(suggestions).contains("Chicken Thigh")
    }

    @Test
    fun `suggestions empty for short prefix`() {
        assertThat(FoodSearchRanker.suggestions("c", foods)).isEmpty()
    }

    @Test
    fun `user created foods get a boost`() {
        val pool = listOf(
            candidate("core", "Protein Bar"),
            SearchCandidate(id = "mine", name = "Protein Bar", isUserCreated = true),
        )
        val results = FoodSearchRanker.rank("protein bar", pool)
        assertThat(results.first().candidate.id).isEqualTo("mine")
    }

    @Test
    fun `empty candidate list returns empty`() {
        assertThat(FoodSearchRanker.rank("rice", emptyList())).isEmpty()
    }

    @Test
    fun `results sorted descending by score`() {
        val results = FoodSearchRanker.rank("rice", foods)
        for (i in 1 until results.size) {
            assertThat(results[i - 1].score).isAtLeast(results[i].score)
        }
    }
}
