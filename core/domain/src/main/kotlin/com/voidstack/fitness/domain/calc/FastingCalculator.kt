package com.voidstack.fitness.domain.calc

import kotlinx.datetime.Instant
import kotlin.math.abs

/** A fasting protocol. Hours are doubles so 16:8 and 13.5:10.5 both work. */
data class FastingProtocol(
    val id: String,
    val name: String,
    val fastingHours: Double,
    val eatingHours: Double,
) {
    val fastingMinutes: Int get() = (fastingHours * 60).toInt()

    companion object {
        val PRESETS = listOf(
            FastingProtocol("14:10", "14:10", 14.0, 10.0),
            FastingProtocol("16:8", "16:8", 16.0, 8.0),
            FastingProtocol("18:6", "18:6", 18.0, 6.0),
            FastingProtocol("20:4", "20:4", 20.0, 4.0),
            FastingProtocol("5:2", "5:2 (weekly)", 24.0, 0.0),
        )
        val DEFAULT = PRESETS[1]

        fun custom(fastingHours: Double): FastingProtocol =
            FastingProtocol("custom", "Custom", fastingHours, 24.0 - fastingHours)
    }
}

/** A fasting session as persisted. */
data class FastingSession(
    val id: String,
    val protocol: FastingProtocol,
    val startTime: Instant,
    val endTime: Instant? = null,
    val plannedEnd: Instant? = null,
    val wasBrokenEarly: Boolean = false,
) {
    val isActive: Boolean get() = endTime == null
}

/** Live state of an in-progress fast. */
data class FastingState(
    val session: FastingSession?,
    val elapsedMinutes: Long,
    val remainingMinutes: Long,
    val progress: Double,
    val stage: FastingStage,
    val isGoalReached: Boolean,
) {
    val elapsedLabel: String
        get() = "%d:%02d".format(elapsedMinutes / 60, elapsedMinutes % 60)

    val remainingLabel: String
        get() = "%d:%02d".format(remainingMinutes / 60, remainingMinutes % 60)
}

/** Metabolic phase of a fast, based on widely cited transition timings. */
enum class FastingStage(val fromHours: Double, val label: String, val description: String) {
    FED(0.0, "Fed", "Digesting. Insulin elevated, glycogen stores full."),
    POST_ABSORPTIVE(4.0, "Post-absorptive", "Blood glucose stabilising, glycogen still primary fuel."),
    FAT_BURNING(12.0, "Fat burning", "Lipolysis rising, glycogen depleting."),
    KETOSIS(16.0, "Ketosis", "Ketone production rising, fat oxidation dominant."),
    DEEP_KETOSIS(20.0, "Deep ketosis", "Elevated ketones, reduced hunger, autophagy up."),
    AUTOPHAGY(24.0, "Autophagy", "Cellular recycling peaks. Listen to your body."),
}

object FastingCalculator {

    fun currentState(
        session: FastingSession,
        now: Instant,
    ): FastingState {
        val end = session.endTime ?: now
        val elapsedMin = ((end.epochSeconds - session.startTime.epochSeconds) / 60).coerceAtLeast(0)
        val targetMin = session.protocol.fastingMinutes.toLong()
        val remaining = (targetMin - elapsedMin).coerceAtLeast(0)
        val progress = if (targetMin <= 0) 0.0 else (elapsedMin.toDouble() / targetMin).coerceIn(0.0, 1.0)
        val hours = elapsedMin / 60.0
        val stage = FastingStage.entries.lastOrNull { hours >= it.fromHours } ?: FastingStage.FED
        return FastingState(
            session = session,
            elapsedMinutes = elapsedMin,
            remainingMinutes = remaining,
            progress = progress,
            stage = stage,
            isGoalReached = elapsedMin >= targetMin,
        )
    }

    fun start(protocol: FastingProtocol, now: Instant, id: String): FastingSession =
        FastingSession(
            id = id,
            protocol = protocol,
            startTime = now,
            plannedEnd = Instant.fromEpochSeconds(now.epochSeconds + protocol.fastingMinutes * 60L),
        )

    fun finish(session: FastingSession, now: Instant): FastingSession {
        val elapsed = (now.epochSeconds - session.startTime.epochSeconds) / 60.0
        return session.copy(
            endTime = now,
            wasBrokenEarly = elapsed < session.protocol.fastingMinutes * 0.9,
        )
    }

    /**
     * Should logging food at [at] end the active fast? Only if the fast is the
     * active one and the food time falls inside the fasting window.
     */
    fun shouldWarnOnFoodLog(session: FastingSession?, foodTime: Instant): Boolean {
        if (session == null || !session.isActive) return false
        return foodTime.epochSeconds >= session.startTime.epochSeconds
    }

    /** Longest completed fast, in minutes. */
    fun longestFastMinutes(sessions: List<FastingSession>): Long = sessions
        .filter { it.endTime != null }
        .maxOfOrNull {
            (it.endTime!!.epochSeconds - it.startTime.epochSeconds) / 60
        } ?: 0L

    fun averageFastMinutes(sessions: List<FastingSession>): Double {
        val completed = sessions.filter { it.endTime != null }
        if (completed.isEmpty()) return 0.0
        return completed.sumOf {
            ((it.endTime!!.epochSeconds - it.startTime.epochSeconds) / 60).toDouble()
        } / completed.size
    }

    /**
     * Consecutive days with at least one completed fast that reached >= 90% of
     * its target. Dates are ISO epoch-day values supplied by the caller.
     */
    fun streakDays(sessionEpochDays: List<Long>): Int {
        if (sessionEpochDays.isEmpty()) return 0
        val unique = sessionEpochDays.distinct().sortedDescending()
        var streak = 0
        var expected = unique.first()
        for (d in unique) {
            if (d != expected) break
            streak++
            expected -= 1
        }
        return streak
    }

    /** Suggested next start time so the fast lands in a chosen eating window. */
    fun suggestedStartForEatingWindow(
        eatStartHour: Double,
        protocol: FastingProtocol,
    ): Double {
        val raw = eatStartHour - protocol.fastingHours
        return if (raw < 0) raw + 24.0 else raw
    }

    /** Compliance: share of sessions that reached at least 90% of target. */
    fun complianceRate(sessions: List<FastingSession>): Double {
        val completed = sessions.filter { it.endTime != null }
        if (completed.isEmpty()) return 0.0
        val hits = completed.count {
            val elapsed = (it.endTime!!.epochSeconds - it.startTime.epochSeconds) / 60.0
            elapsed >= it.protocol.fastingMinutes * 0.9
        }
        return hits.toDouble() / completed.size
    }

    /**
     * Eating-window overlap check used to warn when a logged meal lands during
     * the fasting window for the next upcoming fast.
     */
    fun isWithinEatingWindow(
        now: Instant,
        eatingStart: Instant,
        eatingHours: Double,
    ): Boolean {
        val elapsedHours = (now.epochSeconds - eatingStart.epochSeconds) / 3600.0
        return elapsedHours >= 0 && elapsedHours <= eatingHours && eatingHours > 0
    }

    /** Formats a duration in minutes for the UI: "16h 12m". */
    fun formatDuration(minutes: Long): String = when {
        minutes <= 0 -> "0m"
        minutes < 60 -> "${minutes}m"
        else -> "${minutes / 60}h ${"%02d".format(minutes % 60)}m"
    }

    fun hoursUntil(instant: Instant, now: Instant): Double =
        abs((instant.epochSeconds - now.epochSeconds) / 3600.0)
}
