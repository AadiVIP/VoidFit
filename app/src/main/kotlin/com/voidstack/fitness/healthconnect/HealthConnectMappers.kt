package com.voidstack.fitness.healthconnect

import androidx.health.connect.client.records.BasalMetabolicRateRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percentage
import androidx.health.connect.client.units.Power
import androidx.health.connect.client.units.Volume
import com.voidstack.fitness.database.entity.DiaryEntryEntity
import com.voidstack.fitness.database.entity.WaterLogEntity
import com.voidstack.fitness.database.entity.WeightLogEntity
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Local rows to Health Connect records.
 *
 * Two rules are enforced here rather than left to callers:
 *  - every interval record ends at least a minute after it starts, because
 *    Health Connect rejects `endTime <= startTime`;
 *  - every record carries a deterministic `clientRecordId` and a monotonic
 *    `clientRecordVersion`, so an edited row overwrites its previous Health
 *    Connect record instead of creating a duplicate.
 */
object HealthConnectMappers {

    /** Interval records need a strictly positive duration. */
    private const val MIN_INTERVAL_MILLIS = 60_000L

    fun nutritionRecord(
        entry: DiaryEntryEntity,
        zone: ZoneId = ZoneId.systemDefault(),
    ): NutritionRecord {
        val startMillis = startMillis(entry.timestamp, entry.entryDate)
        val (start, offset) = instant(startMillis, zone)
        val end = Instant.ofEpochMilli(startMillis + MIN_INTERVAL_MILLIS)
        val micros = entry.nutrients
        val version = version(entry.updatedAt, entry.createdAt, entry.timestamp)

        return NutritionRecord(
            startTime = start,
            startZoneOffset = offset,
            endTime = end,
            endZoneOffset = offset,
            energy = Energy.kilocalories(micros.caloriesKcal),
            protein = Mass.grams(micros.proteinG),
            totalCarbohydrate = Mass.grams(micros.carbsG),
            totalFat = Mass.grams(micros.fatG),
            dietaryFiber = micros.fiberG.takeIf { it > 0 }?.let { Mass.grams(it) },
            sugar = micros.sugarG.takeIf { it > 0 }?.let { Mass.grams(it) },
            saturatedFat = micros.saturatedFatG.takeIf { it > 0 }?.let { Mass.grams(it) },
            transFat = micros.transFatG.takeIf { it > 0 }?.let { Mass.grams(it) },
            polyunsaturatedFat = micros.polyunsaturatedFatG.takeIf { it > 0 }
                ?.let { Mass.grams(it) },
            monounsaturatedFat = micros.monounsaturatedFatG.takeIf { it > 0 }
                ?.let { Mass.grams(it) },
            cholesterol = micros.cholesterolMg.takeIf { it > 0 }
                ?.let { Mass.milligrams(it) },
            sodium = micros.sodiumMg.takeIf { it > 0 }?.let { Mass.milligrams(it) },
            potassium = micros.potassiumMg.takeIf { it > 0 }?.let { Mass.milligrams(it) },
            calcium = micros.calciumMg.takeIf { it > 0 }?.let { Mass.milligrams(it) },
            iron = micros.ironMg.takeIf { it > 0 }?.let { Mass.milligrams(it) },
            magnesium = micros.magnesiumMg.takeIf { it > 0 }?.let { Mass.milligrams(it) },
            zinc = micros.zincMg.takeIf { it > 0 }?.let { Mass.milligrams(it) },
            vitaminA = micros.vitaminAMcg.takeIf { it > 0 }?.let { Mass.micrograms(it) },
            vitaminC = micros.vitaminCMg.takeIf { it > 0 }?.let { Mass.milligrams(it) },
            vitaminD = micros.vitaminDMcg.takeIf { it > 0 }?.let { Mass.micrograms(it) },
            vitaminB12 = micros.vitaminB12Mcg.takeIf { it > 0 }?.let { Mass.micrograms(it) },
            caffeine = micros.caffeineMg.takeIf { it > 0 }?.let { Mass.milligrams(it) },
            name = entry.foodName,
            mealType = mealType(entry.meal),
            metadata = metadata("diary_${entry.id}", version),
        )
    }

