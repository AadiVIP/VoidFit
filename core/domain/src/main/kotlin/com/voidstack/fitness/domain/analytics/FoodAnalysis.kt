package com.voidstack.fitness.domain.analytics

import com.voidstack.fitness.domain.model.Nutrients
import kotlin.math.abs
import kotlin.math.roundToInt

/** One food entry as needed for analysis. */
data class AnalyzedEntry(
    val foodName: String,
    val meal: String,
    val grams: Double,
    val nutrients: Nutrients,
    val epochDay: Long,
)

/** A food's aggregate contribution to one nutrient across the window. */
data class FoodContribution(
    val foodName: String,
    val totalValue: Double,
    val percentOfTotal: Double,
    val daysConsumed: Int,
    val occurrences: Int,
    val averagePerDay: Double,
)

data class NutrientAnalysis(
    val nutrientKey: String,
    val nutrientLabel: String,
    val unit: String,
    val total: Double,
    val dailyAverage: Double,
    val top: List<FoodContribution>,
    val highestDayValue: Double,
    val highestDay: Long?,
)

data class FoodAnalysisReport(
    val windowDays: Int,
    val entriesAnalyzed: Int,
    val calories: NutrientAnalysis,
    val protein: NutrientAnalysis,
    val carbs: NutrientAnalysis,
    val fat: NutrientAnalysis,
    val sugar: NutrientAnalysis,
    val sodium: NutrientAnalysis,
    val saturatedFat: NutrientAnalysis,
    val fiber: NutrientAnalysis,
    val worstCalorieFoods: List<FoodContribution>,
    val bestProteinFoods: List<FoodContribution>,
    val mostFrequentFoods: List<FoodContribution>,
)

/** Deterministic SQL-equivalent analytics over diary entries. */
object FoodAnalysis {

    fun analyze(entries: List<AnalyzedEntry>, windowDays: Int): FoodAnalysisReport {
        require(windowDays > 0) { "windowDays must be positive" }
        return FoodAnalysisReport(
            windowDays = windowDays,
            entriesAnalyzed = entries.size,
            calories = analyzeNutrient(entries, windowDays, "calories", "Calories", "kcal") { it.caloriesKcal },
            protein = analyzeNutrient(entries, windowDays, "protein", "Protein", "g") { it.proteinG },
            carbs = analyzeNutrient(entries, windowDays, "carbs", "Carbs", "g") { it.carbsG },
            fat = analyzeNutrient(entries, windowDays, "fat", "Fat", "g") { it.fatG },
            sugar = analyzeNutrient(entries, windowDays, "sugar", "Sugar", "g") { it.sugarG },
            sodium = analyzeNutrient(entries, windowDays, "sodium", "Sodium", "mg") { it.sodiumMg },
            saturatedFat = analyzeNutrient(entries, windowDays, "satfat", "Saturated fat", "g") { it.saturatedFatG },
            fiber = analyzeNutrient(entries, windowDays, "fiber", "Fiber", "g") { it.fiberG },
            worstCalorieFoods = rankBy(entries, windowDays) { it.caloriesKcal }.take(10),
            bestProteinFoods = rankByDensity(entries) { e -> e.nutrients.proteinG }.take(10),
            mostFrequentFoods = rankByFrequency(entries).take(10),
        )
    }

    private fun analyzeNutrient(
        entries: List<AnalyzedEntry>,
        windowDays: Int,
        key: String,
        label: String,
        unit: String,
        selector: (Nutrients) -> Double,
    ): NutrientAnalysis {
        val total = entries.sumOf { selector(it.nutrients) }
        val byDay = entries.groupBy { it.epochDay }
            .mapValues { (_, list) -> list.sumOf { selector(it.nutrients) } }
        val highest = byDay.maxByOrNull { it.value }

        return NutrientAnalysis(
            nutrientKey = key,
            nutrientLabel = label,
            unit = unit,
            total = total,
            dailyAverage = total / windowDays,
            top = rankBy(entries, windowDays, selector).take(8),
            highestDayValue = highest?.value ?: 0.0,
            highestDay = highest?.key,
        )
    }

