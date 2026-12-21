package com.voidstack.fitness.healthconnect

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percentage
import com.voidstack.fitness.database.entity.DiaryEntryEntity
import com.voidstack.fitness.database.entity.NutrientColumns
import com.voidstack.fitness.database.entity.WaterLogEntity
import com.voidstack.fitness.database.entity.WeightLogEntity
import java.time.Instant
import java.time.ZoneOffset

/** Shared Health Connect record builders for the sync tests. */
object HealthConnectFixtures {

    const val SELF = "com.voidstack.fitness"
    const val WATCH = "com.example.watch"
    const val SCALE = "com.example.scale"

    val TEN_AM: Instant = Instant.parse("2024-06-01T10:00:00Z")
    val TEN_THIRTY: Instant = Instant.parse("2024-06-01T10:30:00Z")

    fun metadata(
        id: String,
        origin: String = WATCH,
        clientId: String? = null,
        version: Long = 1L,
    ): Metadata = Metadata(
        id = id,
        dataOrigin = DataOrigin(origin),
        clientRecordId = clientId,
        clientRecordVersion = version,
    )

    fun exercise(
        id: String,
        origin: String = WATCH,
        start: Instant = TEN_AM,
        end: Instant = TEN_THIRTY,
        title: String? = "Morning run",
    ): ExerciseSessionRecord = ExerciseSessionRecord(
        startTime = start,
        startZoneOffset = ZoneOffset.UTC,
        endTime = end,
        endZoneOffset = ZoneOffset.UTC,
        exerciseType = 0,
        title = title,
        notes = null,
        metadata = metadata(id, origin),
    )

    fun activeCalories(
        id: String,
        kcal: Double,
        origin: String = WATCH,
        start: Instant = TEN_AM,
        end: Instant = TEN_THIRTY,
    ): ActiveCaloriesBurnedRecord = ActiveCaloriesBurnedRecord(
        startTime = start,
        startZoneOffset = ZoneOffset.UTC,
        endTime = end,
        endZoneOffset = ZoneOffset.UTC,
        energy = Energy.kilocalories(kcal),
        metadata = metadata(id, origin),
    )

    fun totalCalories(
        id: String,
        kcal: Double,
        origin: String = WATCH,
        start: Instant = TEN_AM,
        end: Instant = TEN_THIRTY,
    ): TotalCaloriesBurnedRecord = TotalCaloriesBurnedRecord(
        startTime = start,
        startZoneOffset = ZoneOffset.UTC,
        endTime = end,
        endZoneOffset = ZoneOffset.UTC,
        energy = Energy.kilocalories(kcal),
        metadata = metadata(id, origin),
    )

    fun steps(
        id: String,
        count: Long,
        origin: String = WATCH,
        start: Instant = TEN_AM,
        end: Instant = TEN_THIRTY,
    ): StepsRecord = StepsRecord(
        startTime = start,
        startZoneOffset = ZoneOffset.UTC,
        endTime = end,
        endZoneOffset = ZoneOffset.UTC,
        count = count,
        metadata = metadata(id, origin),
    )

    fun weight(
        id: String,
        kg: Double,
        origin: String = SCALE,
        time: Instant = TEN_AM,
    ): WeightRecord = WeightRecord(
        time = time,
        zoneOffset = ZoneOffset.UTC,
        weight = Mass.kilograms(kg),
        metadata = metadata(id, origin),
    )

    fun bodyFat(
        id: String,
        percent: Double,
        origin: String = SCALE,
        time: Instant = TEN_AM,
    ): BodyFatRecord = BodyFatRecord(
        time = time,
        zoneOffset = ZoneOffset.UTC,
        percentage = Percentage(percent),
        metadata = metadata(id, origin),
    )

    fun height(
        id: String,
        cm: Double,
        origin: String = SCALE,
        time: Instant = TEN_AM,
    ): HeightRecord = HeightRecord(
        time = time,
        zoneOffset = ZoneOffset.UTC,
        height = Length.meters(cm / 100.0),
        metadata = metadata(id, origin),
    )

    fun diaryEntry(
        id: String = "entry-1",
        epochDay: Long = 19_875L, // 2024-06-01
        timestamp: Long = TEN_AM.toEpochMilli(),
        meal: String = "Breakfast",
        name: String = "Oatmeal with berries",
        nutrients: NutrientColumns = NutrientColumns(
            caloriesKcal = 420.0,
            proteinG = 18.0,
            carbsG = 55.0,
            fatG = 12.0,
            fiberG = 7.5,
            sugarG = 9.0,
            saturatedFatG = 2.0,
            cholesterolMg = 5.0,
            sodiumMg = 210.0,
            potassiumMg = 330.0,
            vitaminAMcg = 40.0,
            vitaminCMg = 12.0,
            vitaminDMcg = 1.5,
            vitaminB12Mcg = 0.8,
            calciumMg = 120.0,
            ironMg = 3.2,
            magnesiumMg = 45.0,
            zincMg = 1.6,
            caffeineMg = 80.0,
        ),
        createdAt: Long = 1_000L,
        updatedAt: Long = 2_000L,
    ): DiaryEntryEntity = DiaryEntryEntity(
        id = id,
        entryDate = epochDay,
        timestamp = timestamp,
        meal = meal,
        foodName = name,
        nutrients = nutrients,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    fun water(
        id: String = "water-1",
        epochDay: Long = 19_875L,
        timestamp: Long = TEN_AM.toEpochMilli(),
        amountMl: Int = 350,
    ): WaterLogEntity = WaterLogEntity(
        id = id,
        epochDay = epochDay,
        timestamp = timestamp,
        amountMl = amountMl,
    )

    fun weightLog(
        id: String = "weight-1",
        epochDay: Long = 19_875L,
        timestamp: Long = TEN_AM.toEpochMilli(),
        kg: Double = 82.4,
        bodyFatPercent: Double? = 21.5,
        createdAt: Long = 1_000L,
    ): WeightLogEntity = WeightLogEntity(
        id = id,
        epochDay = epochDay,
        timestamp = timestamp,
        weightKg = kg,
        bodyFatPercent = bodyFatPercent,
        createdAt = createdAt,
    )
}
