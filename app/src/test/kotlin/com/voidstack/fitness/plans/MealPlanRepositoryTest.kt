package com.voidstack.fitness.plans

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.data.UserSettingsRepository
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.database.entity.FoodSource
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.diary.FoodLogListener
import com.voidstack.fitness.domain.calc.FastingProtocol
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.domain.plan.MealPlan
import com.voidstack.fitness.domain.plan.MealSlot
import com.voidstack.fitness.domain.plan.PlanDay
import com.voidstack.fitness.domain.plan.PlanRecipe
import com.voidstack.fitness.domain.plan.PlannedMeal
import com.voidstack.fitness.goals.GoalsProvider
import com.voidstack.fitness.fasting.FastingRepository
import com.voidstack.fitness.testing.FakeSettingsPreferences
import com.voidstack.fitness.testing.FixedClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The planner's write side.
 *
 * The solver itself is tested in `:core:domain`; these tests cover the app
 * obligations around it: persistence, selective day regeneration, slot edits,
 * meal-prep alignment, and turning a planned serving into a real diary row.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MealPlanRepositoryTest {

    private lateinit var db: VoidFitDatabase
    private lateinit var repository: MealPlanRepository
    private lateinit var clock: FixedClock
    private var logEvents = 0

    private val weekStart = LocalDate(2024, 12, 2)

    @Before
    fun setUp() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = DatabaseProvider.createInMemory(context)
        db.recipeDao().seedTestRecipes()
        clock = FixedClock()
        val settings = UserSettingsRepository(db.profileDao())
        val goals = GoalsProvider(settings, db.profileDao(), FakeSettingsPreferences())
        val diary = DiaryRepository(
            diaryDao = db.diaryDao(),
            foodLogListener = FoodLogListener { logEvents++ },
        )
        repository = MealPlanRepository(
            recipeDao = db.recipeDao(),
            diaryDao = db.diaryDao(),
            diaryRepository = diary,
            goalsProvider = goals,
            clock = clock,
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `generateWeek persists seven full days`() = runTest {
        val week = repository.generateWeek(weekStart, PlannerPreferences())

        assertThat(week.days).hasSize(7)
        week.days.forEach { day ->
            assertThat(day.meals).hasSize(4)
            assertThat(day.meals.map { it.slot }).containsExactlyElementsIn(MealSlot.entries)
        }
        assertThat(db.recipeDao().plan("week_${weekStart.toEpochDays()}")).isNotNull()

        val observed = repository.observeWeek(weekStart).first()
        assertThat(observed).isNotNull()
        assertThat(observed!!.days).hasSize(7)
        assertThat(observed.feasibility).isEqualTo(week.feasibility)
        assertThat(observed.notes).isEqualTo(week.notes)
    }

    @Test
    fun `regenerateDay leaves the rest of the week untouched`() = runTest {
        val original = repository.generateWeek(weekStart, PlannerPreferences())
        val untouched = listOf(0, 1, 3, 4, 5, 6).map { index ->
            original.days[index].meals.map { it.recipeId to it.servings }
        }

        val updated = repository.regenerateDay(weekStart, 2, PlannerPreferences())

        assertThat(updated).isNotNull()
        assertThat(updated!!.days[2].meals).hasSize(4)
        listOf(0, 1, 3, 4, 5, 6).forEachIndexed { position, dayIndex ->
            assertThat(updated.days[dayIndex].meals.map { it.recipeId to it.servings })
                .isEqualTo(untouched[position])
        }
        assertThat(updated.notes.any { it.contains("Day 3 regenerated") }).isTrue()
    }

    @Test
    fun `slot edits persist and candidates obey the filters`() = runTest {
        repository.generateWeek(weekStart, PlannerPreferences())
        val lunchCandidates = repository.candidateRecipes(
            PlannerPreferences(),
            MealSlot.LUNCH,
        )
        assertThat(lunchCandidates).isNotEmpty()
        val target = lunchCandidates.first()

        val assigned = repository.assignSlot(weekStart, 0, MealSlot.LUNCH, target.id)
        assertThat(assigned).isNotNull()
        assertThat(
            assigned!!.days[0].meals.first { it.slot == MealSlot.LUNCH }.recipeId,
        ).isEqualTo(target.id)

        val scaled = repository.setServings(weekStart, 0, MealSlot.LUNCH, 1.75)
        assertThat(
            scaled!!.days[0].meals.first { it.slot == MealSlot.LUNCH }.servings,
        ).isEqualTo(1.75)

        val removed = repository.removeSlot(weekStart, 0, MealSlot.LUNCH)
        assertThat(removed!!.days[0].meals.map { it.slot }).doesNotContain(MealSlot.LUNCH)

        val emptySlot = repository.assignSlot(weekStart, 0, MealSlot.LUNCH, target.id)
        assertThat(emptySlot!!.days[0].meals.map { it.slot }).contains(MealSlot.LUNCH)

        // Filters are the solver's own filter, not a UI copy.
        val vegan = repository.candidateRecipes(
            PlannerPreferences(
                diet = com.voidstack.fitness.domain.plan.DietPreference.VEGETARIAN,
            ),
            MealSlot.LUNCH,
        )
        assertThat(vegan.map { it.id }).contains("r_lunch")
        assertThat(vegan.map { it.id }).doesNotContain("r_dinner")
    }

    @Test
    fun `logging writes a recipe diary row and guards duplicates`() = runTest {
        val plan = repository.generateWeek(weekStart, PlannerPreferences())
        val breakfast = plan.days[0].meals.first { it.slot == MealSlot.BREAKFAST }
        val date = weekStart.plus(0, DateTimeUnit.DAY)

        val first = repository.logSlot(weekStart, 0, MealSlot.BREAKFAST)
        assertThat(first).isInstanceOf(PlanLogResult.Logged::class.java)
        assertThat(logEvents).isEqualTo(1)

        val entries = db.diaryDao().entriesForDay(date.toEpochDays().toLong())
        assertThat(entries).hasSize(1)
        assertThat(entries.first().meal).isEqualTo("Breakfast")
        assertThat(entries.first().foodId).isEqualTo(breakfast.recipeId)
        assertThat(entries.first().source).isEqualTo(FoodSource.RECIPE)
        assertThat(entries.first().nutrients.caloriesKcal).isGreaterThan(0.0)

        val duplicate = repository.logSlot(weekStart, 0, MealSlot.BREAKFAST)
        assertThat(duplicate).isInstanceOf(PlanLogResult.AlreadyLogged::class.java)
        assertThat(db.diaryDao().entriesForDay(date.toEpochDays().toLong())).hasSize(1)

        val allowed = repository.logSlot(weekStart, 0, MealSlot.BREAKFAST, allowDuplicate = true)
        assertThat(allowed).isInstanceOf(PlanLogResult.Logged::class.java)
        assertThat(db.diaryDao().entriesForDay(date.toEpochDays().toLong())).hasSize(2)
        assertThat(logEvents).isEqualTo(2)
    }

    @Test
    fun `logDay skips already logged slots`() = runTest {
        repository.generateWeek(weekStart, PlannerPreferences())

        val first = repository.logDay(weekStart, 1)
        assertThat(first).isEqualTo(PlanLogResult.Logged(slots = 4, skipped = 0))
        assertThat(logEvents).isEqualTo(4)

        val second = repository.logDay(weekStart, 1)
        assertThat(second).isEqualTo(PlanLogResult.AlreadyLogged(slots = 4))
        assertThat(logEvents).isEqualTo(4)
    }

    @Test
    fun `meal prep alignment reuses recipes and sums servings per batch`() = runTest {
        val recipes = listOf("r_a", "r_b", "r_c").associate { id ->
            id to PlanRecipe(
                id = id,
                name = id.uppercase(),
                perServing = Nutrients(caloriesKcal = 500.0, proteinG = 30.0, carbsG = 50.0, fatG = 15.0),
                meals = setOf(MealSlot.LUNCH),
            )
        }
        val days = (0 until 7).map { index ->
            val recipeId = listOf("r_a", "r_b", "r_c")[index % 3]
            PlanDay(
                dayIndex = index,
                meals = listOf(
                    PlannedMeal(
                        dayIndex = index,
                        slot = MealSlot.LUNCH,
                        recipeId = recipeId,
                        recipeName = recipeId.uppercase(),
                        servings = index + 1.0,
                    ),
                ),
                totals = Nutrients.EMPTY,
                calorieTarget = 500.0,
                proteinTarget = 30.0,
                carbTarget = 50.0,
                fatTarget = 15.0,
            )
        }
        val plan = MealPlan(
            days = days,
            iterations = 0,
            objective = 0.0,
            feasibility = MealPlan.Feasibility.GOOD,
            notes = emptyList(),
        )

        val aligned = MealPlanRepository.alignForMealPrep(plan, recipes, batchDays = 3, weekStart = weekStart)

        // Days 1 and 2 now eat what day 0 cooked, but keep their own portions.
        assertThat(aligned.plan.days[1].meals.single().recipeId).isEqualTo("r_a")
        assertThat(aligned.plan.days[2].meals.single().recipeId).isEqualTo("r_a")
        assertThat(aligned.plan.days[1].meals.single().servings).isEqualTo(2.0)
        assertThat(aligned.plan.days[2].meals.single().servings).isEqualTo(3.0)

        val firstBatch = aligned.batches.first {
            it.recipeName == "R_A" && it.windowEnd == weekStart.plus(2, DateTimeUnit.DAY)
        }
        assertThat(firstBatch.servings).isEqualTo(6.0)
        assertThat(aligned.plan.notes.any { it.contains("Meal-prep mode") }).isTrue()
    }

    @Test
    fun `logging during an active fast raises the active fast prompt`() = runTest {
        val fasting = FastingRepository(db.fastingDao())
        fasting.start(FastingProtocol.DEFAULT, clock.nowMillis() - 60 * 60 * 1000L)
        fasting.active.first { it != null }

        val diary = DiaryRepository(db.diaryDao(), fasting)
        val goals = GoalsProvider(
            UserSettingsRepository(db.profileDao()),
            db.profileDao(),
            FakeSettingsPreferences(),
        )
        val fastRepository = MealPlanRepository(
            recipeDao = db.recipeDao(),
            diaryDao = db.diaryDao(),
            diaryRepository = diary,
            goalsProvider = goals,
            clock = clock,
        )
        fastRepository.generateWeek(
            weekStart,
            PlannerPreferences(slots = setOf(MealSlot.BREAKFAST)),
        )

        fastRepository.logSlot(weekStart, 0, MealSlot.BREAKFAST)

        assertThat(fasting.prompt.value).isNotNull()
        assertThat(fasting.prompt.value!!.protocolName).isEqualTo(FastingProtocol.DEFAULT.name)
    }

    @Test
    fun `tiny pools surface the raised repeat cap in the stored plan`() = runTest {
        db.recipeDao().allRecipes().forEach { db.recipeDao().deleteRecipe(it.id) }
        val breakfast = defaultTestRecipes().first()
        db.recipeDao().seedTestRecipes(
            listOf(
                breakfast.copy(id = "r_b1", name = "Breakfast One"),
                breakfast.copy(id = "r_b2", name = "Breakfast Two"),
            ),
        )

        val week = repository.generateWeek(
            weekStart,
            PlannerPreferences(slots = setOf(MealSlot.BREAKFAST)),
        )

        assertThat(week.days).hasSize(7)
        assertThat(week.notes.any { it.contains("repeat limit raised") }).isTrue()
        val stored = db.recipeDao().plan("week_${weekStart.toEpochDays()}")
        assertThat(stored!!.notes).contains("repeat limit raised")
    }
}