    private fun rankBy(
        entries: List<AnalyzedEntry>,
        windowDays: Int,
        selector: (Nutrients) -> Double,
    ): List<FoodContribution> {
        val grouped = entries.groupBy { it.foodName.lowercase().trim() }
        val grandTotal = entries.sumOf { selector(it.nutrients) }.takeIf { it > 0 } ?: 1.0
        return grouped.map { (key, list) ->
            val value = list.sumOf { selector(it.nutrients) }
            FoodContribution(
                foodName = list.first().foodName,
                totalValue = value,
                percentOfTotal = value / grandTotal * 100.0,
                daysConsumed = list.map { it.epochDay }.distinct().size,
                occurrences = list.size,
                averagePerDay = value / windowDays,
            )
        }.sortedByDescending { it.totalValue }
    }

    /** Ranks by grams of nutrient per 100 kcal — floats nutrient-dense foods up. */
    private fun rankByDensity(
        entries: List<AnalyzedEntry>,
        selector: (AnalyzedEntry) -> Double,
    ): List<FoodContribution> {
        val grouped = entries.groupBy { it.foodName.lowercase().trim() }
        return grouped.map { (_, list) ->
            val nutrient = list.sumOf { selector(it) }
            val kcal = list.sumOf { it.nutrients.caloriesKcal }.takeIf { it > 0 } ?: 1.0
            val density = nutrient / kcal * 100.0
            FoodContribution(
                foodName = list.first().foodName,
                totalValue = density,
                percentOfTotal = 0.0,
                daysConsumed = list.map { it.epochDay }.distinct().size,
                occurrences = list.size,
                averagePerDay = nutrient / list.size,
            )
        }.sortedByDescending { it.totalValue }
    }

    private fun rankByFrequency(entries: List<AnalyzedEntry>): List<FoodContribution> {
        val grouped = entries.groupBy { it.foodName.lowercase().trim() }
        val total = entries.size.takeIf { it > 0 } ?: 1
        return grouped.map { (_, list) ->
            FoodContribution(
                foodName = list.first().foodName,
                totalValue = list.size.toDouble(),
                percentOfTotal = list.size.toDouble() / total * 100.0,
                daysConsumed = list.map { it.epochDay }.distinct().size,
                occurrences = list.size,
                averagePerDay = 0.0,
            )
        }.sortedByDescending { it.occurrences }
    }

    /**
     * "Worst offenders" score: high calorie contribution, high sodium, high
     * saturated fat or high sugar. Deterministic weighted rank, no ML.
     */
    fun scoreOffenders(
        entries: List<AnalyzedEntry>,
        windowDays: Int,
        sodiumDailyTargetMg: Double = 2300.0,
        satFatDailyTargetG: Double = 20.0,
        addedSugarDailyTargetG: Double = 50.0,
    ): List<Pair<String, Double>> {
        val grouped = entries.groupBy { it.foodName.lowercase().trim() }
        return grouped.map { (_, list) ->
            val n = list.fold(Nutrients.EMPTY) { a, e -> a + e.nutrients }
            val score =
                (n.sodiumMg / (sodiumDailyTargetMg * windowDays)) * 40.0 +
                    (n.saturatedFatG / (satFatDailyTargetG * windowDays)) * 30.0 +
                    (n.addedSugarG / (addedSugarDailyTargetG * windowDays)) * 30.0
            list.first().foodName to score
        }.sortedByDescending { it.second }
    }
}

/** A weekly digest the Progress tab renders as cards. */
data class WeeklyDigest(
    val windowDays: Int,
    val averageCalories: Double,
    val averageProtein: Double,
    val averageCarbs: Double,
    val averageFat: Double,
    val averageFiber: Double,
    val averageSodiumMg: Double,
    val daysLogged: Int,
    val caloricTarget: Double,
    val adherenceRate: Double,
    val calorieDeltaFromTarget: Double,
    val weightChangeKg: Double?,
    val trendWeightChangeKg: Double?,
    val fastingDays: Int,
    val streakDays: Int,
)

object WeeklyDigestBuilder {

