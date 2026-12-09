package com.voidstack.fitness.exercise

import com.voidstack.fitness.data.Ids
import com.voidstack.fitness.database.dao.TrackingDao
import com.voidstack.fitness.database.mapper.ExerciseLogModel
import com.voidstack.fitness.database.mapper.ExerciseMapper
import com.voidstack.fitness.database.mapper.TimeSupport
import com.voidstack.fitness.domain.calc.ActivityIntensity
import com.voidstack.fitness.domain.calc.CardioSession
import com.voidstack.fitness.domain.calc.ExerciseCalculator
import com.voidstack.fitness.domain.calc.StrengthSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime

/**
 * Workouts and daily steps.
 *
 * Calories are always derived from the domain calculator using the user's
 * current weight, never trusted from user input except when they explicitly
 * override. Strength sessions store their set breakdown as JSON so the history
 * can be reopened and edited without a second table.
 */
class ExerciseRepository(
    private val trackingDao: TrackingDao,
) {

    fun observeDay(date: LocalDate): Flow<List<ExerciseLogModel>> =
        trackingDao.observeExerciseFor(date.toEpochDays().toLong()).map { rows ->
            rows.map(ExerciseMapper::toModel).filterNot { it.isSteps }
        }

    fun observeSteps(date: LocalDate): Flow<ExerciseLogModel?> =
        trackingDao.observeStepsFor(date.toEpochDays().toLong())
            .map { it?.let(ExerciseMapper::toModel) }

    suspend fun steps(date: LocalDate): ExerciseLogModel? =
        trackingDao.stepsFor(date.toEpochDays().toLong())?.let(ExerciseMapper::toModel)

    suspend fun logs(date: LocalDate): List<ExerciseLogModel> =
        trackingDao.exerciseFor(date.toEpochDays().toLong())
            .map(ExerciseMapper::toModel)
            .filterNot { it.isSteps }

    suspend fun allLogs(): List<ExerciseLogModel> =
        trackingDao.allExerciseLogs().map(ExerciseMapper::toModel)

    /**
     * Logs a cardio session.
     *
     * [manualCalories] wins over the MET estimate when it is a plausible
     * positive number; anything else falls back to the deterministic formula so
     * a fat-fingered "99999" cannot silently blow up the day's budget.
     */
    suspend fun logCardio(
        date: LocalDate,
        intensity: ActivityIntensity,
        minutes: Double,
        weightKg: Double,
        manualCalories: Double? = null,
        notes: String? = null,
        now: Long = System.currentTimeMillis(),
    ): ExerciseLogModel? {
        if (minutes <= 0.0 || minutes > 1_440.0 || weightKg <= 0.0) return null
        val override = manualCalories?.takeIf { it in 1.0..5_000.0 }
        val session = CardioSession(
            intensity = intensity,
            minutes = minutes,
            caloriesOverrideKcal = override,
        )
        val burn = ExerciseCalculator.cardioBurn(session, weightKg)
        val id = Ids.newId()
        val entity = ExerciseMapper.cardioEntity(
            id = id,
            date = date,
            timestamp = now,
            session = session,
            burn = burn,
            notes = notes?.trim()?.takeIf { it.isNotEmpty() },
            now = now,
        )
        trackingDao.upsertExercise(entity)
        return ExerciseMapper.toModel(entity)
    }

    /**
     * Logs a strength workout.
     *
     * An empty session is rejected: a "workout" with no sets is not history, it
     * is an accidental tap. Warm-up sets are stored but excluded from volume
     * and burn by the calculator.
     */
    suspend fun logStrength(
        date: LocalDate,
        session: StrengthSession,
        weightKg: Double,
        notes: String? = null,
        now: Long = System.currentTimeMillis(),
    ): ExerciseLogModel? {
        if (weightKg <= 0.0 || session.minutes <= 0.0 || session.minutes > 600.0) return null
        val hasWorkingSet = session.exercises.any { ex ->
            ex.name.isNotBlank() && ex.sets.any { it.reps > 0 && it.weightKg >= 0.0 && !it.isWarmup }
        }
        if (!hasWorkingSet) return null
        val burn = ExerciseCalculator.strengthBurn(session, weightKg)
        val volume = ExerciseCalculator.totalVolumeKg(session)
        val id = Ids.newId()
        val entity = ExerciseMapper.strengthEntity(
            id = id,
            date = date,
            timestamp = now,
            session = session,
            burn = burn,
            totalVolumeKg = volume,
            notes = notes?.trim()?.takeIf { it.isNotEmpty() },
            now = now,
        )
        trackingDao.upsertExercise(entity)
        return ExerciseMapper.toModel(entity)
    }

    /**
     * Replaces the day's step count.
     *
     * Zero or a negative value clears the row: there is no meaningful "I walked
     * minus 400 steps", and an explicit clear is better than a zero row that
     * every reader has to special-case.
     */
    suspend fun setSteps(
        date: LocalDate,
        steps: Long,
        weightKg: Double,
        now: Long = System.currentTimeMillis(),
    ): Boolean {
        if (steps < 0 || steps > 200_000 || weightKg <= 0.0) return false
        val epochDay = date.toEpochDays().toLong()
        val existing = trackingDao.stepsFor(epochDay)
        if (steps == 0L) {
            trackingDao.deleteStepsFor(epochDay)
            return true
        }
        val entity = ExerciseMapper.stepsEntity(
            id = existing?.id ?: Ids.newId(),
            date = date,
            timestamp = now,
            steps = steps,
            caloriesKcal = ExerciseCalculator.stepsToKcal(steps, weightKg),
            now = now,
        )
        trackingDao.upsertExercise(entity)
        return true
    }

    suspend fun delete(id: String) = trackingDao.deleteExercise(id)

    /** Epoch millis for a workout timestamp on [date] at the current local time. */
    fun timestampFor(date: LocalDate, now: Long): Long {
        val time = kotlinx.datetime.Instant.fromEpochMilliseconds(now)
            .toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault())
        return TimeSupport.startOfDayMillis(date) +
            ((time.hour * 60L + time.minute) * 60_000L)
    }
}
