package com.voidstack.fitness.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.voidstack.fitness.database.entity.BodyMeasurementEntity
import com.voidstack.fitness.database.entity.ExerciseLogEntity
import com.voidstack.fitness.database.entity.ProgressPhotoEntity
import com.voidstack.fitness.database.entity.WaterLogEntity
import com.voidstack.fitness.database.entity.WeightLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackingDao {

    // ---------------------------------------------------------------- water

    @Upsert
    suspend fun upsertWater(log: WaterLogEntity)

    @Query("SELECT COALESCE(SUM(amount_ml), 0) FROM water_logs WHERE epoch_day = :epochDay")
    suspend fun waterTotalFor(epochDay: Long): Int

    @Query("SELECT COALESCE(SUM(amount_ml), 0) FROM water_logs WHERE epoch_day = :epochDay")
    fun observeWaterTotalFor(epochDay: Long): Flow<Int>

    @Query("SELECT * FROM water_logs WHERE epoch_day = :epochDay ORDER BY timestamp ASC")
    suspend fun waterLogsFor(epochDay: Long): List<WaterLogEntity>

    @Query("SELECT * FROM water_logs ORDER BY epoch_day ASC, timestamp ASC")
    suspend fun allWaterLogs(): List<WaterLogEntity>

    @Query(
        """
        SELECT * FROM water_logs
        WHERE epoch_day BETWEEN :fromDay AND :toDay
        ORDER BY epoch_day ASC, timestamp ASC
        """,
    )
    suspend fun waterLogsBetween(fromDay: Long, toDay: Long): List<WaterLogEntity>

    @Query("SELECT * FROM water_logs WHERE id = :id LIMIT 1")
    suspend fun waterById(id: String): WaterLogEntity?

    @Query("DELETE FROM water_logs WHERE id = :id")
    suspend fun deleteWater(id: String)

    // ------------------------------------------------------------- exercise

    @Upsert
    suspend fun upsertExercise(log: ExerciseLogEntity)

    @Query(
        """
        SELECT * FROM exercise_logs
        WHERE epoch_day = :epochDay
        ORDER BY timestamp ASC, created_at ASC
        """,
    )
    suspend fun exerciseFor(epochDay: Long): List<ExerciseLogEntity>

    @Query(
        """
        SELECT * FROM exercise_logs
        WHERE epoch_day = :epochDay
        ORDER BY timestamp ASC, created_at ASC
        """,
    )
    fun observeExerciseFor(epochDay: Long): Flow<List<ExerciseLogEntity>>

    /**
     * Burned calories exclude the synthetic STEPS row.
     *
     * Steps are stored in the same table so Phase 6 Health Connect reads have a
     * single exercise history, but their estimated kcal must not be credited a
     * second time on top of a logged walk or run.
     */
    @Query(
        """
        SELECT COALESCE(SUM(calories_kcal), 0.0) FROM exercise_logs
        WHERE epoch_day = :epochDay AND type != 'STEPS'
        """,
    )
    suspend fun exerciseCaloriesFor(epochDay: Long): Double

    @Query(
        """
        SELECT COALESCE(SUM(calories_kcal), 0.0) FROM exercise_logs
        WHERE epoch_day = :epochDay AND type != 'STEPS'
        """,
    )
    fun observeExerciseCaloriesFor(epochDay: Long): Flow<Double>

    @Query(
        """
        SELECT * FROM exercise_logs
        WHERE epoch_day BETWEEN :fromDay AND :toDay
        ORDER BY epoch_day ASC, timestamp ASC
        """,
    )
    suspend fun exerciseBetween(fromDay: Long, toDay: Long): List<ExerciseLogEntity>

    @Query("SELECT * FROM exercise_logs ORDER BY epoch_day ASC, timestamp ASC")
    suspend fun allExerciseLogs(): List<ExerciseLogEntity>

    /** Health Connect deduplication: one imported row per external record id. */
    @Query("SELECT * FROM exercise_logs WHERE client_record_id = :clientRecordId LIMIT 1")
    suspend fun exerciseByClientRecordId(clientRecordId: String): ExerciseLogEntity?

    @Query("DELETE FROM exercise_logs WHERE id = :id")
    suspend fun deleteExercise(id: String)

    // ---------------------------------------------------------------- steps

    /** The day's single synthetic step row, if the user (or Health Connect) wrote one. */
    @Query("SELECT * FROM exercise_logs WHERE epoch_day = :epochDay AND type = 'STEPS' LIMIT 1")
    suspend fun stepsFor(epochDay: Long): ExerciseLogEntity?

    @Query("SELECT * FROM exercise_logs WHERE epoch_day = :epochDay AND type = 'STEPS' LIMIT 1")
    fun observeStepsFor(epochDay: Long): Flow<ExerciseLogEntity?>

    @Query("DELETE FROM exercise_logs WHERE epoch_day = :epochDay AND type = 'STEPS'")
    suspend fun deleteStepsFor(epochDay: Long)

    // --------------------------------------------------------------- weight

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWeight(log: WeightLogEntity)

    /**
     * Records a weigh-in, replacing an earlier one on the same day.
     *
     * `@Upsert` only resolves primary-key conflicts, but the domain rule is one
     * weigh-in per day (a unique index on `epoch_day`). Re-weighing must replace
     * the day's value rather than silently failing to insert.
     */
    @Transaction
    suspend fun upsertWeight(log: WeightLogEntity) {
        deleteWeightForDay(log.epochDay)
        insertWeight(log)
    }

    @Query("DELETE FROM weight_logs WHERE epoch_day = :epochDay")
    suspend fun deleteWeightForDay(epochDay: Long)

    @Query("SELECT * FROM weight_logs WHERE epoch_day = :epochDay")
    suspend fun weightFor(epochDay: Long): WeightLogEntity?

    @Query("SELECT * FROM weight_logs WHERE client_record_id = :clientRecordId LIMIT 1")
    suspend fun weightByClientRecordId(clientRecordId: String): WeightLogEntity?

    @Query("SELECT * FROM weight_logs ORDER BY epoch_day ASC")
    suspend fun allWeights(): List<WeightLogEntity>

    @Query("SELECT * FROM weight_logs ORDER BY epoch_day ASC")
    fun observeAllWeights(): Flow<List<WeightLogEntity>>

    /** Weigh-ins in a closed epoch-day range, oldest first. */
    @Query(
        """
        SELECT * FROM weight_logs
        WHERE epoch_day BETWEEN :fromDay AND :toDay
        ORDER BY epoch_day ASC
        """,
    )
    suspend fun weightsBetween(fromDay: Long, toDay: Long): List<WeightLogEntity>

    @Query("SELECT * FROM weight_logs ORDER BY epoch_day DESC LIMIT 1")
    suspend fun latestWeight(): WeightLogEntity?

    @Query("SELECT * FROM weight_logs ORDER BY epoch_day DESC LIMIT 1")
    fun observeLatestWeight(): Flow<WeightLogEntity?>

    @Query("DELETE FROM weight_logs WHERE id = :id")
    suspend fun deleteWeight(id: String)

    // --------------------------------------------------------- measurements

    @Upsert
    suspend fun upsertMeasurement(measurement: BodyMeasurementEntity)

    @Query(
        """
        SELECT * FROM body_measurements
        WHERE epoch_day = :epochDay
        ORDER BY created_at DESC
        """,
    )
    suspend fun measurementsFor(epochDay: Long): List<BodyMeasurementEntity>

    @Query("SELECT * FROM body_measurements ORDER BY epoch_day ASC, created_at ASC")
    fun observeAllMeasurements(): Flow<List<BodyMeasurementEntity>>

    @Query("SELECT * FROM body_measurements ORDER BY epoch_day ASC, created_at ASC")
    suspend fun allMeasurements(): List<BodyMeasurementEntity>

    @Query("SELECT * FROM body_measurements ORDER BY epoch_day DESC, created_at DESC LIMIT 1")
    suspend fun latestMeasurement(): BodyMeasurementEntity?

    @Query("DELETE FROM body_measurements WHERE id = :id")
    suspend fun deleteMeasurement(id: String)

    // --------------------------------------------------------------- photos

    @Upsert
    suspend fun upsertPhoto(photo: ProgressPhotoEntity)

    @Query("SELECT * FROM progress_photos ORDER BY taken_at DESC, created_at DESC")
    fun observeAllPhotos(): Flow<List<ProgressPhotoEntity>>

    @Query("SELECT * FROM progress_photos ORDER BY taken_at DESC, created_at DESC")
    suspend fun allPhotos(): List<ProgressPhotoEntity>

    @Query("SELECT * FROM progress_photos WHERE id = :id")
    suspend fun photo(id: String): ProgressPhotoEntity?

    @Query("DELETE FROM progress_photos WHERE id = :id")
    suspend fun deletePhoto(id: String)

    @Query("SELECT file_path FROM progress_photos")
    suspend fun allPhotoPaths(): List<String>
}
