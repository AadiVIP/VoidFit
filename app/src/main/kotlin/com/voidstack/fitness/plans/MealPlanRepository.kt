package com.voidstack.fitness.plans

import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.database.dao.DiaryDao
import com.voidstack.fitness.database.dao.RecipeDao
import com.voidstack.fitness.database.entity.FoodSource
import com.voidstack.fitness.database.mapper.MealPlanMapper
import com.voidstack.fitness.database.mapper.RecipeMapper
import com.voidstack.fitness.database.mapper.RecipeModel
import com.voidstack.fitness.diary.BundleLine
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.diary.timestampFor
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.domain.plan.DietPreference
import com.voidstack.fitness.domain.plan.MealPlan
import com.voidstack.fitness.domain.plan.MealPlanSolver
import com.voidstack.fitness.domain.plan.MealSlot
import com.voidstack.fitness.domain.plan.PlanDay
import com.voidstack.fitness.domain.plan.PlanRecipe
import com.voidstack.fitness.domain.plan.PlanRequest
import com.voidstack.fitness.domain.plan.PlannedMeal
import com.voidstack.fitness.goals.GoalsProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.math.abs
import kotlin.math.min

/** Result of tapping "Log" on a planned slot or day. */
sealed interface PlanLogResult {
    data class Logged(val slots: Int, val skipped: Int = 0) : PlanLogResult
    data class AlreadyLogged(val slots: Int) : PlanLogResult
    data object NoPlan : PlanLogResult
    data object NoMeal : PlanLogResult
}

/** Aligned plan plus the batch-cook instructions that fall out of it. */
data class MealPrepAlignment(
    val plan: MealPlan,
    val batches: List<PrepBatch>,
)

/**
 * Reads and writes weekly plans.
 *
 * The solver stays in `:core:domain`; this class owns the app-side concerns:
 * turning goal settings into a [PlanRequest], persisting the result, applying
 * single-slot edits, and writing planned meals into the diary as normal diary
 * entries (so the existing fast prompt and diary maths apply unchanged).
 */
