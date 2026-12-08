package com.voidstack.fitness.domain.calc

import com.google.common.truth.Truth.assertThat
import kotlinx.datetime.LocalDate
import org.junit.Test
import kotlin.math.abs

class AdaptiveTdeeTest {

    private fun assertClose(a: Double, b: Double, t: Double = 0.01) =
        assertThat(abs(a - b)).isLessThan(t)

    private fun dates(count: Int, start: LocalDate = LocalDate(2026, 11, 1)): List<LocalDate> =
        (0 until count).map { LocalDate.fromEpochDays(start.toEpochDays() + it) }

    @Test
    fun `ewma of constant weights is that weight`() {
        val series = AdaptiveTdee.ewmaWeights(List(10) { 80.0 })
        series.forEach { assertClose(it, 80.0) }
    }

    @Test
    fun `ewma smooths a single spike`() {
        val weights = mutableListOf<Double>().apply {
            repeat(10) { add(80.0) }
            add(84.0)
        }
        val series = AdaptiveTdee.ewmaWeights(weights, alpha = 0.1)
        // Last value should move up by alpha*(84-80) = 0.4
        assertClose(series.last(), 80.4)
    }

    @Test
    fun `ewma is monotonic when weights rise steadily`() {
        val weights = (0 until 20).map { 80.0 + it * 0.1 }
        val series = AdaptiveTdee.ewmaWeights(weights)
        for (i in 1 until series.size) {
            assertThat(series[i]).isAtLeast(series[i - 1])
        }
    }

