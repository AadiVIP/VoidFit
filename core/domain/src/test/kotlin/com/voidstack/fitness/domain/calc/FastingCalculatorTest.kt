package com.voidstack.fitness.domain.calc

import com.google.common.truth.Truth.assertThat
import kotlinx.datetime.Instant
import org.junit.Test
import kotlin.math.abs

class FastingCalculatorTest {

    private fun assertClose(a: Double, b: Double, t: Double = 0.01) =
        assertThat(abs(a - b)).isLessThan(t)

    private fun instant(hour: Int, minute: Int = 0): Instant =
        Instant.parse("2026-01-15T%02d:%02d:00Z".format(hour, minute))

    @Test
    fun `presets are defined`() {
        assertThat(FastingProtocol.PRESETS.map { it.id })
            .containsAtLeast("14:10", "16:8", "18:6", "20:4")
    }

    @Test
    fun `default protocol is 16 8`() {
        assertThat(FastingProtocol.DEFAULT.fastingHours).isWithin(0.01).of(16.0)
        assertThat(FastingProtocol.DEFAULT.eatingHours).isWithin(0.01).of(8.0)
    }

    @Test
    fun `custom protocol splits 24 hours`() {
        val p = FastingProtocol.custom(13.5)
        assertClose(p.fastingHours + p.eatingHours, 24.0)
    }

    @Test
    fun `fasting minutes correct`() {
        assertThat(FastingProtocol.DEFAULT.fastingMinutes).isEqualTo(16 * 60)
    }

    @Test
    fun `start sets planned end`() {
        val session = FastingCalculator.start(FastingProtocol.DEFAULT, instant(20), "id1")
        assertThat(session.plannedEnd).isNotNull()
        val diff = session.plannedEnd!!.epochSeconds - session.startTime.epochSeconds
        assertThat(diff).isEqualTo(16 * 3600L)
    }

    @Test
    fun `state at zero hours`() {
        val session = FastingCalculator.start(FastingProtocol.DEFAULT, instant(20), "id1")
        val state = FastingCalculator.currentState(session, instant(20))
        assertThat(state.elapsedMinutes).isEqualTo(0)
        assertThat(state.stage).isEqualTo(FastingStage.FED)
    }

    @Test
    fun `state tracks elapsed and remaining`() {
        val session = FastingCalculator.start(FastingProtocol.DEFAULT, instant(20), "id1")
        // 8 hours later, crossing midnight.
        val nextDay = Instant.parse("2026-01-16T04:00:00Z")
        val state = FastingCalculator.currentState(session, nextDay)
        assertThat(state.elapsedMinutes).isEqualTo(8 * 60L)
        assertThat(state.remainingMinutes).isEqualTo(8 * 60L)
    }

    @Test
    fun `stage progresses past twelve hours`() {
        val start = Instant.parse("2026-01-15T20:00:00Z")
        val session = FastingCalculator.start(FastingProtocol.DEFAULT, start, "id1")
        val state = FastingCalculator.currentState(
            session, Instant.parse("2026-01-16T09:00:00Z"), // 13h
        )
        assertThat(state.stage).isEqualTo(FastingStage.FAT_BURNING)
    }

    @Test
    fun `stage past sixteen hours is ketosis`() {
        val start = Instant.parse("2026-01-15T20:00:00Z")
        val session = FastingCalculator.start(FastingProtocol.DEFAULT, start, "id1")
        val state = FastingCalculator.currentState(session, Instant.parse("2026-01-16T12:00:00Z")) // 16h
        assertThat(state.stage).isEqualTo(FastingStage.KETOSIS)
    }

    @Test
    fun `goal reached after protocol hours`() {
        val start = Instant.parse("2026-01-15T20:00:00Z")
        val session = FastingCalculator.start(FastingProtocol.DEFAULT, start, "id1")
        val state = FastingCalculator.currentState(session, Instant.parse("2026-01-16T12:30:00Z"))
        assertThat(state.isGoalReached).isTrue()
        assertThat(state.remainingMinutes).isEqualTo(0)
    }

    @Test
    fun `progress clamps to one`() {
        val start = Instant.parse("2026-01-15T20:00:00Z")
        val session = FastingCalculator.start(FastingProtocol.DEFAULT, start, "id1")
        val state = FastingCalculator.currentState(session, Instant.parse("2026-01-16T20:00:00Z"))
        assertClose(state.progress, 1.0)
    }

    @Test
    fun `finish marks end time`() {
        val start = Instant.parse("2026-01-15T20:00:00Z")
        val session = FastingCalculator.start(FastingProtocol.DEFAULT, start, "id1")
        val finished = FastingCalculator.finish(session, Instant.parse("2026-01-16T12:00:00Z"))
        assertThat(finished.endTime).isNotNull()
        assertThat(finished.wasBrokenEarly).isFalse()
    }

    @Test
    fun `finish early flags broken`() {
        val start = Instant.parse("2026-01-15T20:00:00Z")
        val session = FastingCalculator.start(FastingProtocol.DEFAULT, start, "id1")
        val finished = FastingCalculator.finish(session, Instant.parse("2026-01-15T23:00:00Z"))
        assertThat(finished.wasBrokenEarly).isTrue()
    }

    @Test
    fun `food log during active fast warns`() {
        val start = Instant.parse("2026-01-15T20:00:00Z")
        val session = FastingCalculator.start(FastingProtocol.DEFAULT, start, "id1")
        assertThat(
            FastingCalculator.shouldWarnOnFoodLog(session, Instant.parse("2026-01-16T02:00:00Z")),
        ).isTrue()
    }

