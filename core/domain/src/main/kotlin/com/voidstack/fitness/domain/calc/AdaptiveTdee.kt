package com.voidstack.fitness.domain.calc

import kotlinx.datetime.LocalDate
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/** One day of weight and intake, the raw input to adaptive TDEE. */
data class DailyObservation(
    val date: LocalDate,
    val weightKg: Double?,
    val caloriesKcal: Double?,
    val hadCompleteLogging: Boolean,
)

/** Exponentially weighted moving average series, aligned to the input dates. */
data class EwmaSeries(
    val points: List<EwmaPoint>,
    val alpha: Double,
) {
    val latest: EwmaPoint? get() = points.lastOrNull()

    /** Change in trend weight over the last [days] calendar days. */
    fun trendDeltaKg(days: Int): Double? {
        if (points.size < 2) return null
        val latestPoint = points.last()
        val cutoff = LocalDate.fromEpochDays(latestPoint.date.toEpochDays() - days)
        val earlier = points.lastOrNull { it.date <= cutoff } ?: points.first()
        return latestPoint.trendWeightKg - earlier.trendWeightKg
    }

    /**
     * Least-squares slope of trend weight in kg per day.
     *
     * Endpoint differences on an EWMA series are biased by the smoothing lag: the
     * first point is seeded at the first raw weight, so the series is still
     * catching up at the start of the window. Fitting a line over the whole trend
     * series removes that transient and is far more stable against day-to-day
     * water-weight noise, which is exactly what adaptive TDEE needs.
     */
    fun slopeKgPerDay(): Double? {
        if (points.size < 2) return null
        return leastSquaresSlope(
            points.map { it.date.toEpochDays().toDouble() },
            points.map { it.trendWeightKg },
        )
    }
}

data class EwmaPoint(
    val date: LocalDate,
    val rawWeightKg: Double,
    val trendWeightKg: Double,
)

/**
 * Ordinary least squares slope of y against x.
 * Returns null when the x values carry no variance.
 */
internal fun leastSquaresSlope(xs: List<Double>, ys: List<Double>): Double? {
    if (xs.size < 2 || xs.size != ys.size) return null
    val n = xs.size.toDouble()
    val meanX = xs.sum() / n
    val meanY = ys.sum() / n
    var num = 0.0
    var den = 0.0
    for (i in xs.indices) {
        val dx = xs[i] - meanX
        num += dx * (ys[i] - meanY)
        den += dx * dx
    }
    return if (den <= 0.0) null else num / den
}

/** Result of a weekly adaptive TDEE check-in. */
data class AdaptiveTdeeResult(
    val observedTdeeKcal: Double?,
    val trendWeightChangeKg: Double,
    val averageIntakeKcal: Double,
    val daysAnalyzed: Int,
    val loggedDays: Int,
    val confidence: Confidence,
    val message: String,
    val suggestedTargetKcal: Double? = null,
) {
    enum class Confidence { NONE, LOW, MEDIUM, HIGH }

    val isActionable: Boolean get() = observedTdeeKcal != null
}

/**
 * Adaptive TDEE engine.
 *
 * Trend weight is a 14-day EWMA (alpha configurable, default 0.12) which strips
 * water-weight noise. Observed TDEE is then derived from energy balance:
 *
 *   TrueTDEE = AvgIntake - (DeltaTrendKg * 7700 / Days)
 *
 * A positive trend delta (gaining) means intake exceeded expenditure, so TDEE is
 * below intake — hence the subtraction. The result is only surfaced when logging
 * compliance is high enough to trust it.
 */
object AdaptiveTdee {

    const val DEFAULT_ALPHA = 0.12
    const val DEFAULT_TREND_WINDOW_DAYS = 14

    /** Build the EWMA trend series. Days without a weigh-in carry the prior trend forward. */
    fun buildEwma(
        observations: List<DailyObservation>,
        alpha: Double = DEFAULT_ALPHA,
    ): EwmaSeries {
        require(alpha > 0.0 && alpha <= 1.0) { "alpha must be in (0, 1]" }
        val sorted = observations.sortedBy { it.date }
        val points = mutableListOf<EwmaPoint>()
        var trend: Double? = null
        var lastWeight: Double? = null

        for (obs in sorted) {
            val w = obs.weightKg
            if (w != null && w > 0) {
                trend = when (val t = trend) {
                    null -> w
                    else -> alpha * w + (1.0 - alpha) * t
                }
                lastWeight = w
            }
            val currentTrend = trend ?: continue
            points += EwmaPoint(
                date = obs.date,
                rawWeightKg = lastWeight ?: currentTrend,
                trendWeightKg = currentTrend,
            )
        }
        return EwmaSeries(points, alpha)
    }

    /** Convenience: EWMA of a bare weight list, oldest first. */
    fun ewmaWeights(weights: List<Double>, alpha: Double = DEFAULT_ALPHA): List<Double> {
        if (weights.isEmpty()) return emptyList()
        val out = ArrayList<Double>(weights.size)
        var trend = weights.first()
        for (w in weights) {
            trend = alpha * w + (1.0 - alpha) * trend
            out += trend
        }
        return out
    }