    @Test
    fun `build ewma carries trend through missing weigh ins`() {
        val d = dates(5)
        val obs = listOf(
            DailyObservation(d[0], 80.0, 2000.0, true),
            DailyObservation(d[1], null, 2000.0, true),
            DailyObservation(d[2], null, 2000.0, true),
            DailyObservation(d[3], 80.0, 2000.0, true),
        )
        val series = AdaptiveTdee.buildEwma(obs)
        assertThat(series.points.size).isEqualTo(4)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `ewma rejects alpha out of range`() {
        AdaptiveTdee.buildEwma(emptyList(), alpha = 0.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `ewma rejects alpha above one`() {
        AdaptiveTdee.buildEwma(emptyList(), alpha = 1.5)
    }

    @Test
    fun `trend delta measures change over window`() {
        val d = dates(20)
        val obs = d.mapIndexed { i, date ->
            DailyObservation(date, 80.0 - i * 0.05, 2000.0, true)
        }
        val series = AdaptiveTdee.buildEwma(obs)
        val delta = series.trendDeltaKg(14)
        assertThat(delta).isNotNull()
        assertThat(delta!!).isLessThan(0.0)
    }

    @Test
    fun `check in requires enough logging`() {
        val d = dates(14)
        val obs = d.map { DailyObservation(it, 80.0, 2000.0, true) }.take(2)
        val result = AdaptiveTdee.checkIn(obs, minLoggedDays = 5)
        assertThat(result.isActionable).isFalse()
        assertThat(result.confidence).isEqualTo(AdaptiveTdeeResult.Confidence.NONE)
    }

    @Test
    fun `check in requires two weigh ins`() {
        val d = dates(14)
        val obs = d.mapIndexed { i, date ->
            DailyObservation(date, if (i == 0) 80.0 else null, 2000.0, true)
        }
        val result = AdaptiveTdee.checkIn(obs)
        assertThat(result.isActionable).isFalse()
    }

    @Test
    fun `stable weight at known intake implies tdee equals intake`() {
        val d = dates(14)
        val obs = d.map { DailyObservation(it, 80.0, 2500.0, true) }
        val result = AdaptiveTdee.checkIn(obs)
        assertThat(result.isActionable).isTrue()
        assertClose(result.observedTdeeKcal!!, 2500.0, 5.0)
    }

    @Test
    fun `losing weight at known intake implies higher tdee`() {
        val d = dates(14)
        // Losing 0.5 kg/week at 2000 kcal => TDEE = 2000 + 550 = 2550
        val obs = d.mapIndexed { i, date ->
            DailyObservation(date, 80.0 - (0.5 / 7.0) * i, 2000.0, true)
        }
        val result = AdaptiveTdee.checkIn(obs)
        assertThat(result.isActionable).isTrue()
        assertClose(result.observedTdeeKcal!!, 2550.0, 60.0)
    }

    @Test
    fun `gaining weight at known intake implies lower tdee`() {
        val d = dates(14)
        val obs = d.mapIndexed { i, date ->
            DailyObservation(date, 80.0 + (0.5 / 7.0) * i, 2500.0, true)
        }
        val result = AdaptiveTdee.checkIn(obs)
        assertThat(result.isActionable).isTrue()
        assertClose(result.observedTdeeKcal!!, 1950.0, 60.0)
    }

    @Test
    fun `confidence high with full logging`() {
        val d = dates(14)
        val obs = d.map { DailyObservation(it, 80.0, 2000.0, true) }
        val result = AdaptiveTdee.checkIn(obs)
        assertThat(result.confidence).isEqualTo(AdaptiveTdeeResult.Confidence.HIGH)
    }

    @Test
    fun `confidence low with minimal logging`() {
        val d = dates(14)
        val obs = d.mapIndexed { i, date ->
            DailyObservation(date, 80.0, if (i < 5) 2000.0 else null, true)
        }
        val result = AdaptiveTdee.checkIn(obs)
        assertThat(result.confidence).isEqualTo(AdaptiveTdeeResult.Confidence.LOW)
    }

    @Test
    fun `empty observations produce no-data message`() {
        val result = AdaptiveTdee.checkIn(emptyList())
        assertThat(result.isActionable).isFalse()
        assertThat(result.message).contains("No data")
    }

    @Test
    fun `derive target preserves deficit magnitude`() {
        // User targeted 2000 with TDEE 2500 (500 deficit). Observed TDEE 2700.
        val target = AdaptiveTdee.deriveTarget(2000.0, 2700.0, 2500.0)
        assertClose(target, 2200.0)
    }

    @Test
    fun `derive target never goes below 1200`() {
        val target = AdaptiveTdee.deriveTarget(1300.0, 1000.0, 1500.0)
        assertThat(target).isAtLeast(1200.0)
    }

    @Test
    fun `noise estimate reflects scatter`() {
        val d = dates(10)
        val obs = d.mapIndexed { i, date ->
            DailyObservation(date, 80.0 + if (i % 2 == 0) 0.5 else -0.5, 2000.0, true)
        }
        val series = AdaptiveTdee.buildEwma(obs)
        val noise = AdaptiveTdee.noiseEstimateKg(series)
        assertThat(noise).isGreaterThan(0.1)
    }

    @Test
    fun `noise estimate zero for flat data`() {
        val d = dates(10)
        val obs = d.map { DailyObservation(it, 80.0, 2000.0, true) }
        assertThat(AdaptiveTdee.noiseEstimateKg(AdaptiveTdee.buildEwma(obs))).isWithin(0.001).of(0.0)
    }

    @Test
    fun `trend rate converts delta to per week`() {
        val d = dates(20)
        val obs = d.mapIndexed { i, date ->
            DailyObservation(date, 80.0 - (0.5 / 7.0) * i, 2000.0, true)
        }
        val series = AdaptiveTdee.buildEwma(obs)
        val rate = AdaptiveTdee.trendRateKgPerWeek(series, 14)
        assertThat(rate).isNotNull()
        assertThat(rate!!).isLessThan(0.0)
    }

    @Test
    fun `alpha for half life is plausible`() {
        val alpha = AdaptiveTdee.alphaForHalfLife(14.0)
        assertThat(alpha).isGreaterThan(0.0)
        assertThat(alpha).isLessThan(1.0)
    }

    @Test
    fun `project weight extrapolates`() {
        assertThat(AdaptiveTdee.projectWeight(80.0, -0.5, 4)).isWithin(0.01).of(78.0)
    }

    @Test
    fun `days to target computed`() {
        assertThat(AdaptiveTdee.daysToTarget(80.0, 78.0, -0.5)).isEqualTo(28)
    }

    @Test
    fun `days to target null for flat trend`() {
        assertThat(AdaptiveTdee.daysToTarget(80.0, 78.0, 0.0)).isNull()
    }

    @Test
    fun `days to target null when target is behind`() {
        assertThat(AdaptiveTdee.daysToTarget(80.0, 82.0, -0.5)).isNull()
    }

    @Test
    fun `suggested target present when current target supplied`() {
        val d = dates(14)
        val obs = d.map { DailyObservation(it, 80.0, 2000.0, true) }
        val result = AdaptiveTdee.checkIn(obs, currentTargetKcal = 2000.0)
        assertThat(result.suggestedTargetKcal).isNotNull()
    }
}
