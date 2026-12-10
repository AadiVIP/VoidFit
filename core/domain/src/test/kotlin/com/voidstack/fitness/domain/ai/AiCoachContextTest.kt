package com.voidstack.fitness.domain.ai

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.domain.analytics.AnalyzedEntry
import com.voidstack.fitness.domain.model.Nutrients
import kotlinx.datetime.LocalDate
import org.junit.Test

/**
 * The coach payload is the only place the app sends anything about the user to a
 * third party, so these tests pin two things: it stays small, and it contains no
 * identifiers.
 */
class AiCoachContextTest {

    private fun entry(
        name: String,
        kcal: Double,
        date: LocalDate,
        protein: Double = 10.0,
    ) = AnalyzedEntry(
        foodName = name,
        meal = "Lunch",
        grams = 150.0,
        nutrients = Nutrients(
            caloriesKcal = kcal,
            proteinG = protein,
            carbsG = 40.0,
            fatG = 12.0,
            fiberG = 4.0,
            sugarG = 6.0,
            saturatedFatG = 3.0,
            sodiumMg = 300.0,
        ),
        epochDay = date.toEpochDays().toLong(),
    )

    private fun input(entries: List<AnalyzedEntry> = defaultEntries()) = AiCoachContext.Input(
        today = LocalDate(2024, 12, 8),
        windowDays = 7,
        entries = entries,
        dailyCalorieTarget = 2200.0,
        dailyProteinTarget = 140.0,
        dailyCarbTarget = 220.0,
        dailyFatTarget = 70.0,
        weighIns = listOf(
            LocalDate(2024, 12, 3) to 82.4,
            LocalDate(2024, 12, 7) to 81.9,
        ),
        streakDays = 5,
        fastingDays = 2,
        adherenceRate = 0.71,
    )

    private fun defaultEntries(): List<AnalyzedEntry> = listOf(
        entry("Chicken breast", 165.0, LocalDate(2024, 12, 6)),
        entry("Boiled rice", 260.0, LocalDate(2024, 12, 6)),
        entry("Greek yoghurt", 120.0, LocalDate(2024, 12, 7), protein = 17.0),
    )

    @Test
    fun `json carries the digest numbers`() {
        val json = AiCoachContext.buildJson(input())
        assertThat(json).contains("\"window_days\":7")
        assertThat(json).contains("\"days_logged\":2")
        assertThat(json).contains("\"streak_days\":5")
        assertThat(json).contains("\"fasting_days\":2")
        assertThat(json).contains("\"top_calorie_sources\"")
        assertThat(json).contains("Chicken breast")
    }

    @Test
    fun `json is valid and parseable by the shared parser`() {
        val json = AiCoachContext.buildJson(input())
        assertThat(AiJson.element(json)).isNotNull()
    }

    @Test
    fun `json contains no identifiers or secrets`() {
        val json = AiCoachContext.buildJson(input())
        // A user id, an email, a device id or a key would all look like this.
        assertThat(json.lowercase()).doesNotContain("@")
        assertThat(json.lowercase()).doesNotContain("apikey")
        assertThat(json.lowercase()).doesNotContain("email")
        assertThat(json.lowercase()).doesNotContain("profile")
        assertThat(json.lowercase()).doesNotContain("token")
    }

    @Test
    fun `payload stays small even with a lot of history`() {
        val today = LocalDate(2024, 12, 8)
        val many = (0 until 400).map { index ->
            entry(
                name = "food-$index",
                kcal = 100.0 + index,
                date = LocalDate.fromEpochDays(today.toEpochDays() - (index % 365)),
            )
        }
        val json = AiCoachContext.buildJson(input(entries = many))
        // A compact 14-day summary, not a full export: comfortably under ~8 KB.
        assertThat(json.length).isLessThan(8_000)
    }

    @Test
    fun `summary text is produced for an empty log`() {
        val text = AiCoachContext.summarize(input(entries = emptyList()))
        assertThat(text).contains("No meals logged")
    }

    @Test
    fun `summary text mentions the numbers when there is data`() {
        val text = AiCoachContext.summarize(input())
        assertThat(text).isNotEmpty()
        assertThat(text).doesNotContain("null")
    }

    @Test
    fun `weight change is only reported when there are two weigh-ins`() {
        val one = input().copy(weighIns = listOf(LocalDate(2024, 12, 7) to 82.0))
        val json = AiCoachContext.buildJson(one)
        assertThat(json).doesNotContain("raw_change_kg")
    }
}
