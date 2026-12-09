package com.voidstack.fitness.database.mapper

import com.voidstack.fitness.database.entity.BodyMeasurementEntity
import com.voidstack.fitness.database.entity.ExerciseLogEntity
import com.voidstack.fitness.database.entity.ProgressPhotoEntity
import com.voidstack.fitness.database.entity.WaterLogEntity
import com.voidstack.fitness.database.entity.WeightLogEntity
import com.voidstack.fitness.domain.calc.ActivityIntensity
import com.voidstack.fitness.domain.calc.BurnResult
import com.voidstack.fitness.domain.calc.CardioSession
import com.voidstack.fitness.domain.calc.StrengthExercise
import com.voidstack.fitness.domain.calc.StrengthSession
import com.voidstack.fitness.domain.calc.StrengthSet
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.encodeToString

/** How a strength workout is serialized inside [ExerciseLogEntity.detailsJson]. */
@kotlinx.serialization.Serializable
data class StrengthDetails(
    val exercises: List<StrengthExerciseDto> = emptyList(),
    val restSecondsBetweenSets: Int = 90,
) {
    @kotlinx.serialization.Serializable
    data class StrengthExerciseDto(
        val name: String,
        val sets: List<StrengthSetDto> = emptyList(),
    )

    @kotlinx.serialization.Serializable
    data class StrengthSetDto(
        val reps: Int,
        val weightKg: Double,
        val isWarmup: Boolean = false,
    )

    fun toDomain(minutes: Double): StrengthSession = StrengthSession(
        exercises = exercises.map { ex ->
            StrengthExercise(
                name = ex.name,
                sets = ex.sets.map { StrengthSet(it.reps, it.weightKg, it.isWarmup) },
            )
        },
        minutes = minutes,
        restSecondsBetweenSets = restSecondsBetweenSets,
    )

    companion object {
        fun from(session: StrengthSession): StrengthDetails = StrengthDetails(
            exercises = session.exercises.map { ex ->
                StrengthExerciseDto(
                    name = ex.name,
                    sets = ex.sets.map { StrengthSetDto(it.reps, it.weightKg, it.isWarmup) },
                )
            },
            restSecondsBetweenSets = session.restSecondsBetweenSets,
        )
    }
}

/** One logged workout, decoded from its storage form. */
data class ExerciseLogModel(
    val id: String,
    val date: LocalDate,
    val timestamp: Long,
    /** "CARDIO", "STRENGTH" or "STEPS". */
    val type: String,
    val name: String,
    val minutes: Double,
    val intensity: ActivityIntensity?,
    val met: Double?,
    val caloriesKcal: Double,
    val calorieSource: String,
    val strengthDetails: StrengthDetails?,
    val totalVolumeKg: Double?,
    val notes: String?,
    val clientRecordId: String?,
    val createdAt: Long,
) {
    val isCardio: Boolean get() = type == TYPE_CARDIO
    val isStrength: Boolean get() = type == TYPE_STRENGTH
    val isSteps: Boolean get() = type == TYPE_STEPS

    /** Step count is stored in [minutes] by the steps entity convention. */
    val stepCount: Long? get() = if (isSteps) minutes.toLong() else null

    /** Reconstructs the domain cardio input, when applicable. */
    fun cardioSession(): CardioSession? = intensity?.let {
        CardioSession(
            intensity = it,
            minutes = minutes,
            caloriesOverrideKcal = caloriesKcal.takeIf { _ ->
                calorieSource == BurnResult.Source.MANUAL_OVERRIDE.name
            },
        )
    }

    /** Reconstructs the domain strength input, when applicable. */
    fun strengthSession(): StrengthSession? = strengthDetails?.toDomain(minutes)

    companion object {
        const val TYPE_CARDIO = "CARDIO"
        const val TYPE_STRENGTH = "STRENGTH"
        const val TYPE_STEPS = "STEPS"
    }
}

object ExerciseMapper {

    private val json = kotlinx.serialization.json.Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun cardioEntity(
        id: String,
        date: LocalDate,
        timestamp: Long,
        session: CardioSession,
        burn: BurnResult,
        notes: String? = null,
        now: Long = System.currentTimeMillis(),
    ): ExerciseLogEntity = ExerciseLogEntity(
        id = id,
        epochDay = date.toEpochDays().toLong(),
        timestamp = timestamp,
        type = ExerciseLogModel.TYPE_CARDIO,
        name = session.intensity.category,
        minutes = session.minutes,
        intensity = session.intensity.name,
        met = burn.met,
        caloriesKcal = burn.caloriesKcal,
        calorieSource = burn.source.name,
        detailsJson = null,
        totalVolumeKg = null,
        notes = notes,
        clientRecordId = "exercise_$id",
        createdAt = now,
    )