    fun build(
        entries: List<AnalyzedEntry>,
        windowDays: Int,
        dailyCalorieTarget: Double,
        weightChangeKg: Double?,
        trendWeightChangeKg: Double?,
        fastingSessionsCount: Int,
        streakDays: Int,
    ): WeeklyDigest {
        val byDay = entries.groupBy { it.epochDay }
        val daysLogged = byDay.size
        val days = daysLogged.coerceAtLeast(1)

        fun avgOf(selector: (Nutrients) -> Double): Double =
            entries.sumOf { selector(it.nutrients) } / days

        val avgCalories = avgOf { it.caloriesKcal }
        val withinTolerance = byDay.values.count { list ->
            val kcal = list.sumOf { it.nutrients.caloriesKcal }
            dailyCalorieTarget <= 0.0 ||
                abs(kcal - dailyCalorieTarget) / dailyCalorieTarget <= 0.10
        }

        return WeeklyDigest(
            windowDays = windowDays,
            averageCalories = avgCalories,
            averageProtein = avgOf { it.proteinG },
            averageCarbs = avgOf { it.carbsG },
            averageFat = avgOf { it.fatG },
            averageFiber = avgOf { it.fiberG },
            averageSodiumMg = avgOf { it.sodiumMg },
            daysLogged = daysLogged,
            caloricTarget = dailyCalorieTarget,
            adherenceRate = if (daysLogged == 0) 0.0 else withinTolerance.toDouble() / daysLogged,
            calorieDeltaFromTarget = avgCalories - dailyCalorieTarget,
            weightChangeKg = weightChangeKg,
            trendWeightChangeKg = trendWeightChangeKg,
            fastingDays = fastingSessionsCount,
            streakDays = streakDays,
        )
    }

    /** Text summary used by both the digest card and the AI coach fallback. */
    fun summarize(digest: WeeklyDigest): String {
        if (digest.daysLogged == 0) return "No meals logged in the last ${digest.windowDays} days."
        val sb = StringBuilder()
        sb.append("You logged ${digest.daysLogged} of ${digest.windowDays} days ")
        sb.append("and averaged ${digest.averageCalories.roundToInt()} kcal ")
        val delta = digest.calorieDeltaFromTarget.roundToInt()
        sb.append(
            when {
                delta > 0 -> "(+$delta over target). "
                delta < 0 -> "($delta under target). "
                else -> "(right on target). "
            },
        )
        sb.append("Protein averaged ${digest.averageProtein.roundToInt()} g, ")
        sb.append("fiber ${digest.averageFiber.roundToInt()} g, ")
        sb.append("sodium ${digest.averageSodiumMg.roundToInt()} mg. ")
        digest.trendWeightChangeKg?.let {
            sb.append("Trend weight moved ${"%.2f".format(it)} kg. ")
        }
        return sb.toString().trim()
    }
}

/**
 * Deterministic rule-based coach. Produces the same insight cards when the AI
 * layer is disabled — the spec's required graceful fallback.
 */
enum class InsightSeverity { POSITIVE, NEUTRAL, ATTENTION }

data class Insight(
    val id: String,
    val title: String,
    val body: String,
    val severity: InsightSeverity,
)

object RuleBasedCoach {

