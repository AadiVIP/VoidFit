package com.voidstack.fitness.healthconnect

import androidx.health.connect.client.records.MealType
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.healthconnect.HealthConnectFixtures.diaryEntry
import com.voidstack.fitness.healthconnect.HealthConnectFixtures.bodyFat
import com.voidstack.fitness.healthconnect.HealthConnectFixtures.water
import com.voidstack.fitness.healthconnect.HealthConnectFixtures.weightLog
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Test

/**
 * The write contract: deterministic ids, monotonic versions and a valid
 * interval for every record type Health Connect accepts.
 */
class HealthConnectMappersTest {

    private val utc = ZoneId.of("UTC")

    @Test
    fun `nutrition maps identity, interval, meal and every nutrient`() {
        val record = HealthConnectMappers.nutritionRecord(diaryEntry(), utc)

        assertThat(record.metadata.clientRecordId).isEqualTo("diary_entry-1")
        assertThat(record.metadata.clientRecordVersion).isEqualTo(2_000L)
        assertThat(record.name).isEqualTo("Oatmeal with berries")
        assertThat(record.mealType).isEqualTo(MealType.MEAL_TYPE_BREAKFAST)

        val start = Instant.ofEpochMilli(HealthConnectFixtures.TEN_AM.toEpochMilli())
        assertThat(record.startTime).isEqualTo(start)
        assertThat(record.endTime).isEqualTo(start.plusSeconds(60))
        assertThat(record.startZoneOffset).isEqualTo(ZoneOffset.UTC)

        assertThat(record.energy!!.inKilocalories).isWithin(0.001).of(420.0)
        assertThat(record.protein!!.inGrams).isWithin(0.001).of(18.0)
        assertThat(record.totalCarbohydrate!!.inGrams).isWithin(0.001).of(55.0)
        assertThat(record.totalFat!!.inGrams).isWithin(0.001).of(12.0)
        assertThat(record.dietaryFiber!!.inGrams).isWithin(0.001).of(7.5)
        assertThat(record.sugar!!.inGrams).isWithin(0.001).of(9.0)
        assertThat(record.saturatedFat!!.inGrams).isWithin(0.001).of(2.0)
        assertThat(record.cholesterol!!.inMilligrams).isWithin(0.001).of(5.0)
        assertThat(record.sodium!!.inMilligrams).isWithin(0.001).of(210.0)
        assertThat(record.potassium!!.inMilligrams).isWithin(0.001).of(330.0)
        assertThat(record.vitaminA!!.inMicrograms).isWithin(0.001).of(40.0)
        assertThat(record.vitaminC!!.inMilligrams).isWithin(0.001).of(12.0)
        assertThat(record.vitaminD!!.inMicrograms).isWithin(0.001).of(1.5)
        assertThat(record.vitaminB12!!.inMicrograms).isWithin(0.001).of(0.8)
        assertThat(record.calcium!!.inMilligrams).isWithin(0.001).of(120.0)
        assertThat(record.iron!!.inMilligrams).isWithin(0.001).of(3.2)
        assertThat(record.magnesium!!.inMilligrams).isWithin(0.001).of(45.0)
        assertThat(record.zinc!!.inMilligrams).isWithin(0.001).of(1.6)
        assertThat(record.caffeine!!.inMilligrams).isWithin(0.001).of(80.0)
    }

    @Test
    fun `nutrition leaves unmeasured micronutrients null instead of zero`() {
        val record = HealthConnectMappers.nutritionRecord(
            diaryEntry(nutrients = com.voidstack.fitness.database.entity.NutrientColumns(
                caloriesKcal = 100.0,
                proteinG = 1.0,
                carbsG = 2.0,
                fatG = 3.0,
            )),
            utc,
        )

        assertThat(record.caffeine).isNull()
        assertThat(record.vitaminC).isNull()
        assertThat(record.dietaryFiber).isNull()
    }

    @Test
    fun `meal names map to the four Health Connect meal types`() {
        assertThat(HealthConnectMappers.mealType("Breakfast"))
            .isEqualTo(MealType.MEAL_TYPE_BREAKFAST)
        assertThat(HealthConnectMappers.mealType("Lunch"))
            .isEqualTo(MealType.MEAL_TYPE_LUNCH)
        assertThat(HealthConnectMappers.mealType("Dinner"))
            .isEqualTo(MealType.MEAL_TYPE_DINNER)
        assertThat(HealthConnectMappers.mealType("Snack"))
            .isEqualTo(MealType.MEAL_TYPE_SNACK)
        assertThat(HealthConnectMappers.mealType("Elevenses"))
            .isEqualTo(MealType.MEAL_TYPE_UNKNOWN)
    }