    fun strengthEntity(
        id: String,
        date: LocalDate,
        timestamp: Long,
        session: StrengthSession,
        burn: BurnResult,
        totalVolumeKg: Double,
        notes: String? = null,
        now: Long = System.currentTimeMillis(),
    ): ExerciseLogEntity = ExerciseLogEntity(
        id = id,
        epochDay = date.toEpochDays().toLong(),
        timestamp = timestamp,
        type = ExerciseLogModel.TYPE_STRENGTH,
        name = session.exercises.joinToString(" + ") { it.name }.ifBlank { "Strength workout" }
            .let { if (it.length > 120) it.take(117) + "..." else it },
        minutes = session.minutes,
        intensity = null,
        met = burn.met,
        caloriesKcal = burn.caloriesKcal,
        calorieSource = burn.source.name,
        detailsJson = json.encodeToString(StrengthDetails.from(session)),
        totalVolumeKg = totalVolumeKg,
        notes = notes,
        clientRecordId = "exercise_$id",
        createdAt = now,
    )

    /**
     * A synthetic daily step row.
     *
     * Steps have no natural home in the v1 schema and the schema must stay
     * frozen, so they reuse the exercise table with a dedicated type. The step
     * count rides in [ExerciseLogEntity.minutes] (a Double is exact for any
     * realistic daily step count) and its calorie estimate is stored alongside
     * but excluded from the exercise-credit query.
     */
    fun stepsEntity(
        id: String,
        date: LocalDate,
        timestamp: Long,
        steps: Long,
        caloriesKcal: Double,
        now: Long = System.currentTimeMillis(),
    ): ExerciseLogEntity = ExerciseLogEntity(
        id = id,
        epochDay = date.toEpochDays().toLong(),
        timestamp = timestamp,
        type = ExerciseLogModel.TYPE_STEPS,
        name = "Steps",
        minutes = steps.toDouble(),
        intensity = null,
        met = null,
        caloriesKcal = caloriesKcal,
        calorieSource = BurnResult.Source.HEALTH_CONNECT.name,
        detailsJson = null,
        totalVolumeKg = null,
        notes = null,
        clientRecordId = "steps_${date.toEpochDays()}",
        createdAt = now,
    )

    /**
     * A malformed `details_json` yields null rather than throwing: a single
     * corrupted row must not make the whole exercise history unreadable.
     */
    fun toModel(entity: ExerciseLogEntity): ExerciseLogModel = ExerciseLogModel(
        id = entity.id,
        date = LocalDate.fromEpochDays(entity.epochDay.toInt()),
        timestamp = entity.timestamp,
        type = entity.type,
        name = entity.name,
        minutes = entity.minutes,
        intensity = enumOrNull<ActivityIntensity>(entity.intensity),
        met = entity.met,
        caloriesKcal = entity.caloriesKcal,
        calorieSource = entity.calorieSource,
        strengthDetails = entity.detailsJson?.let { raw ->
            runCatching { json.decodeFromString<StrengthDetails>(raw) }.getOrNull()
        },
        totalVolumeKg = entity.totalVolumeKg,
        notes = entity.notes,
        clientRecordId = entity.clientRecordId,
        createdAt = entity.createdAt,
    )
}

data class WaterLogModel(
    val id: String,
    val date: LocalDate,
    val timestamp: Long,
    val amountMl: Int,
    val clientRecordId: String?,
)

object WaterLogMapper {

    fun toEntity(model: WaterLogModel): WaterLogEntity = WaterLogEntity(
        id = model.id,
        epochDay = model.date.toEpochDays().toLong(),
        timestamp = model.timestamp,
        amountMl = model.amountMl,
        clientRecordId = model.clientRecordId ?: "water_${model.id}",
    )

    fun toModel(entity: WaterLogEntity): WaterLogModel = WaterLogModel(
        id = entity.id,
        date = LocalDate.fromEpochDays(entity.epochDay.toInt()),
        timestamp = entity.timestamp,
        amountMl = entity.amountMl,
        clientRecordId = entity.clientRecordId,
    )
}

data class WeightLogModel(
    val id: String,
    val date: LocalDate,
    val timestamp: Long,
    val weightKg: Double,
    val bodyFatPercent: Double?,
    val note: String?,
    val clientRecordId: String?,
    val createdAt: Long,
)

object WeightLogMapper {