    /**
     * Weekly check-in. Requires at least [minLoggedDays] of calorie data and at
     * least two weigh-ins spanning the window.
     */
    fun checkIn(
        observations: List<DailyObservation>,
        windowDays: Int = DEFAULT_TREND_WINDOW_DAYS,
        minLoggedDays: Int = 5,
        currentTargetKcal: Double? = null,
        alpha: Double = DEFAULT_ALPHA,
    ): AdaptiveTdeeResult {
        val sorted = observations.sortedBy { it.date }
        if (sorted.isEmpty()) {
            return AdaptiveTdeeResult(
                observedTdeeKcal = null,
                trendWeightChangeKg = 0.0,
                averageIntakeKcal = 0.0,
                daysAnalyzed = 0,
                loggedDays = 0,
                confidence = AdaptiveTdeeResult.Confidence.NONE,
                message = "No data yet. Log your weight and meals for at least a week.",
            )
        }

        val end = sorted.last().date
        val start = LocalDate.fromEpochDays(end.toEpochDays() - (windowDays - 1))
        val window = sorted.filter { it.date >= start && it.date <= end }

        val intakeDays = window.mapNotNull { it.caloriesKcal?.takeIf { c -> c > 0.0 } }
        val weighIns = window.filter { (it.weightKg ?: 0.0) > 0.0 }

        if (intakeDays.size < minLoggedDays || weighIns.size < 2) {
            return AdaptiveTdeeResult(
                observedTdeeKcal = null,
                trendWeightChangeKg = 0.0,
                averageIntakeKcal = intakeDays.average().takeIf { !it.isNaN() } ?: 0.0,
                daysAnalyzed = windowDays,
                loggedDays = intakeDays.size,
                confidence = AdaptiveTdeeResult.Confidence.NONE,
                message = "Need ${minLoggedDays}+ logged days and 2+ weigh-ins in the last " +
                    "$windowDays days. You have ${intakeDays.size} and ${weighIns.size}.",
            )
        }

        val avgIntake = intakeDays.average()
        val series = buildEwma(window, alpha)

        // Fit the slope on RAW weigh-ins. Regressing the EWMA trend would be
        // biased: the series is seeded at the first raw weight, so early points
        // still lag and the fitted line comes out steeper than the true trend.
        // Ordinary least squares on raw weigh-ins is the unbiased estimator here,
        // and averaging across the window is exactly what removes water noise.
        val slopeKgPerDay = leastSquaresSlope(
            weighIns.map { it.date.toEpochDays().toDouble() },
            weighIns.map { it.weightKg!! },
        )
        val spanDays = (weighIns.last().date.toEpochDays() - weighIns.first().date.toEpochDays())
            .coerceAtLeast(1).toInt()
        val deltaTrend = slopeKgPerDay?.times(spanDays)
            ?: (weighIns.last().weightKg!! - weighIns.first().weightKg!!)

        val observed = avgIntake - (deltaTrend * KCAL_PER_KG_FAT / spanDays)



        val confidence = when {
            intakeDays.size >= 12 && weighIns.size >= 10 -> AdaptiveTdeeResult.Confidence.HIGH
            intakeDays.size >= 8 && weighIns.size >= 5 -> AdaptiveTdeeResult.Confidence.MEDIUM
            else -> AdaptiveTdeeResult.Confidence.LOW
        }

        val rounded = observed.roundToInt().toDouble()
        val message = buildString {
            append("Observed TDEE ≈ ${rounded.roundToInt()} kcal over $spanDays days")
            append(" (avg intake ${avgIntake.roundToInt()} kcal, trend ")
            append(if (deltaTrend >= 0) "+" else "")
            append("%.2f".format(deltaTrend))
            append(" kg).")
        }

        return AdaptiveTdeeResult(
            observedTdeeKcal = rounded,
            trendWeightChangeKg = deltaTrend,
            averageIntakeKcal = avgIntake,
            daysAnalyzed = spanDays,
            loggedDays = intakeDays.size,
            confidence = confidence,
            message = message,
            suggestedTargetKcal = currentTargetKcal?.let { deriveTarget(it, observed) },
        )
    }

    /**
     * Re-derives the calorie target so the user keeps their original deficit or
     * surplus magnitude against the observed TDEE.
     */
    fun deriveTarget(previousTargetKcal: Double, observedTdeeKcal: Double, previousTdee: Double? = null): Double {
        val baseTdee = previousTdee ?: previousTargetKcal
        val delta = previousTargetKcal - baseTdee
        return (observedTdeeKcal + delta).coerceAtLeast(1200.0)
    }

    /** Water-weight noise estimate from the raw vs trend residual. */
    fun noiseEstimateKg(series: EwmaSeries): Double {
        if (series.points.isEmpty()) return 0.0
        val residuals = series.points.map { it.rawWeightKg - it.trendWeightKg }
        val mean = residuals.average()
        val variance = residuals.sumOf { (it - mean) * (it - mean) } / residuals.size
        return kotlin.math.sqrt(variance)
    }

    /** Rate of change in kg/week implied by the trend over [windowDays]. */
    fun trendRateKgPerWeek(series: EwmaSeries, windowDays: Int = 14): Double? {
        series.slopeKgPerDay()?.let { return it * 7.0 }
        val delta = series.trendDeltaKg(windowDays) ?: return null
        return delta / windowDays * 7.0
    }

    /** Smoothing factor that yields roughly a 14-day half-life. */
    fun alphaForHalfLife(days: Double): Double =
        if (days <= 0) 1.0 else 1.0 - exp(kotlin.math.ln(0.5) / days)

    /** Projected weight after [weeks] at the current trend rate. */
    fun projectWeight(currentKg: Double, rateKgPerWeek: Double, weeks: Int): Double =
        currentKg + rateKgPerWeek * weeks

    /** Days until [targetKg] is reached at the current trend rate, if possible. */
    fun daysToTarget(currentKg: Double, targetKg: Double, rateKgPerWeek: Double): Int? {
        if (abs(rateKgPerWeek) < 1e-6) return null
        val delta = targetKg - currentKg
        val days = delta / rateKgPerWeek * 7.0
        return if (days < 0) null else days.roundToInt()
    }
}