    @Test
    fun `client record version grows when an entry is edited`() {
        val first = HealthConnectMappers.nutritionRecord(
            diaryEntry(createdAt = 1_000, updatedAt = 1_000),
            utc,
        )
        val edited = HealthConnectMappers.nutritionRecord(
            diaryEntry(createdAt = 1_000, updatedAt = 5_000),
            utc,
        )

        assertThat(edited.metadata.clientRecordVersion)
            .isGreaterThan(first.metadata.clientRecordVersion)
        assertThat(edited.metadata.clientRecordId)
            .isEqualTo(first.metadata.clientRecordId)
    }

    @Test
    fun `hydration maps volume and client id`() {
        val record = HealthConnectMappers.hydrationRecord(water(), utc)

        assertThat(record.volume.inLiters).isWithin(0.001).of(0.35)
        assertThat(record.metadata.clientRecordId).isEqualTo("water_water-1")
        assertThat(record.endTime.toEpochMilli() - record.startTime.toEpochMilli())
            .isEqualTo(60_000L)
    }

    @Test
    fun `weight and body fat share the source log but keep separate ids`() {
        val log = weightLog()
        val weight = HealthConnectMappers.weightRecord(log, utc)
        val fat = HealthConnectMappers.bodyFatRecord(log, utc)!!

        assertThat(weight.weight.inKilograms).isWithin(0.001).of(82.4)
        assertThat(weight.metadata.clientRecordId).isEqualTo("weight_weight-1")
        assertThat(fat.percentage.value).isWithin(0.001).of(21.5)
        assertThat(fat.metadata.clientRecordId).isEqualTo("bodyfat_weight-1")
        assertThat(fat.time).isEqualTo(weight.time)
    }

    @Test
    fun `body fat is omitted when the log has no percentage`() {
        assertThat(HealthConnectMappers.bodyFatRecord(weightLog(bodyFatPercent = null), utc))
            .isNull()
    }

    @Test
    fun `height and bmr use stable profile ids`() {
        val height = HealthConnectMappers.heightRecord(180.0, 12_345L, utc)
        val bmr = HealthConnectMappers.bmrRecord(1_680.0, 12_345L, utc)

        assertThat(height.height.inMeters).isWithin(0.001).of(1.8)
        assertThat(height.metadata.clientRecordId).isEqualTo("height_profile")
        assertThat(bmr.basalMetabolicRate.inKilocaloriesPerDay)
            .isWithin(0.001).of(1_680.0)
        assertThat(bmr.metadata.clientRecordId).isEqualTo("bmr_profile")
    }

    @Test
    fun `timestampless rows fall back to the epoch day and still end later`() {
        val record = HealthConnectMappers.nutritionRecord(
            diaryEntry(timestamp = 0L, epochDay = 19_875L),
            utc,
        )

        assertThat(record.startTime.toEpochMilli()).isEqualTo(19_875L * 86_400_000L)
        assertThat(record.endTime.toEpochMilli())
            .isEqualTo(record.startTime.toEpochMilli() + 60_000L)
    }

    @Test
    fun `overlap maths clamps at zero and measures shared time`() {
        val aStart = Instant.parse("2024-06-01T10:00:00Z")
        val aEnd = Instant.parse("2024-06-01T11:00:00Z")

        assertThat(
            HealthConnectMappers.overlapMillis(
                aStart,
                aEnd,
                Instant.parse("2024-06-01T10:30:00Z"),
                Instant.parse("2024-06-01T11:30:00Z"),
            ),
        ).isEqualTo(30 * 60 * 1000L)

        assertThat(
            HealthConnectMappers.overlapMillis(
                aStart,
                aEnd,
                Instant.parse("2024-06-01T12:00:00Z"),
                Instant.parse("2024-06-01T13:00:00Z"),
            ),
        ).isEqualTo(0L)
    }

    @Test
    fun `self origin is detected by package name`() {
        val own = HealthConnectFixtures.exercise("own", origin = HealthConnectFixtures.SELF)
        val external = HealthConnectFixtures.exercise("ext", origin = HealthConnectFixtures.WATCH)

        assertThat(HealthConnectMappers.isSelfOrigin(own, HealthConnectFixtures.SELF)).isTrue()
        assertThat(HealthConnectMappers.isSelfOrigin(external, HealthConnectFixtures.SELF)).isFalse()
    }
}
