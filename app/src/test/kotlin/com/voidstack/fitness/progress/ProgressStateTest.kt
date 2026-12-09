package com.voidstack.fitness.progress

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.mapper.WeightLogModel
import kotlinx.datetime.LocalDate
import org.junit.Test

/** Derived numbers the Progress tab renders. */
class ProgressStateTest {

    private fun day(
        offset: Int,
        consumed: Double,
        target: Double = 2000.0,
    ): CalorieDay = CalorieDay(
        date = LocalDate.fromEpochDays(LocalDate(2024, 12, 1).toEpochDays() + offset),
        consumedKcal = consumed,
        targetKcal = target,
    )

    private fun weight(offset: Int, kg: Double): WeightLogModel = WeightLogModel(
        id = "w$offset",
        date = LocalDate.fromEpochDays(LocalDate(2024, 12, 1).toEpochDays() + offset),
        timestamp = 0,
        weightKg = kg,
        bodyFatPercent = null,
        note = null,
        clientRecordId = null,
        createdAt = 0,
    )

    @Test
    fun `adherence counts logged days that landed within ten percent`() {
        val state = ProgressState(
            loaded = true,
            today = LocalDate(2024, 12, 3),
            days = listOf(
                day(0, 2000.0), // on target
                day(1, 1850.0), // 7.5% under, on target
                day(2, 1200.0), // under budget
                day(3, 0.0), // not logged
                day(4, 2600.0), // 30% over
            ),
        )

        assertThat(state.loggedDays).isEqualTo(4)
        assertThat(state.onTargetDays).isEqualTo(2)
        assertThat(state.adherencePct).isWithin(0.001).of(50.0)
    }

    @Test
    fun `averages ignore unlogged days`() {
        val state = ProgressState(
            loaded = true,
            today = LocalDate(2024, 12, 3),
            days = listOf(
                day(0, 1000.0),
                day(1, 0.0),
                day(2, 3000.0),
            ),
        )

        assertThat(state.averageKcal).isWithin(0.001).of(2000.0)
        assertThat(state.weeklyAverageKcal).isWithin(0.001).of(2000.0)
    }

    @Test
    fun `weekly average only reads the last seven entries`() {
        val days = (0 until 10).map { day(it, if (it < 3) 1000.0 else 2000.0) }
        val state = ProgressState(loaded = true, today = LocalDate(2024, 12, 10), days = days)

        assertThat(state.weeklyAverageKcal).isWithin(0.001).of(2000.0)
    }

    @Test
    fun `empty state degrades to zero rather than dividing by zero`() {
        val state = ProgressState(loaded = false, today = LocalDate(2024, 12, 1))

        assertThat(state.adherencePct).isEqualTo(0.0)
        assertThat(state.averageKcal).isEqualTo(0.0)
        assertThat(state.weightChangeKg).isNull()
    }

    @Test
    fun `weight change runs from first to latest weigh-in`() {
        val state = ProgressState(
            loaded = true,
            today = LocalDate(2024, 12, 3),
            weights = listOf(weight(0, 80.0), weight(1, 79.4), weight(2, 78.8)),
        )

        assertThat(state.firstWeightKg).isEqualTo(80.0)
        assertThat(state.latestWeightKg).isEqualTo(78.8)
        assertThat(state.weightChangeKg).isWithin(0.001).of(-1.2)
    }

    @Test
    fun `calorie fraction clamps overshoot for the bar`() {
        val over = day(0, 3800.0, target = 2000.0)
        val noTarget = day(1, 500.0, target = 0.0)

        assertThat(over.fraction).isEqualTo(1.5)
        assertThat(noTarget.fraction).isEqualTo(0.0)
        assertThat(noTarget.onTarget).isFalse()
    }
}