class MealPlanRepository(
    private val recipeDao: RecipeDao,
    private val diaryDao: DiaryDao,
    private val diaryRepository: DiaryRepository,
    private val goalsProvider: GoalsProvider,
    private val clock: AppClock,
) {

    fun observeWeek(weekStart: LocalDate): Flow<PlannerWeek?> =
        recipeDao.observePlanForStart(weekStart.toEpochDays().toLong())
            .map { it?.toWeek() }

    fun observeLoggedKeys(weekStart: LocalDate, days: Int = 7): Flow<Set<String>> {
        val from = weekStart.toEpochDays().toLong()
        val to = weekStart.plus(days - 1, DateTimeUnit.DAY).toEpochDays().toLong()
        return diaryDao.observeEntriesBetween(from, to).map { entries ->
            entries.filter { it.source == FoodSource.RECIPE && it.foodId != null }
                .map { "${it.entryDate}|${it.meal}|${it.foodId}" }
                .toSet()
        }
    }

    suspend fun latestWeek(): PlannerWeek? = recipeDao.latestPlan()?.toWeek()

    suspend fun generateWeek(
        weekStart: LocalDate,
        preferences: PlannerPreferences,
    ): PlannerWeek {
        val recipes = loadPlanRecipes()
        val dates = weekDates(weekStart)
        val targets = dates.map { goalsProvider.targetsNow(it) }
        val slots = preferences.orderedSlots.ifEmpty { MealSlot.entries.toList() }
        val request = PlanRequest(
            days = dates.size,
            dailyCalories = targets.map { it.caloriesKcal },
            dailyProteinG = targets.map { it.proteinG },
            dailyCarbsG = targets.map { it.carbsG },
            dailyFatG = targets.map { it.fatG },
            diet = preferences.diet,
            excludedAllergens = preferences.excludedAllergens,
            requiredTags = preferences.requiredTags,
            slots = slots,
            maxPrepMinutes = preferences.maxPrepMinutes,
            // Meal prep deliberately raises the repeat cap: the whole point is
            // to cook one dish once and eat it across a batch window.
            maxRepeatsPerRecipe = if (preferences.mealPrep) dates.size else 3,
            seed = weekStart.toEpochDays().toLong(),
        )
        val solved = MealPlanSolver.solve(recipes, request)
        val finalPlan = if (preferences.mealPrep) {
            alignForMealPrep(
                plan = solved,
                recipes = recipes.associateBy { it.id },
                batchDays = preferences.batchDays,
                weekStart = weekStart,
            ).plan
        } else {
            solved
        }
        return persist(finalPlan, weekStart, preferences.diet, clock.nowMillis())
    }

    /**
     * Re-solves one day without touching the other six.
     *
     * The day is solved as a one-day request, then inserted back into the stored
     * plan. Any slots the user had removed stay removed.
     */
    suspend fun regenerateDay(
        weekStart: LocalDate,
        dayIndex: Int,
        preferences: PlannerPreferences,
    ): PlannerWeek? {
        val current = loadWeek(weekStart) ?: return null
        val day = current.days.getOrNull(dayIndex) ?: return current
        val date = weekStart.plus(dayIndex, DateTimeUnit.DAY)
        val target = goalsProvider.targetsNow(date)
        val slots = day.meals.map { it.slot }.distinct().sortedBy { it.ordinal }
            .ifEmpty { preferences.orderedSlots.ifEmpty { MealSlot.entries.toList() } }
        val recipes = loadPlanRecipes()
        val request = PlanRequest(
            days = 1,
            dailyCalories = listOf(target.caloriesKcal),
            dailyProteinG = listOf(target.proteinG),
            dailyCarbsG = listOf(target.carbsG),
            dailyFatG = listOf(target.fatG),
            diet = preferences.diet,
            excludedAllergens = preferences.excludedAllergens,
            requiredTags = preferences.requiredTags,
            slots = slots,
            maxPrepMinutes = preferences.maxPrepMinutes,
            maxRepeatsPerRecipe = slots.size,
            seed = date.toEpochDays().toLong(),
        )
        val solved = MealPlanSolver.solve(recipes, request)
        if (solved.days.isEmpty()) return current

        val replacement = solved.days.first().meals.map {
            it.copy(dayIndex = dayIndex)
        }
        val days = current.days.toMutableList()
        days[dayIndex] = day.copy(meals = replacement)
        val rebuilt = rebuild(current.toMealPlan().copy(days = days), recipes.associateBy { it.id })
        return persist(
            rebuilt.copy(
                notes = rebuilt.notes + "Day ${dayIndex + 1} regenerated with the current filters.",
            ),
            weekStart,
            current.diet,
            clock.nowMillis(),
        )
    }

    /** Recipes the Preferences sheet would allow in a slot right now. */
    suspend fun candidateRecipes(
        preferences: PlannerPreferences,
        slot: MealSlot,
    ): List<PlanRecipe> {
        val recipes = loadPlanRecipes()
        val slots = preferences.orderedSlots.ifEmpty { MealSlot.entries.toList() }
        val request = PlanRequest(
            days = 1,
            dailyCalories = listOf(2_000.0),
            dailyProteinG = listOf(120.0),
            dailyCarbsG = listOf(220.0),
            dailyFatG = listOf(65.0),
            diet = preferences.diet,
            excludedAllergens = preferences.excludedAllergens,
            requiredTags = preferences.requiredTags,
            slots = slots,
            maxPrepMinutes = preferences.maxPrepMinutes,
        )
        val eligible = MealPlanSolver.eligibleRecipes(recipes, request)
        val forSlot = eligible.filter { slot in it.meals }
        return (forSlot.ifEmpty { eligible }).sortedWith(
            compareBy<PlanRecipe> { it.prepMinutes }.thenBy { it.name.lowercase() },
        )
    }

    suspend fun assignSlot(
        weekStart: LocalDate,
        dayIndex: Int,
        slot: MealSlot,
        recipeId: String,
    ): PlannerWeek? {
        val current = loadWeek(weekStart) ?: return null
        val day = current.days.getOrNull(dayIndex) ?: return current
        val recipe = recipeDao.recipe(recipeId)?.let(RecipeMapper::toModel) ?: return current
        val existing = day.meals.firstOrNull { it.slot == slot }
        val meal = PlannedMeal(
            dayIndex = dayIndex,
            slot = slot,
            recipeId = recipe.id,
            recipeName = recipe.name,
            servings = existing?.servings ?: 1.0,
        )
        val meals = (day.meals.filterNot { it.slot == slot } + meal)
            .sortedBy { it.slot.ordinal }
        return updateDay(current, dayIndex, day.copy(meals = meals), weekStart)
    }

    suspend fun setServings(
        weekStart: LocalDate,
        dayIndex: Int,
        slot: MealSlot,
        servings: Double,
    ): PlannerWeek? {
        val current = loadWeek(weekStart) ?: return null
        val day = current.days.getOrNull(dayIndex) ?: return current
        val clamped = servings.coerceIn(0.25, 4.0)
        val meals = day.meals.map {
            if (it.slot == slot) it.copy(servings = clamped) else it
        }
        return updateDay(current, dayIndex, day.copy(meals = meals), weekStart)
    }

    suspend fun removeSlot(
        weekStart: LocalDate,
        dayIndex: Int,
        slot: MealSlot,
    ): PlannerWeek? {
        val current = loadWeek(weekStart) ?: return null
        val day = current.days.getOrNull(dayIndex) ?: return current
        val meals = day.meals.filterNot { it.slot == slot }
        return updateDay(current, dayIndex, day.copy(meals = meals), weekStart)
    }

    suspend fun logSlot(
        weekStart: LocalDate,
        dayIndex: Int,
        slot: MealSlot,
        allowDuplicate: Boolean = false,
    ): PlanLogResult {
        val current = loadWeek(weekStart) ?: return PlanLogResult.NoPlan
        val day = current.days.getOrNull(dayIndex) ?: return PlanLogResult.NoMeal
        val meal = day.meals.firstOrNull { it.slot == slot } ?: return PlanLogResult.NoMeal
        val existing = existingEntries(weekStart, dayIndex, slot, meal.recipeId)
        if (existing.isNotEmpty() && !allowDuplicate) {
            return PlanLogResult.AlreadyLogged(existing.size)
        }
        return if (logMeal(weekStart, dayIndex, slot, meal.recipeId, meal.servings)) {
            PlanLogResult.Logged(slots = 1, skipped = existing.size)
        } else {
            PlanLogResult.NoMeal
        }
    }

    /**
     * Logs every not-yet-logged slot of a day. Already-logged slots are skipped,
     * so tapping "Log day" twice cannot silently duplicate the whole day.
     */
    suspend fun logDay(weekStart: LocalDate, dayIndex: Int): PlanLogResult {
        val current = loadWeek(weekStart) ?: return PlanLogResult.NoPlan
        val day = current.days.getOrNull(dayIndex) ?: return PlanLogResult.NoMeal
        var logged = 0
        var skipped = 0
        for (meal in day.meals.sortedBy { it.slot.ordinal }) {
            val existing = existingEntries(weekStart, dayIndex, meal.slot, meal.recipeId)
            if (existing.isNotEmpty()) {
                skipped++
                continue
            }
            if (logMeal(weekStart, dayIndex, meal.slot, meal.recipeId, meal.servings)) logged++
        }
        return if (logged == 0) {
            PlanLogResult.AlreadyLogged(skipped)
        } else {
            PlanLogResult.Logged(logged, skipped)
        }
    }

    // ------------------------------------------------------------- internals

    private suspend fun loadWeek(weekStart: LocalDate): PlannerWeek? =
        recipeDao.plan(planId(weekStart))?.toWeek()

    private suspend fun loadPlanRecipes(): List<PlanRecipe> =
        recipeDao.allRecipes().map { RecipeMapper.toPlanRecipe(RecipeMapper.toModel(it)) }

    private suspend fun updateDay(
        current: PlannerWeek,
        dayIndex: Int,
        day: PlanDay,
        weekStart: LocalDate,
    ): PlannerWeek {
        val recipes = loadPlanRecipes().associateBy { it.id }
        val days = current.days.toMutableList()
        days[dayIndex] = day
        val rebuilt = rebuild(current.toMealPlan().copy(days = days), recipes)
        return persist(rebuilt, weekStart, current.diet, clock.nowMillis())
    }

    private suspend fun persist(
        plan: MealPlan,
        weekStart: LocalDate,
        diet: DietPreference,
        now: Long,
    ): PlannerWeek {
        val id = planId(weekStart)
        val entity = MealPlanMapper.toEntity(
            id = id,
            name = "Week of ${weekStart.shortLabel()}",
            startDate = weekStart,
            days = plan.days,
            objective = plan.objective,
            feasibility = plan.feasibility.name,
            diet = diet,
            notes = plan.notes.joinToString("\n"),
            now = now,
        )
        recipeDao.upsertPlan(entity)
        return PlannerWeek(
            id = id,
            weekStart = weekStart,
            days = plan.days,
            feasibility = plan.feasibility,
            notes = plan.notes,
            diet = diet,
            createdAt = now,
        )
    }

    private suspend fun logMeal(
        weekStart: LocalDate,
        dayIndex: Int,
        slot: MealSlot,
        recipeId: String,
        servings: Double,
    ): Boolean {
        val recipe: RecipeModel = recipeDao.recipe(recipeId)?.let(RecipeMapper::toModel)
            ?: return false
        val date = weekStart.plus(dayIndex, DateTimeUnit.DAY)
        val multi = servings.coerceIn(0.25, 4.0)
        diaryRepository.logBundle(
            date = date,
            meal = slot.label,
            lines = listOf(
                BundleLine(
                    foodId = recipe.id,
                    name = recipe.name,
                    brand = null,
                    quantity = multi,
                    unit = "serving",
                    grams = recipe.servingGrams * multi,
                    servings = multi,
                    nutrients = recipe.perServing * multi,
                ),
            ),
            timestamp = timestampFor(date, slotHour(slot), slotMinute(slot), clock.zone()),
            source = FoodSource.RECIPE,
            now = clock.nowMillis(),
        )
        return true
    }

    private suspend fun existingEntries(
        weekStart: LocalDate,
        dayIndex: Int,
        slot: MealSlot,
        recipeId: String,
    ): List<com.voidstack.fitness.database.entity.DiaryEntryEntity> {
        val date = weekStart.plus(dayIndex, DateTimeUnit.DAY)
        return diaryDao.entriesForDay(date.toEpochDays().toLong())
            .filter { it.meal == slot.label && it.foodId == recipeId }
    }

    private fun slotHour(slot: MealSlot): Int = when (slot) {
        MealSlot.BREAKFAST -> 8
        MealSlot.LUNCH -> 13
        MealSlot.DINNER -> 19
        MealSlot.SNACKS -> 16
    }

    private fun slotMinute(slot: MealSlot): Int = if (slot == MealSlot.DINNER) 30 else 0

    private fun planId(weekStart: LocalDate): String = "week_${weekStart.toEpochDays()}"

    private fun com.voidstack.fitness.database.entity.MealPlanEntity.toWeek(): PlannerWeek =
        PlannerWeek(
            id = id,
            weekStart = LocalDate.fromEpochDays(startEpochDay.toInt()),
            days = MealPlanMapper.decodedDays(this),
            feasibility = runCatching { MealPlan.Feasibility.valueOf(feasibility) }
                .getOrDefault(MealPlan.Feasibility.PARTIAL),
            notes = notes.split('\n').filter { it.isNotBlank() },
            diet = runCatching { DietPreference.valueOf(diet) }
                .getOrDefault(DietPreference.OMNIVORE),
            createdAt = createdAt,
        )

    private fun PlannerWeek.toMealPlan(): MealPlan = MealPlan(
        days = days,
        iterations = 0,
        objective = 0.0,
        feasibility = feasibility,
        notes = notes,
    )

    companion object {

        private fun rebuild(plan: MealPlan, recipes: Map<String, PlanRecipe>): MealPlan {
            val days = plan.days.map { day ->
                val totals = day.meals.fold(Nutrients.EMPTY) { acc, meal ->
                    val recipe = recipes[meal.recipeId] ?: return@fold acc
                    acc + recipe.perServing * meal.servings
                }
                day.copy(totals = totals)
            }
            return plan.copy(days = days, feasibility = feasibilityOf(days))
        }

        private fun feasibilityOf(days: List<PlanDay>): MealPlan.Feasibility = when {
            days.isEmpty() -> MealPlan.Feasibility.PARTIAL
            days.all { it.isWithinTargets(5.0) } -> MealPlan.Feasibility.OPTIMAL
            days.all { it.isWithinTargets(10.0) } -> MealPlan.Feasibility.GOOD
            days.count { it.isWithinTargets(10.0) } >= (days.size * 0.7).toInt() ->
                MealPlan.Feasibility.ACCEPTABLE
            else -> MealPlan.Feasibility.PARTIAL
        }

        /**
         * Batch-cook alignment.
         *
         * For each window of [batchDays], the first day becomes the cooking day
         * and the following days repeat its per-slot recipes, keeping each day's
         * own serving size so calorie targets stay as close as possible. This is
         * intentionally a post-processing step: it makes the reuse visible and
         * testable rather than hoping the solver happens to repeat itself.
         */
        internal fun alignForMealPrep(
            plan: MealPlan,
            recipes: Map<String, PlanRecipe>,
            batchDays: Int,
            weekStart: LocalDate,
        ): MealPrepAlignment {
            val window = batchDays.coerceIn(1, 7)
            if (window <= 1 || plan.days.size <= 1) {
                return MealPrepAlignment(
                    plan = plan,
                    batches = prepBatches(plan.days, window, weekStart),
                )
            }

            val aligned = plan.days.toMutableList()
            var start = 0
            while (start < aligned.size) {
                val end = min(start + window, aligned.size)
                val source = aligned[start]
                for (index in start + 1 until end) {
                    val target = aligned[index]
                    val sourceBySlot = source.meals.associateBy { it.slot }
                    val targetBySlot = target.meals.associateBy { it.slot }
                    val merged = sourceBySlot.map { (slot, meal) ->
                        meal.copy(
                            dayIndex = target.dayIndex,
                            servings = targetBySlot[slot]?.servings ?: meal.servings,
                        )
                    } + target.meals.filter { it.slot !in sourceBySlot.keys }
                    aligned[index] = target.copy(meals = merged.sortedBy { it.slot.ordinal })
                }
                start = end
            }

            val rebuilt = rebuild(
                plan.copy(days = aligned),
                recipes,
            )
            val batches = prepBatches(rebuilt.days, window, weekStart)
            val note = "Meal-prep mode reused meals in $window-day batches; " +
                "${batches.size} recipe batch(es) to prep."
            return MealPrepAlignment(
                plan = rebuilt.copy(notes = rebuilt.notes + note),
                batches = batches,
            )
        }

        /** Sums each recipe's actual servings inside every batch window. */
        fun prepBatches(
            days: List<PlanDay>,
            batchDays: Int,
            weekStart: LocalDate,
        ): List<PrepBatch> {
            val window = batchDays.coerceIn(1, 7)
            val out = mutableListOf<PrepBatch>()
            var start = 0
            while (start < days.size) {
                val end = min(start + window, days.size)
                val slice = days.subList(start, end)
                slice.flatMap { it.meals }
                    .groupBy { it.recipeId }
                    .forEach { (_, meals) ->
                        out += PrepBatch(
                            recipeName = meals.first().recipeName,
                            servings = meals.sumOf { it.servings },
                            prepOn = weekStart.plus(start, DateTimeUnit.DAY),
                            windowStart = weekStart.plus(start, DateTimeUnit.DAY),
                            windowEnd = weekStart.plus(end - 1, DateTimeUnit.DAY),
                        )
                    }
                start = end
            }
            return out.sortedWith(
                compareBy<PrepBatch> { it.prepOn }.thenBy { it.recipeName.lowercase() },
            )
        }

        /** Absolute macro deviation, used only for display ordering in tests. */
        internal fun calorieDeviation(day: PlanDay): Double =
            abs(day.totals.caloriesKcal - day.calorieTarget)
    }
}