    fun insights(
        digest: WeeklyDigest,
        dailyProteinTarget: Double,
        fiberTargetG: Double = 28.0,
        sodiumLimitMg: Double = 2300.0,
        weekdayVsWeekendSplit: Boolean = true,
    ): List<Insight> {
        val out = mutableListOf<Insight>()

        if (digest.daysLogged == 0) {
            out += Insight(
                id = "no_data",
                title = "No data yet",
                body = "Log a few meals and your first insights will appear here.",
                severity = InsightSeverity.NEUTRAL,
            )
            return out
        }

        // Protein adequacy.
        val proteinRatio = if (dailyProteinTarget > 0) digest.averageProtein / dailyProteinTarget else 1.0
        if (proteinRatio < 0.85) {
            val gap = (dailyProteinTarget - digest.averageProtein).roundToInt()
            out += Insight(
                id = "protein_low",
                title = "Protein running low",
                body = "You averaged ${digest.averageProtein.roundToInt()} g/day, about " +
                    "$gap g under your ${dailyProteinTarget.roundToInt()} g target. " +
                    "A single 200 g serving of Greek yogurt or 150 g chicken closes that gap.",
                severity = InsightSeverity.ATTENTION,
            )
        } else if (proteinRatio >= 1.0) {
            out += Insight(
                id = "protein_hit",
                title = "Protein target hit",
                body = "Averaging ${digest.averageProtein.roundToInt()} g/day, " +
                    "you met your protein goal. That supports muscle retention in a deficit.",
                severity = InsightSeverity.POSITIVE,
            )
        }

        // Fiber.
        if (digest.averageFiber < fiberTargetG * 0.7) {
            out += Insight(
                id = "fiber_low",
                title = "Fiber below target",
                body = "Fiber averaged ${digest.averageFiber.roundToInt()} g of ${fiberTargetG.roundToInt()} g. " +
                    "Add lentils, beans or berries to two meals to close most of the gap.",
                severity = InsightSeverity.ATTENTION,
            )
        }

        // Sodium.
        if (digest.averageSodiumMg > sodiumLimitMg * 1.1) {
            out += Insight(
                id = "sodium_high",
                title = "High sodium intake",
                body = "Sodium averaged ${digest.averageSodiumMg.roundToInt()} mg/day, above the " +
                    "${sodiumLimitMg.roundToInt()} mg guideline. Packaged sauces and bread are usual drivers.",
                severity = InsightSeverity.ATTENTION,
            )
        }

        // Adherence.
        when {
            digest.adherenceRate >= 0.8 -> out += Insight(
                id = "adherence_high",
                title = "Strong adherence",
                body = "${(digest.adherenceRate * 100).roundToInt()}% of logged days landed within " +
                    "10% of your calorie target. Keep the same meal structure.",
                severity = InsightSeverity.POSITIVE,
            )
            digest.adherenceRate < 0.5 -> out += Insight(
                id = "adherence_low",
                title = "Calorie target drifting",
                body = "Only ${(digest.adherenceRate * 100).roundToInt()}% of days were within 10% of target. " +
                    "Pre-logging tomorrow's meals usually fixes this fastest.",
                severity = InsightSeverity.ATTENTION,
            )
        }

        // Weight trend coherence.
        digest.trendWeightChangeKg?.let { delta ->
            val caloricDriven = digest.calorieDeltaFromTarget * 7.0 / 7700.0 * -1.0
            if (abs(delta - caloricDriven) > 0.45) {
                out += Insight(
                    id = "trend_mismatch",
                    title = "Weight trend vs intake",
                    body = "Your trend weight moved ${"%.2f".format(delta)} kg while intake implies " +
                        "${"%.2f".format(caloricDriven)} kg. Water weight, sodium or under-logging are the usual causes — " +
                        "keep logging and the trend line will tell the truth.",
                    severity = InsightSeverity.NEUTRAL,
                )
            }
        }

        if (weekdayVsWeekendSplit && digest.windowDays >= 7 && digest.daysLogged >= 4) {
            out += Insight(
                id = "consistency_tip",
                title = "Consistency beats intensity",
                body = "Your best adherence comes from repeating familiar meals. " +
                    "The meal planner can lock in a seven-day pattern at your current targets.",
                severity = InsightSeverity.NEUTRAL,
            )
        }

        return out
    }

    /**
     * Compact JSON-safe summary string built for token budgeting before an AI
     * call. Plain text, no serialization dependency at this layer.
     */
    fun compactSummary(digest: WeeklyDigest, topFoods: List<String>, goal: String): String =
        buildString {
            append("{goal:").append(goal)
            append(",days_logged:").append(digest.daysLogged)
            append(",avg_kcal:").append(digest.averageCalories.roundToInt())
            append(",target_kcal:").append(digest.caloricTarget.roundToInt())
            append(",avg_protein_g:").append(digest.averageProtein.roundToInt())
            append(",avg_carbs_g:").append(digest.averageCarbs.roundToInt())
            append(",avg_fat_g:").append(digest.averageFat.roundToInt())
            append(",avg_fiber_g:").append(digest.averageFiber.roundToInt())
            append(",avg_sodium_mg:").append(digest.averageSodiumMg.roundToInt())
            digest.trendWeightChangeKg?.let { append(",trend_kg:").append("%.2f".format(it)) }
            if (topFoods.isNotEmpty()) {
                append(",top_foods:[").append(topFoods.take(8).joinToString(",")).append(']')
            }
            append('}')
        }
}
