package com.voidstack.fitness.diary

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.database.mapper.FoodModel
import com.voidstack.fitness.diary.model.Portion
import com.voidstack.fitness.domain.calc.FoodUnit
import com.voidstack.fitness.domain.model.Nutrients
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Diary write semantics against real SQLite.
 *
 * Copying, batch logging and quick adds are the operations users notice when
 * they are wrong — a duplicated lunch or a double-counted breakfast. These run
 * against an in-memory Room database so the SQL, not just the repository's
 * Kotlin, is exercised.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DiaryRepositoryTest {

    private lateinit var db: VoidFitDatabase
    private lateinit var repository: DiaryRepository

    @Before
    fun setUp() {
        db = DatabaseProvider.createInMemory(ApplicationProvider.getApplicationContext())
        repository = DiaryRepository(db.diaryDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun food(
        id: String = "food-1",
        name: String = "Chicken breast",
        caloriesPer100g: Double = 165.0,
        proteinPer100g: Double = 31.0,
        servingGrams: Double = 100.0,
    ): FoodModel = FoodModel(
        id = id,
        name = name,
        nameNormalized = name.lowercase(),
        brand = null,
        barcode = null,
        description = null,
        servingGrams = servingGrams,
        servingDescription = "${servingGrams.toInt()} g",
        gramsPerCount = null,
        per100g = Nutrients(
            caloriesKcal = caloriesPer100g,
            proteinG = proteinPer100g,
            carbsG = 0.0,
            fatG = 3.6,
        ),
        source = "CORE",
        isVerified = true,
        isUserCreated = false,
        popularity = 0,
        category = null,
        aisle = null,
        dietTags = emptyList(),
        allergens = emptyList(),
        createdAt = 0,
        updatedAt = 0,
        remoteRevision = null,
    )

    private fun portion(grams: Double): Portion = Portion(
        quantity = grams,
        unit = FoodUnit.GRAM,
        grams = grams,
        servings = grams / 100.0,
        unitLabel = "g",
    )

    private val day = LocalDate(2024, 12, 2)

    @Test
    fun `logFood snapshots nutrients from the portion weight`() = runTest {
        val entry = repository.logFood(
            date = day,
            meal = "Lunch",
            portion = portion(150.0),
            food = food(),
            timestamp = 1_000L,
        )

        assertThat(entry.nutrients.caloriesKcal).isWithin(0.001).of(247.5)
        assertThat(entry.nutrients.proteinG).isWithin(0.001).of(46.5)
        assertThat(entry.grams).isEqualTo(150.0)
        assertThat(entry.mealPosition).isEqualTo(1)
        assertThat(repository.entries(day)).hasSize(1)
    }

    @Test
    fun `logAcrossDays writes one independent entry per date`() = runTest {
        val dates = listOf(day, day.plus(1), day.plus(2))

        val written = repository.logAcrossDays(
            dates = dates,
            meal = "Breakfast",
            portion = portion(100.0),
            food = food(),
            timestampOf = { date -> date.toEpochDays().toLong() * 1000L },
        )

        assertThat(written).isEqualTo(3)
        assertThat(repository.entries(day)).hasSize(1)
        assertThat(repository.entries(day.plus(2))).hasSize(1)
        val ids = dates.flatMap { repository.entries(it) }.map { it.id }
        assertThat(ids.toSet()).hasSize(3)
        assertThat(dates.flatMap { repository.entries(it) }.map { it.timestamp })
            .containsExactly(day.toEpochDays() * 1000L, day.plus(1).toEpochDays() * 1000L,
                day.plus(2).toEpochDays() * 1000L)
    }

    @Test
    fun `copyDay duplicates the source and keeps new ids`() = runTest {
        repository.logFood(day, "Breakfast", portion(100.0), food(), 1L)
        repository.logFood(day, "Dinner", portion(200.0), food(), 2L)

        val copied = repository.copyDay(day, day.plus(1))

        assertThat(copied).isEqualTo(2)
        assertThat(repository.entries(day)).hasSize(2)
        val target = repository.entries(day.plus(1))
        assertThat(target).hasSize(2)
        assertThat(target.map { it.id }.toSet())
            .containsNoneIn(repository.entries(day).map { it.id })
        assertThat(target.map { it.meal }).containsExactly("Breakfast", "Dinner")
        assertThat(target.sumOf { it.nutrients.caloriesKcal })
            .isWithin(0.001).of(
                repository.entries(day).sumOf { it.nutrients.caloriesKcal },
            )
    }

    @Test
    fun `copyDay onto the same date is a no-op`() = runTest {
        repository.logFood(day, "Breakfast", portion(100.0), food(), 1L)
        assertThat(repository.copyDay(day, day)).isEqualTo(0)
        assertThat(repository.entries(day)).hasSize(1)
    }

    @Test
    fun `copyMeal copies only the requested section`() = runTest {
        repository.logFood(day, "Breakfast", portion(100.0), food(), 1L)
        repository.logFood(day, "Lunch", portion(100.0), food(), 2L)

        val copied = repository.copyMeal(day, day.plus(1), "Lunch")

        assertThat(copied).isEqualTo(1)
        assertThat(repository.entries(day.plus(1)).map { it.meal })
            .containsExactly("Lunch")
        assertThat(repository.copyMeal(day, day.plus(2), "Snacks")).isEqualTo(0)
        assertThat(repository.entries(day.plus(2))).isEmpty()
    }

    @Test
    fun `retimeEntry changes the clock but not the meal`() = runTest {
        val entry = repository.logFood(day, "Lunch", portion(100.0), food(), 100L)

        val ok = repository.retimeEntry(entry.id, newTimestamp = 9_999L, now = 5L)

        assertThat(ok).isTrue()
        val updated = repository.entries(day).single()
        assertThat(updated.timestamp).isEqualTo(9_999L)
        assertThat(updated.meal).isEqualTo("Lunch")
        assertThat(updated.updatedAt).isEqualTo(5L)
        assertThat(repository.retimeEntry("missing", 1L)).isFalse()
    }

    @Test
    fun `moveEntry changes meal and position`() = runTest {
        val entry = repository.logFood(day, "Lunch", portion(100.0), food(), 100L)

        assertThat(repository.moveEntry(entry.id, "Dinner")).isTrue()

        val updated = repository.entries(day).single()
        assertThat(updated.meal).isEqualTo("Dinner")
        assertThat(updated.mealPosition).isEqualTo(2)
    }

    @Test
    fun `delete and clear operations remove exactly what they claim`() = runTest {
        val a = repository.logFood(day, "Breakfast", portion(100.0), food(), 1L)
        repository.logFood(day, "Lunch", portion(100.0), food(), 2L)
        repository.logFood(day.plus(1), "Dinner", portion(100.0), food(), 3L)

        repository.deleteEntry(a.id)
        assertThat(repository.entries(day).map { it.meal }).containsExactly("Lunch")

        repository.clearMeal(day, "Lunch")
        assertThat(repository.entries(day)).isEmpty()
        assertThat(repository.entries(day.plus(1))).hasSize(1)

        repository.clearDay(day.plus(1))
        assertThat(repository.entries(day.plus(1))).isEmpty()
    }

    @Test
    fun `restoreEntries brings a cleared meal back with its ids`() = runTest {
        val first = repository.logFood(day, "Lunch", portion(100.0), food(), 1L)
        val second = repository.logFood(day, "Lunch", portion(50.0), food(), 2L)
        repository.clearMeal(day, "Lunch")
        assertThat(repository.entries(day)).isEmpty()

        repository.restoreEntries(listOf(first, second))

        assertThat(repository.entries(day).map { it.id })
            .containsExactly(first.id, second.id)
        // Double undo is an upsert, not a constraint crash.
        repository.restoreEntries(listOf(first, second))
        assertThat(repository.entries(day)).hasSize(2)
    }

    @Test
    fun `quickAdd stores a flagged synthetic entry`() = runTest {
        val entry = repository.quickAdd(
            date = day,
            meal = "Snacks",
            nutrients = Nutrients(caloriesKcal = 250.0, proteinG = 10.0),
            timestamp = 500L,
            label = "Protein bar",
        )

        assertThat(entry.isQuickAdd).isTrue()
        assertThat(entry.foodId).isNull()
        assertThat(entry.foodName).isEqualTo("Protein bar")
        assertThat(entry.meal).isEqualTo("Snacks")
        assertThat(repository.entries(day).single().nutrients.caloriesKcal)
            .isEqualTo(250.0)
    }

    @Test
    fun `buildDay groups entries and sums the day`() = runTest {
        repository.logFood(day, "Breakfast", portion(100.0), food(), 1L)
        repository.logFood(day, "Breakfast", portion(50.0), food(), 2L)
        repository.logFood(day, "Dinner", portion(200.0), food(), 3L)
        val settings = com.voidstack.fitness.database.mapper.UserSettings.defaults()
        val targets = com.voidstack.fitness.goals.TargetEngine.targetsFor(settings, day)

        val built = repository.buildDay(
            date = day,
            entries = repository.entries(day),
            targets = targets,
            waterMl = 750,
            exerciseKcal = 0.0,
        )

        assertThat(built.totalEntries).isEqualTo(3)
        assertThat(built.waterMl).isEqualTo(750)
        assertThat(built.meals.first { it.name == "Breakfast" }.entries).hasSize(2)
        assertThat(built.meals.first { it.name == "Dinner" }.entries).hasSize(1)
        assertThat(built.meals.first { it.name == "Lunch" }.entries).isEmpty()
        // 100 + 50 + 200 g at 165 kcal/100 g.
        assertThat(built.nutrients.caloriesKcal).isWithin(0.001).of(577.5)
        assertThat(built.proteinG).isWithin(0.001).of(108.5)
    }

    @Test
    fun `entriesBetween is inclusive of both endpoints`() = runTest {
        repository.logFood(day, "Breakfast", portion(100.0), food(), 1L)
        repository.logFood(day.plus(5), "Lunch", portion(100.0), food(), 2L)
        repository.logFood(day.plus(6), "Dinner", portion(100.0), food(), 3L)

        val inRange = repository.entriesBetween(day, day.plus(5))

        assertThat(inRange).hasSize(2)
        assertThat(inRange.map { it.date }).containsExactly(day, day.plus(5))
    }
}

private fun LocalDate.plus(days: Int): LocalDate =
    LocalDate.fromEpochDays(toEpochDays() + days)