    fun toEntity(model: WeightLogModel): WeightLogEntity = WeightLogEntity(
        id = model.id,
        epochDay = model.date.toEpochDays().toLong(),
        timestamp = model.timestamp,
        weightKg = model.weightKg,
        bodyFatPercent = model.bodyFatPercent,
        note = model.note,
        clientRecordId = model.clientRecordId ?: "weight_${model.id}",
        createdAt = model.createdAt,
    )

    fun toModel(entity: WeightLogEntity): WeightLogModel = WeightLogModel(
        id = entity.id,
        date = LocalDate.fromEpochDays(entity.epochDay.toInt()),
        timestamp = entity.timestamp,
        weightKg = entity.weightKg,
        bodyFatPercent = entity.bodyFatPercent,
        note = entity.note,
        clientRecordId = entity.clientRecordId,
        createdAt = entity.createdAt,
    )
}

data class BodyMeasurementModel(
    val id: String,
    val date: LocalDate,
    val timestamp: Long,
    val neckCm: Double?,
    val chestCm: Double?,
    val waistCm: Double?,
    val hipsCm: Double?,
    val bicepsCm: Double?,
    val thighsCm: Double?,
    val calfCm: Double?,
    val bodyFatPercent: Double?,
    val note: String?,
    val createdAt: Long,
) {
    /** True when at least one measurable value was actually recorded. */
    val hasAnyMeasurement: Boolean
        get() = listOf(neckCm, chestCm, waistCm, hipsCm, bicepsCm, thighsCm, calfCm, bodyFatPercent)
            .any { it != null }
}

object BodyMeasurementMapper {

    fun toEntity(model: BodyMeasurementModel): BodyMeasurementEntity = BodyMeasurementEntity(
        id = model.id,
        epochDay = model.date.toEpochDays().toLong(),
        timestamp = model.timestamp,
        neckCm = model.neckCm,
        chestCm = model.chestCm,
        waistCm = model.waistCm,
        hipsCm = model.hipsCm,
        bicepsCm = model.bicepsCm,
        thighsCm = model.thighsCm,
        calfCm = model.calfCm,
        bodyFatPercent = model.bodyFatPercent,
        note = model.note,
        createdAt = model.createdAt,
    )

    fun toModel(entity: BodyMeasurementEntity): BodyMeasurementModel = BodyMeasurementModel(
        id = entity.id,
        date = LocalDate.fromEpochDays(entity.epochDay.toInt()),
        timestamp = entity.timestamp,
        neckCm = entity.neckCm,
        chestCm = entity.chestCm,
        waistCm = entity.waistCm,
        hipsCm = entity.hipsCm,
        bicepsCm = entity.bicepsCm,
        thighsCm = entity.thighsCm,
        calfCm = entity.calfCm,
        bodyFatPercent = entity.bodyFatPercent,
        note = entity.note,
        createdAt = entity.createdAt,
    )
}

data class ProgressPhotoModel(
    val id: String,
    val date: LocalDate,
    val takenAt: Long,
    val filePath: String,
    val pose: String,
    val weightKg: Double?,
    val note: String?,
    val createdAt: Long,
)

object ProgressPhotoMapper {

    fun toEntity(model: ProgressPhotoModel): ProgressPhotoEntity = ProgressPhotoEntity(
        id = model.id,
        epochDay = model.date.toEpochDays().toLong(),
        takenAt = model.takenAt,
        filePath = model.filePath,
        pose = model.pose,
        weightKg = model.weightKg,
        note = model.note,
        createdAt = model.createdAt,
    )

    fun toModel(entity: ProgressPhotoEntity): ProgressPhotoModel = ProgressPhotoModel(
        id = entity.id,
        date = LocalDate.fromEpochDays(entity.epochDay.toInt()),
        takenAt = entity.takenAt,
        filePath = entity.filePath,
        pose = entity.pose,
        weightKg = entity.weightKg,
        note = entity.note,
        createdAt = entity.createdAt,
    )
}

/** Shared epoch-millis helpers so every mapper agrees on date boundaries. */
object TimeSupport {

    fun epochDayOf(instantMillis: Long, zone: TimeZone = TimeZone.currentSystemDefault()): Long =
        kotlinx.datetime.Instant.fromEpochMilliseconds(instantMillis)
            .toLocalDateTime(zone).date.toEpochDays().toLong()

    fun startOfDayMillis(date: LocalDate, zone: TimeZone = TimeZone.currentSystemDefault()): Long =
        LocalDateTime(date.year, date.monthNumber, date.dayOfMonth, 0, 0, 0)
            .toInstant(zone).toEpochMilliseconds()
}
