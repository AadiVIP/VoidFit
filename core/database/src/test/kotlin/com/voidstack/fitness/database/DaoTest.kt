package com.voidstack.fitness.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.entity.DayGoalOverrideEntity
import com.voidstack.fitness.database.entity.DiaryEntryEntity
import com.voidstack.fitness.database.entity.ExerciseLogEntity
import com.voidstack.fitness.database.entity.FastingSessionEntity
import com.voidstack.fitness.database.entity.MealGoalTargetEntity
import com.voidstack.fitness.database.entity.NutrientColumns
import com.voidstack.fitness.database.entity.SyncMetadataEntity
import com.voidstack.fitness.database.entity.UserProfileEntity
import com.voidstack.fitness.database.entity.WaterLogEntity
import com.voidstack.fitness.database.entity.WeightLogEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** CRUD and aggregation behaviour for the diary, profile and tracking tables. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DaoTest {

    private lateinit var db: VoidFitDatabase

    @Before
    fun setUp() {
        db = DatabaseProvider.createInMemory(ApplicationProvider.getApplicationContext<Context>())
    }

    @After
    fun tearDown() = db.close()

    private fun entry(
        id: String,
        day: Long,
        meal: String = "Breakfast",
        position: Int = 0,
        kcal: Double = 300.0,
        timestamp: Long = 0,
        foodId: String? = null,
    ) = DiaryEntryEntity(
        id = id,
        entryDate = day,
        timestamp = timestamp,
        meal = meal,
        mealPosition = position,
        foodId = foodId,
        foodName = "Test food",
        grams = 100.0,
        nutrients = NutrientColumns(caloriesKcal = kcal, proteinG = 10.0),
        createdAt = timestamp,
    )

    // ---------------------------------------------------------------- diary

    @Test
    fun `diary entry round trips`() = runTest {
        val dao = db.diaryDao()
        val e = entry("e1", 20_000L, kcal = 420.0)
        dao.upsert(e)
        assertThat(dao.findById("e1")).isEqualTo(e)
    }

    @Test
    fun `entries for a day are ordered by meal position then time`() = runTest {
        val dao = db.diaryDao()
        dao.upsertAll(
            listOf(
                entry("d1", 100, "Dinner", position = 3, timestamp = 300),
                entry("b1", 100, "Breakfast", position = 1, timestamp = 100),
                entry("l1", 100, "Lunch", position = 2, timestamp = 200),
                entry("b2", 100, "Breakfast", position = 1, timestamp = 150),
            ),
        )
        val ids = dao.entriesForDay(100).map { it.id }
        assertThat(ids).containsExactly("b1", "b2", "l1", "d1").inOrder()
    }

    @Test
    fun `entries for one day do not leak into another`() = runTest {
        val dao = db.diaryDao()
        dao.upsertAll(listOf(entry("a", 100), entry("b", 101)))
        assertThat(dao.entriesForDay(100).map { it.id }).containsExactly("a")
        assertThat(dao.countFor(101)).isEqualTo(1)
        assertThat(dao.countFor(102)).isEqualTo(0)
    }

    @Test
    fun `calorie total sums only the requested day`() = runTest {
        val dao = db.diaryDao()
        dao.upsertAll(
            listOf(
                entry("a", 100, kcal = 250.0),
                entry("b", 100, kcal = 150.0),
                entry("c", 101, kcal = 999.0),
            ),
        )
        assertThat(dao.totalCaloriesFor(100)).isEqualTo(400.0)
    }

    @Test
    fun `calorie total of an empty day is zero not null`() = runTest {
        assertThat(db.diaryDao().totalCaloriesFor(999)).isEqualTo(0.0)
    }

    @Test
    fun `copy day duplicates every entry onto the target date`() = runTest {
        val dao = db.diaryDao()
        dao.upsertAll(listOf(entry("a", 100, kcal = 100.0), entry("b", 100, kcal = 200.0)))
        dao.copyDay(100, 200) { original -> "copy_${original.id}" }

        val copied = dao.entriesForDay(200)
        assertThat(copied).hasSize(2)
        assertThat(copied.map { it.id }).containsExactly("copy_a", "copy_b")
        assertThat(dao.totalCaloriesFor(200)).isEqualTo(300.0)
        // The source day must be untouched.
        assertThat(dao.totalCaloriesFor(100)).isEqualTo(300.0)
    }

    @Test
    fun `copy meal duplicates only that meal section`() = runTest {
        val dao = db.diaryDao()
        dao.upsertAll(
            listOf(
                entry("b", 100, "Breakfast", position = 1),
                entry("l", 100, "Lunch", position = 2),
            ),
        )
        dao.copyMeal(100, 200, "Lunch") { "copy_${it.id}" }
        val copied = dao.entriesForDay(200)
        assertThat(copied.map { it.id }).containsExactly("copy_l")
        assertThat(copied.single().meal).isEqualTo("Lunch")
    }

    @Test
    fun `copy day of an empty day writes nothing`() = runTest {
        val dao = db.diaryDao()
        dao.copyDay(50, 51) { "x" }
        assertThat(dao.countFor(51)).isEqualTo(0)
    }

    @Test
    fun `entries between dates are inclusive and ordered`() = runTest {
        val dao = db.diaryDao()
        dao.upsertAll(listOf(entry("a", 100), entry("b", 101), entry("c", 102), entry("d", 103)))
        val between = dao.entriesBetween(101, 102).map { it.id }
        assertThat(between).containsExactly("b", "c").inOrder()
    }

    @Test
    fun `days with entries are distinct and newest first`() = runTest {
        val dao = db.diaryDao()
        dao.upsertAll(listOf(entry("a", 100), entry("b", 100), entry("c", 105)))
        assertThat(dao.daysWithEntries()).containsExactly(105L, 100L).inOrder()
    }

    @Test
    fun `diary flow emits on insert`() = runTest {
        val dao = db.diaryDao()
        assertThat(dao.observeEntriesForDay(100).first()).isEmpty()
        dao.upsert(entry("a", 100))
        assertThat(dao.observeEntriesForDay(100).first()).hasSize(1)
    }

    @Test
    fun `deleting a meal leaves the rest of the day intact`() = runTest {
        val dao = db.diaryDao()
        dao.upsertAll(listOf(entry("b", 100, "Breakfast"), entry("l", 100, "Lunch")))
        dao.deleteForMeal(100, "Breakfast")
        assertThat(dao.entriesForDay(100).map { it.id }).containsExactly("l")
    }

    // -------------------------------------------------------------- profile

    @Test
    fun `profile upsert is idempotent on the fixed primary id`() = runTest {
        val dao = db.profileDao()
        dao.upsert(UserProfileEntity(weightKg = 70.0))
        dao.upsert(UserProfileEntity(weightKg = 68.5))
        assertThat(dao.count()).isEqualTo(1)
        assertThat(dao.get()?.weightKg).isEqualTo(68.5)
    }

    @Test
    fun `profile is null before onboarding writes one`() = runTest {
        assertThat(db.profileDao().get()).isNull()
    }

    @Test
    fun `day override is unique per day`() = runTest {
        val dao = db.profileDao()
        dao.upsertDayOverride(
            DayGoalOverrideEntity(id = "o1", epochDay = 100, caloriesKcal = 1800.0),
        )
        // Same day, different id: the unique index must replace, not duplicate.
        dao.upsertDayOverride(
            DayGoalOverrideEntity(id = "o2", epochDay = 100, caloriesKcal = 2000.0),
        )
        val all = dao.dayOverridesBetween(0, 1000)
        assertThat(all).hasSize(1)
        assertThat(all.single().caloriesKcal).isEqualTo(2000.0)
    }

    @Test
    fun `meal targets are ordered by position`() = runTest {
        val dao = db.profileDao()
        dao.upsertMealTargets(
            listOf(
                MealGoalTargetEntity(id = "m3", mealName = "Dinner", position = 3),
                MealGoalTargetEntity(id = "m1", mealName = "Breakfast", position = 1),
            ),
        )
        assertThat(dao.mealTargets().map { it.mealName })
            .containsExactly("Breakfast", "Dinner").inOrder()
    }

    // -------------------------------------------------------------- tracking

    @Test
    fun `water total sums the day`() = runTest {
        val dao = db.trackingDao()
        dao.upsertWater(WaterLogEntity(id = "w1", epochDay = 100, amountMl = 250))
        dao.upsertWater(WaterLogEntity(id = "w2", epochDay = 100, amountMl = 500))
        dao.upsertWater(WaterLogEntity(id = "w3", epochDay = 101, amountMl = 999))
        assertThat(dao.waterTotalFor(100)).isEqualTo(750)
    }

    @Test
    fun `water total of an empty day is zero`() = runTest {
        assertThat(db.trackingDao().waterTotalFor(5)).isEqualTo(0)
    }

    @Test
    fun `exercise calories sum the day`() = runTest {
        val dao = db.trackingDao()
        dao.upsertExercise(
            ExerciseLogEntity(id = "x1", epochDay = 100, name = "Run", caloriesKcal = 320.0),
        )
        dao.upsertExercise(
            ExerciseLogEntity(id = "x2", epochDay = 100, name = "Lift", caloriesKcal = 180.0),
        )
        assertThat(dao.exerciseCaloriesFor(100)).isEqualTo(500.0)
    }

    @Test
    fun `weight is unique per day so a re-weigh replaces`() = runTest {
        val dao = db.trackingDao()
        dao.upsertWeight(WeightLogEntity(id = "w1", epochDay = 100, weightKg = 80.0))
        dao.upsertWeight(WeightLogEntity(id = "w2", epochDay = 100, weightKg = 79.4))
        assertThat(dao.weightsBetween(0, 1000)).hasSize(1)
        assertThat(dao.latestWeight()?.weightKg).isEqualTo(79.4)
    }

    @Test
    fun `latest weight picks the most recent day not the last inserted`() = runTest {
        val dao = db.trackingDao()
        dao.upsertWeight(WeightLogEntity(id = "a", epochDay = 200, weightKg = 78.0))
        dao.upsertWeight(WeightLogEntity(id = "b", epochDay = 100, weightKg = 82.0))
        assertThat(dao.latestWeight()?.weightKg).isEqualTo(78.0)
    }

    @Test
    fun `weight flow emits the newest entry`() = runTest {
        val dao = db.trackingDao()
        dao.upsertWeight(WeightLogEntity(id = "a", epochDay = 100, weightKg = 82.0))
        assertThat(dao.observeLatestWeight().first()?.weightKg).isEqualTo(82.0)
    }

    // --------------------------------------------------------------- fasting

    @Test
    fun `active session is the one without an end time`() = runTest {
        val dao = db.fastingDao()
        dao.upsert(
            FastingSessionEntity(
                id = "old",
                protocolId = "16:8",
                protocolName = "16:8",
                fastingHours = 16.0,
                eatingHours = 8.0,
                startTime = 1000,
                endTime = 2000,
            ),
        )
        dao.upsert(
            FastingSessionEntity(
                id = "open",
                protocolId = "16:8",
                protocolName = "16:8",
                fastingHours = 16.0,
                eatingHours = 8.0,
                startTime = 3000,
                endTime = null,
            ),
        )
        assertThat(dao.activeSession()?.id).isEqualTo("open")
        assertThat(dao.completedCount()).isEqualTo(1)
    }

    @Test
    fun `no active session when everything is closed`() = runTest {
        val dao = db.fastingDao()
        dao.upsert(
            FastingSessionEntity(
                id = "done",
                protocolId = "18:6",
                protocolName = "18:6",
                fastingHours = 18.0,
                eatingHours = 6.0,
                startTime = 1,
                endTime = 2,
            ),
        )
        assertThat(dao.activeSession()).isNull()
    }

    // ---------------------------------------------------------- sync metadata

    @Test
    fun `sync metadata set then read round trips`() = runTest {
        val dao = db.syncMetadataDao()
        dao.set("seed_version", "3")
        assertThat(dao.value("seed_version")).isEqualTo("3")
    }

    @Test
    fun `sync metadata overwrites the same key`() = runTest {
        val dao = db.syncMetadataDao()
        dao.set("k", "1")
        dao.set("k", "2")
        assertThat(dao.all()).hasSize(1)
        assertThat(dao.value("k")).isEqualTo("2")
    }

    @Test
    fun `missing sync key reads as null`() = runTest {
        assertThat(db.syncMetadataDao().value("nope")).isNull()
    }

    @Test
    fun `sync metadata upsertAll stores every entry`() = runTest {
        val dao = db.syncMetadataDao()
        dao.upsertAll(
            listOf(
                SyncMetadataEntity(key = "a", value = "1"),
                SyncMetadataEntity(key = "b", value = "2"),
            ),
        )
        assertThat(dao.all()).hasSize(2)
    }
}