    @Test
    fun `food log before fast start does not warn`() {
        val start = Instant.parse("2026-01-15T20:00:00Z")
        val session = FastingCalculator.start(FastingProtocol.DEFAULT, start, "id1")
        assertThat(
            FastingCalculator.shouldWarnOnFoodLog(session, Instant.parse("2026-01-15T12:00:00Z")),
        ).isFalse()
    }

    @Test
    fun `finished fast does not warn`() {
        val start = Instant.parse("2026-01-15T20:00:00Z")
        val session = FastingCalculator.start(FastingProtocol.DEFAULT, start, "id1")
        val finished = FastingCalculator.finish(session, Instant.parse("2026-01-16T12:00:00Z"))
        assertThat(
            FastingCalculator.shouldWarnOnFoodLog(finished, Instant.parse("2026-01-16T13:00:00Z")),
        ).isFalse()
    }

    @Test
    fun `null session never warns`() {
        assertThat(FastingCalculator.shouldWarnOnFoodLog(null, Instant.parse("2026-01-16T02:00:00Z")))
            .isFalse()
    }

    @Test
    fun `longest fast minutes computed`() {
        val s1 = FastingSession(
            "a", FastingProtocol.DEFAULT,
            Instant.parse("2026-01-10T20:00:00Z"), Instant.parse("2026-01-11T12:00:00Z"),
        )
        val s2 = FastingSession(
            "b", FastingProtocol.DEFAULT,
            Instant.parse("2026-01-12T20:00:00Z"), Instant.parse("2026-01-13T14:00:00Z"),
        )
        assertThat(FastingCalculator.longestFastMinutes(listOf(s1, s2))).isEqualTo(18 * 60L)
    }

    @Test
    fun `average fast minutes computed`() {
        val s1 = FastingSession(
            "a", FastingProtocol.DEFAULT,
            Instant.parse("2026-01-10T20:00:00Z"), Instant.parse("2026-01-11T12:00:00Z"),
        )
        val s2 = FastingSession(
            "b", FastingProtocol.DEFAULT,
            Instant.parse("2026-01-12T20:00:00Z"), Instant.parse("2026-01-13T14:00:00Z"),
        )
        assertThat(FastingCalculator.averageFastMinutes(listOf(s1, s2))).isWithin(0.01).of(1020.0)
    }

    @Test
    fun `streak counts consecutive days`() {
        assertThat(FastingCalculator.streakDays(listOf(100L, 99L, 98L, 96L))).isEqualTo(3)
    }

    @Test
    fun `streak zero for empty`() {
        assertThat(FastingCalculator.streakDays(emptyList())).isEqualTo(0)
    }

    @Test
    fun `suggested start wraps past midnight`() {
        val start = FastingCalculator.suggestedStartForEatingWindow(12.0, FastingProtocol.DEFAULT)
        // 12 - 16 = -4 -> 20
        assertClose(start, 20.0)
    }

    @Test
    fun `compliance rate counts completed reaching target`() {
        val onTarget = FastingSession(
            "a", FastingProtocol.DEFAULT,
            Instant.parse("2026-01-10T20:00:00Z"), Instant.parse("2026-01-11T12:00:00Z"),
        )
        val short = FastingSession(
            "b", FastingProtocol.DEFAULT,
            Instant.parse("2026-01-12T20:00:00Z"), Instant.parse("2026-01-12T22:00:00Z"),
        )
        assertClose(FastingCalculator.complianceRate(listOf(onTarget, short)), 0.5)
    }

    @Test
    fun `compliance rate zero with no completed`() {
        assertClose(FastingCalculator.complianceRate(emptyList()), 0.0)
    }

    @Test
    fun `within eating window true`() {
        val start = Instant.parse("2026-01-15T12:00:00Z")
        assertThat(
            FastingCalculator.isWithinEatingWindow(
                Instant.parse("2026-01-15T15:00:00Z"), start, 8.0,
            ),
        ).isTrue()
    }

    @Test
    fun `outside eating window false`() {
        val start = Instant.parse("2026-01-15T12:00:00Z")
        assertThat(
            FastingCalculator.isWithinEatingWindow(
                Instant.parse("2026-01-15T23:00:00Z"), start, 8.0,
            ),
        ).isFalse()
    }

    @Test
    fun `format duration reads naturally`() {
        assertThat(FastingCalculator.formatDuration(972)).isEqualTo("16h 12m")
        assertThat(FastingCalculator.formatDuration(45)).isEqualTo("45m")
        assertThat(FastingCalculator.formatDuration(0)).isEqualTo("0m")
    }

    @Test
    fun `hours until computes absolute difference`() {
        assertClose(
            FastingCalculator.hoursUntil(
                Instant.parse("2026-01-15T12:00:00Z"),
                Instant.parse("2026-01-15T08:00:00Z"),
            ),
            4.0,
        )
    }

    @Test
    fun `state labels format elapsed`() {
        val start = Instant.parse("2026-01-15T20:00:00Z")
        val session = FastingCalculator.start(FastingProtocol.DEFAULT, start, "id1")
        val state = FastingCalculator.currentState(session, Instant.parse("2026-01-16T02:30:00Z"))
        assertThat(state.elapsedLabel).isEqualTo("6:30")
    }
}
