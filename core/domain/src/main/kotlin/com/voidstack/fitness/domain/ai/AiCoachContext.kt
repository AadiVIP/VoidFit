package com.voidstack.fitness.domain.ai

import com.voidstack.fitness.domain.analytics.AnalyzedEntry
import com.voidstack.fitness.domain.analytics.FoodAnalysis
import com.voidstack.fitness.domain.analytics.WeeklyDigestBuilder
import com.voidstack.fitness.domain.calc.AdaptiveTdee
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.round

/**
 * Builds the coach's context from data the app already computed.
 *
 * Two hard rules, both structural rather than policed after the fact:
 *
 *  1. **No identifiers.** The builder takes only numbers and food *names*. It
 *     has no access to the profile row, the backup, the Health Connect ids or
 *     the API key, so no code path here can leak them.
 *  2. **Bounded.** Every list is capped and every number is rounded, so a user
 *     with three years of logs sends the same small payload as a new user.
 *     Token cost is a product surface: a coach that quietly costs 20k tokens per
 *     question is a coach people turn off.
 */
object AiCoachContext {

    /** What the builder needs; assembled by the Progress layer, not Room. */
    data class Input(
        val today: LocalDate,
        val windowDays: Int,
        val entries: List<AnalyzedEntry>,
        val dailyCalorieTarget: Double,
        val dailyProteinTarget: Double,
        val dailyCarbTarget: Double,
        val dailyFatTarget: Double,
        /** Weigh-ins inside the window, oldest first, kg. */
        val weighIns: List<Pair<LocalDate, Double>>,
        val streakDays: Int,
        val fastingDays: Int,
        val adherenceRate: Double,
    )

    /** Detail caps that keep the payload small and predictable. */
    private const val MAX_TOP_FOODS = 8
    private const val MAX_DAYS_LOGGED = 14

    fun buildJson(input: Input): String {
        val digest = WeeklyDigestBuilder.build(
            entries = input.entries,
            windowDays = input.windowDays,
            dailyCalorieTarget = input.dailyCalorieTarget,
            weightChangeKg = rawWeightChange(input.weighIns),
            trendWeightChangeKg = trendWeightChange(input.weighIns),
            fastingSessionsCount = input.fastingDays,
            streakDays = input.streakDays,
        )
        val report = FoodAnalysis.analyze(input.entries, input.windowDays)
        val trends = AdaptiveTdee.ewmaWeights(input.weighIns.map { it.second })

        val json = buildJsonObject {
            put("window_days", input.windowDays)
            put("days_logged", digest.daysLogged)
            put("goals", buildJsonObject {
                put("kcal", round1(input.dailyCalorieTarget))
                put("protein_g", round1(input.dailyProteinTarget))
                put("carbs_g", round1(input.dailyCarbTarget))
                put("fat_g", round1(input.dailyFatTarget))
            })
            put("averages", buildJsonObject {
                put("kcal", round1(digest.averageCalories))
                put("protein_g", round1(digest.averageProtein))
                put("carbs_g", round1(digest.averageCarbs))
                put("fat_g", round1(digest.averageFat))
                put("fiber_g", round1(digest.averageFiber))
                put("sodium_mg", round1(digest.averageSodiumMg))
            })
            put("adherence_rate", round2(input.adherenceRate))
            put("calorie_delta_from_target", round1(digest.calorieDeltaFromTarget))
            put("streak_days", input.streakDays)
            put("fasting_days", input.fastingDays)
            put("weight", buildJsonObject {
                digest.weightChangeKg?.let { put("raw_change_kg", round1(it)) }
                digest.trendWeightChangeKg?.let { put("trend_change_kg", round1(it)) }
                input.weighIns.lastOrNull()?.let { (_, kg) -> put("latest_kg", round1(kg)) }
                trends.lastOrNull()?.let { put("trend_kg", round1(it)) }
            })
            put("top_calorie_sources", buildJsonArray {
                report.calories.top.take(MAX_TOP_FOODS).forEach { food ->
                    add(buildJsonObject {
                        put("name", food.foodName)
                        put("kcal", round1(food.totalValue))
                        put("days_appeared", food.daysConsumed)
                    })
                }
            })
            put("top_protein_sources", buildJsonArray {
                report.protein.top.take(MAX_TOP_FOODS).forEach { food ->
                    add(buildJsonObject {
                        put("name", food.foodName)
                        put("protein_g", round1(food.totalValue))
                    })
                }
            })
            put("daily_kcal", buildJsonArray {
                dailyCalories(input).take(MAX_DAYS_LOGGED).forEach { (date, kcal) ->
                    add(buildJsonObject {
                        put("date", date.toString())
                        put("kcal", round1(kcal))
                    })
                }
            })
        }
        return json.toString()
    }

    /**
     * The same numbers as [buildJson] but as one readable paragraph, used for the
     * deterministic digest card the chat sits next to.
     */
    fun summarize(input: Input): String {
        val digest = WeeklyDigestBuilder.build(
            entries = input.entries,
            windowDays = input.windowDays,
            dailyCalorieTarget = input.dailyCalorieTarget,
            weightChangeKg = rawWeightChange(input.weighIns),
            trendWeightChangeKg = trendWeightChange(input.weighIns),
            fastingSessionsCount = input.fastingDays,
            streakDays = input.streakDays,
        )
        return WeeklyDigestBuilder.summarize(digest)
    }

    private fun dailyCalories(input: Input): List<Pair<LocalDate, Double>> =
        input.entries
            .groupBy { it.epochDay }
            .map { (epochDay, dayEntries) ->
                LocalDate.fromEpochDays(epochDay.toInt()) to
                    dayEntries.sumOf { it.nutrients.caloriesKcal }
            }
            .sortedByDescending { it.first }
            .take(MAX_DAYS_LOGGED)

    private fun rawWeightChange(weighIns: List<Pair<LocalDate, Double>>): Double? =
        if (weighIns.size >= 2) weighIns.last().second - weighIns.first().second else null

    private fun trendWeightChange(weighIns: List<Pair<LocalDate, Double>>): Double? {
        if (weighIns.size < 2) return null
        val trends = AdaptiveTdee.ewmaWeights(weighIns.map { it.second })
        return (trends.lastOrNull() ?: return null) - (trends.firstOrNull() ?: return null)
    }

    private fun round1(value: Double): Double = round(value * 10.0) / 10.0
    private fun round2(value: Double): Double = round(value * 100.0) / 100.0
}