    fun hydrationRecord(
        log: WaterLogEntity,
        zone: ZoneId = ZoneId.systemDefault(),
    ): HydrationRecord {
        val startMillis = startMillis(log.timestamp, log.epochDay)
        val (start, offset) = instant(startMillis, zone)
        val end = Instant.ofEpochMilli(startMillis + MIN_INTERVAL_MILLIS)
        return HydrationRecord(
            startTime = start,
            startZoneOffset = offset,
            endTime = end,
            endZoneOffset = offset,
            volume = Volume.liters(log.amountMl / 1000.0),
            metadata = metadata("water_${log.id}", version(0L, 0L, log.timestamp)),
        )
    }

    fun weightRecord(
        log: WeightLogEntity,
        zone: ZoneId = ZoneId.systemDefault(),
    ): WeightRecord {
        val (time, offset) = instant(startMillis(log.timestamp, log.epochDay), zone)
        return WeightRecord(
            time = time,
            zoneOffset = offset,
            weight = Mass.kilograms(log.weightKg),
            metadata = metadata("weight_${log.id}", version(0L, log.createdAt, log.timestamp)),
        )
    }

    fun bodyFatRecord(
        log: WeightLogEntity,
        zone: ZoneId = ZoneId.systemDefault(),
    ): BodyFatRecord? {
        val percent = log.bodyFatPercent ?: return null
        val (time, offset) = instant(startMillis(log.timestamp, log.epochDay), zone)
        return BodyFatRecord(
            time = time,
            zoneOffset = offset,
            percentage = Percentage(percent),
            metadata = metadata("bodyfat_${log.id}", version(0L, log.createdAt, log.timestamp)),
        )
    }

    fun heightRecord(
        heightCm: Double,
        updatedAtMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): HeightRecord {
        val (time, offset) = instant(maxOf(updatedAtMillis, 1L), zone)
        return HeightRecord(
            time = time,
            zoneOffset = offset,
            height = Length.meters(heightCm / 100.0),
            metadata = metadata("height_profile", maxOf(updatedAtMillis, 1L)),
        )
    }

    fun bmrRecord(
        kcalPerDay: Double,
        updatedAtMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): BasalMetabolicRateRecord {
        val (time, offset) = instant(maxOf(updatedAtMillis, 1L), zone)
        return BasalMetabolicRateRecord(
            time = time,
            zoneOffset = offset,
            basalMetabolicRate = Power.kilocaloriesPerDay(kcalPerDay),
            metadata = metadata("bmr_profile", maxOf(updatedAtMillis, 1L)),
        )
    }

    fun mealType(meal: String): Int {
        val normalized = meal.lowercase()
        return when {
            "breakfast" in normalized -> MealType.MEAL_TYPE_BREAKFAST
            "lunch" in normalized -> MealType.MEAL_TYPE_LUNCH
            "dinner" in normalized -> MealType.MEAL_TYPE_DINNER
            "snack" in normalized -> MealType.MEAL_TYPE_SNACK
            else -> MealType.MEAL_TYPE_UNKNOWN
        }
    }

    /** True when the record came from this app, so imports must ignore it. */
    fun isSelfOrigin(record: Record, selfPackage: String): Boolean =
        record.metadata.dataOrigin.packageName == selfPackage

    /** Milliseconds shared by two half-open intervals, clamped at zero. */
    fun overlapMillis(
        aStart: Instant,
        aEnd: Instant,
        bStart: Instant,
        bEnd: Instant,
    ): Long {
        val start = maxOf(aStart.toEpochMilli(), bStart.toEpochMilli())
        val end = minOf(aEnd.toEpochMilli(), bEnd.toEpochMilli())
        return (end - start).coerceAtLeast(0L)
    }

    private fun metadata(clientRecordId: String, version: Long): Metadata =
        Metadata(clientRecordId = clientRecordId, clientRecordVersion = version)

    /**
     * A monotonically increasing version for overwrite semantics.
     *
     * Edit time wins because a user correcting a meal must update the existing
     * Health Connect row. Creation time is the fallback for rows that were never
     * edited, and the event timestamp covers imported or legacy rows where both
     * audit columns are zero.
     */
    private fun version(updatedAt: Long, createdAt: Long, timestamp: Long): Long = when {
        updatedAt > 0L -> updatedAt
        createdAt > 0L -> createdAt
        else -> timestamp.coerceAtLeast(1L)
    }

    private fun instant(millis: Long, zone: ZoneId): Pair<Instant, ZoneOffset> {
        val instant = Instant.ofEpochMilli(millis)
        return instant to zone.rules.getOffset(instant)
    }

    private fun startMillis(timestamp: Long, epochDay: Long): Long =
        if (timestamp > 0L) timestamp else epochDay * 86_400_000L
}
