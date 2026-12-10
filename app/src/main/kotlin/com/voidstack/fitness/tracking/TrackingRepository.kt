package com.voidstack.fitness.tracking

import com.voidstack.fitness.data.Ids
import com.voidstack.fitness.database.dao.DiaryDao
import com.voidstack.fitness.database.dao.TrackingDao
import com.voidstack.fitness.database.mapper.BodyMeasurementMapper
import com.voidstack.fitness.database.mapper.BodyMeasurementModel
import com.voidstack.fitness.database.mapper.ProgressPhotoMapper
import com.voidstack.fitness.database.mapper.ProgressPhotoModel
import com.voidstack.fitness.database.mapper.TimeSupport
import com.voidstack.fitness.database.mapper.WaterLogMapper
import com.voidstack.fitness.database.mapper.WaterLogModel
import com.voidstack.fitness.database.mapper.WeightLogMapper
import com.voidstack.fitness.database.mapper.WeightLogModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate

/**
 * Water, weigh-ins and the logging streak.
 *
 * These three live together because they are the dashboard's "body" widgets: all
 * of them are cheap counters against a per-day key, and all of them feed the
 * streak/adherence numbers shown next to the calorie ring.
 */
class TrackingRepository(
    private val trackingDao: TrackingDao,
    private val diaryDao: DiaryDao,
    private val writeHook: com.voidstack.fitness.healthconnect.HealthConnectWriteHook? = null,
) {

    // --------------------------------------------------------------- water

    fun observeWater(date: LocalDate): Flow<Int> =
        trackingDao.observeWaterTotalFor(date.toEpochDays().toLong())

    fun observeExercise(date: LocalDate): Flow<Double> =
        trackingDao.observeExerciseCaloriesFor(date.toEpochDays().toLong())

    suspend fun waterTotal(date: LocalDate): Int =
        trackingDao.waterTotalFor(date.toEpochDays().toLong())

    /** Adds water, ignoring non-positive amounts (a stray tap must not log). */
    suspend fun addWater(
        date: LocalDate,
        amountMl: Int,
        now: Long = System.currentTimeMillis(),
    ): Boolean {
        if (amountMl <= 0) return false
        val id = Ids.newId()
        trackingDao.upsertWater(
            WaterLogMapper.toEntity(
                WaterLogModel(
                    id = id,
                    date = date,
                    timestamp = now,
                    amountMl = amountMl,
                    clientRecordId = null,
                ),
            ),
        )
        writeHook?.waterChanged(listOf(id))
        return true
    }

    /** Undo the most recent water addition on a day. */
    suspend fun undoLastWater(date: LocalDate): Boolean {
        val logs = trackingDao.waterLogsFor(date.toEpochDays().toLong())
        val last = logs.maxByOrNull { it.timestamp } ?: return false
        trackingDao.deleteWater(last.id)
        writeHook?.waterDeleted(listOf(last.id))
        return true
    }

    // -------------------------------------------------------------- weight

    fun observeLatestWeight(): Flow<WeightLogModel?> =
        trackingDao.observeLatestWeight().map { it?.let(WeightLogMapper::toModel) }

    fun observeAllWeights(): Flow<List<WeightLogModel>> =
        trackingDao.observeAllWeights().map { rows -> rows.map(WeightLogMapper::toModel) }

    suspend fun weights(): List<WeightLogModel> =
        trackingDao.allWeights().map(WeightLogMapper::toModel)

    suspend fun latestWeight(): WeightLogModel? =
        trackingDao.latestWeight()?.let(WeightLogMapper::toModel)

    /**
     * Records a weigh-in for the given date.
     *
     * Only the weight (and optional body fat) is stored here. The profile's
     * [com.voidstack.fitness.database.mapper.UserSettings.profile] weight is a
     * separate concern updated by onboarding/Settings, so logging a weigh-in
     * never surprises the calorie engine mid-day.
     */
    suspend fun logWeight(
        date: LocalDate,
        weightKg: Double,
        bodyFatPercent: Double? = null,
        note: String? = null,
        now: Long = System.currentTimeMillis(),
    ): Boolean {
        if (weightKg <= 0.0 || weightKg > 700.0) return false
        trackingDao.upsertWeight(
            WeightLogMapper.toEntity(
                WeightLogModel(
                    id = existingWeightId(date) ?: Ids.newId(),
                    date = date,
                    timestamp = now,
                    weightKg = weightKg,
                    bodyFatPercent = bodyFatPercent,
                    note = note,
                    clientRecordId = null,
                    createdAt = now,
                ),
            ),
        )
        writeHook?.weightChanged(date.toEpochDays().toLong())
        return true
    }

    /** Reuses the day's existing id so the weigh-in replaces rather than duplicates. */
    private suspend fun existingWeightId(date: LocalDate): String? =
        trackingDao.weightFor(date.toEpochDays().toLong())?.id

    suspend fun deleteWeight(date: LocalDate) {
        val day = date.toEpochDays().toLong()
        val existing = trackingDao.weightFor(day)
        trackingDao.deleteWeightForDay(day)
        writeHook?.weightDeleted(listOfNotNull(existing?.id))
    }

    // -------------------------------------------------------- measurements

    fun observeMeasurements(): Flow<List<BodyMeasurementModel>> =
        trackingDao.observeAllMeasurements().map { rows -> rows.map(BodyMeasurementMapper::toModel) }

    suspend fun measurements(): List<BodyMeasurementModel> =
        trackingDao.allMeasurements().map(BodyMeasurementMapper::toModel)

    /**
     * Records a tape-measurement snapshot.
     *
     * Every field is optional because people measure different things on
     * different days. A snapshot with nothing filled in is rejected rather than
     * written as an empty row that pollutes the history.
     */
    suspend fun logMeasurement(
        date: LocalDate,
        neckCm: Double? = null,
        chestCm: Double? = null,
        waistCm: Double? = null,
        hipsCm: Double? = null,
        bicepsCm: Double? = null,
        thighsCm: Double? = null,
        calfCm: Double? = null,
        bodyFatPercent: Double? = null,
        note: String? = null,
        now: Long = System.currentTimeMillis(),
    ): Boolean {
        val model = BodyMeasurementModel(
            id = Ids.newId(),
            date = date,
            timestamp = now,
            neckCm = neckCm,
            chestCm = chestCm,
            waistCm = waistCm,
            hipsCm = hipsCm,
            bicepsCm = bicepsCm,
            thighsCm = thighsCm,
            calfCm = calfCm,
            bodyFatPercent = bodyFatPercent,
            note = note,
            createdAt = now,
        )
        if (!model.hasAnyMeasurement) return false
        trackingDao.upsertMeasurement(BodyMeasurementMapper.toEntity(model))
        return true
    }

    suspend fun deleteMeasurement(id: String) = trackingDao.deleteMeasurement(id)

    // -------------------------------------------------------------- photos

    fun observePhotos(): Flow<List<ProgressPhotoModel>> =
        trackingDao.observeAllPhotos().map { rows -> rows.map(ProgressPhotoMapper::toModel) }

    suspend fun photos(): List<ProgressPhotoModel> =
        trackingDao.allPhotos().map(ProgressPhotoMapper::toModel)

    suspend fun logPhoto(
        date: LocalDate,
        takenAt: Long,
        filePath: String,
        pose: String = "FRONT",
        weightKg: Double? = null,
        note: String? = null,
        now: Long = System.currentTimeMillis(),
    ): ProgressPhotoModel {
        val model = ProgressPhotoModel(
            id = Ids.newId(),
            date = date,
            takenAt = takenAt,
            filePath = filePath,
            pose = pose,
            weightKg = weightKg,
            note = note,
            createdAt = now,
        )
        trackingDao.upsertPhoto(ProgressPhotoMapper.toEntity(model))
        return model
    }

    suspend fun deletePhoto(id: String) = trackingDao.deletePhoto(id)

    /** Every referenced photo file, used to find orphans on a cleanup pass. */
    suspend fun photoPaths(): List<String> = trackingDao.allPhotoPaths()

    // -------------------------------------------------------------- streak

    /**
     * Consecutive days with at least one logged entry, ending today or yesterday.
     *
     * Ending on yesterday is deliberate: a streak should not look broken at 9 a.m.
     * just because the user has not logged breakfast yet.
     */
    suspend fun currentStreak(today: LocalDate): Int {
        val days = diaryDao.daysWithEntries()
        if (days.isEmpty()) return 0
        val todayDay = today.toEpochDays().toLong()
        val set = days.toHashSet()
        // Anchor on today if logged, otherwise yesterday.
        val anchor = when {
            todayDay in set -> todayDay
            (todayDay - 1) in set -> todayDay - 1
            else -> return 0
        }
        var streak = 0
        var cursor = anchor
        while (cursor in set) {
            streak++
            cursor--
        }
        return streak
    }

    /** True when the day has any diary entry. */
    suspend fun hasLogged(date: LocalDate): Boolean =
        diaryDao.countFor(date.toEpochDays().toLong()) > 0

    /**
     * Live streak, recomputed whenever the set of logged days changes.
     *
     * Watching the day list rather than recomputing per diary edit is what makes
     * the badge correct the moment a user deletes their only entry for a day.
     */
    fun currentStreakFlow(today: LocalDate): Flow<Int> =
        diaryDao.observeDaysWithEntries().map { days ->
            val set = days.toHashSet()
            val todayDay = today.toEpochDays().toLong()
            val anchor = when {
                todayDay in set -> todayDay
                (todayDay - 1) in set -> todayDay - 1
                else -> return@map 0
            }
            var streak = 0
            var cursor = anchor
            while (cursor in set) {
                streak++
                cursor--
            }
            streak
        }

    /** Epoch millis for the start of a date, used when stamping logs. */
    fun startOfDay(date: LocalDate): Long = TimeSupport.startOfDayMillis(date)
}
