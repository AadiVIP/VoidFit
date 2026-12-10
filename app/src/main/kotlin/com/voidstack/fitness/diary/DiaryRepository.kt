package com.voidstack.fitness.diary

import com.voidstack.fitness.data.Ids
import com.voidstack.fitness.database.dao.DiaryDao
import com.voidstack.fitness.database.entity.FoodSource
import com.voidstack.fitness.database.mapper.DiaryEntryModel
import com.voidstack.fitness.database.mapper.DiaryMapper
import com.voidstack.fitness.database.mapper.FoodModel
import com.voidstack.fitness.diary.model.DiaryDay
import com.voidstack.fitness.diary.model.DiaryMealSection
import com.voidstack.fitness.diary.model.Portion
import com.voidstack.fitness.domain.calc.DiaryCalculator
import com.voidstack.fitness.domain.calc.DiaryDaySummary
import com.voidstack.fitness.domain.calc.MealSummary
import com.voidstack.fitness.domain.calc.UnitConverter
import com.voidstack.fitness.domain.model.Nutrients
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.Instant

/** Everything one diary date renders from, assembled in one place. */
data class DiaryDayData(
    val day: DiaryDay,
    val targetsReady: Boolean,
)

/**
 * All diary reads and writes.
 *
 * The important invariant is the one at the bottom of this file: a diary entry's
 * nutrient columns are an absolute snapshot taken when the food is logged. If
 * the underlying food row is corrected or deleted next month, last month's
 * diary still shows what was actually eaten. That is why nothing here stores a
 * food id as the source of truth for past nutrition.
 */
class DiaryRepository(
    private val diaryDao: DiaryDao,
    private val foodLogListener: FoodLogListener = FoodLogListener.NONE,
    private val writeHook: com.voidstack.fitness.healthconnect.HealthConnectWriteHook? = null,
) {

    // ------------------------------------------------------------- reading

    /**
     * Observes a single day.
     *
     * Targets arrive as a flow because they are themselves derived state (profile
     * × preferences × overrides). Taking a flow rather than a lambda keeps one
     * subscription per input: a synchronous `targetsFor(date)` callback would
     * force a re-query on every diary emission and could disagree with the ring
     * mid-update.
     */
    fun observeDay(
        date: LocalDate,
        targets: Flow<com.voidstack.fitness.domain.calc.DayTargets>,
        exerciseKcal: Flow<Double>,
        waterMl: Flow<Int>,
    ): Flow<DiaryDay> {
        val epochDay = date.toEpochDays().toLong()
        return combine(
            diaryDao.observeEntriesForDay(epochDay),
            targets,
            waterMl,
            exerciseKcal,
        ) { entries, dayTargets, water, exercise ->
            buildDay(date, entries.map(DiaryMapper::toModel), dayTargets, water, exercise)
        }
    }

    /** One-shot snapshot, used by export and by batch operations. */
    suspend fun snapshot(
        date: LocalDate,
        targets: com.voidstack.fitness.domain.calc.DayTargets,
        exerciseKcal: Double,
        waterMl: Int,
    ): DiaryDay {
        val entries = diaryDao.entriesForDay(date.toEpochDays().toLong())
        return buildDay(date, entries.map(DiaryMapper::toModel), targets, waterMl, exerciseKcal)
    }

    suspend fun entries(date: LocalDate): List<DiaryEntryModel> =
        diaryDao.entriesForDay(date.toEpochDays().toLong()).map(DiaryMapper::toModel)

    suspend fun entriesBetween(from: LocalDate, to: LocalDate): List<DiaryEntryModel> =
        diaryDao.entriesBetween(from.toEpochDays().toLong(), to.toEpochDays().toLong())
            .map(DiaryMapper::toModel)

    /**
     * Groups entries into the four meal sections plus any custom meal the user
     * has created, preserving a stable order.
     */
    fun buildDay(
        date: LocalDate,
        entries: List<DiaryEntryModel>,
        targets: com.voidstack.fitness.domain.calc.DayTargets,
        waterMl: Int,
        exerciseKcal: Double,
    ): DiaryDay {
        val summary: DiaryDaySummary = DiaryCalculator.summarize(
            targets = targets,
            entries = entries.map { it.nutrients },
            exerciseBurnedKcal = exerciseKcal,
            waterMl = waterMl,
        )

        val mealOrder = buildMealOrder(entries)
        val targetsByMeal = targets.mealTargets
        val sections = mealOrder.map { meal ->
            val mealEntries = entries.filter { it.meal == meal }
            DiaryMealSection(
                name = meal,
                entries = mealEntries,
                summary = MealSummary(
                    mealName = meal,
                    nutrients = DiaryCalculator.sum(mealEntries.map { it.nutrients }),
                    target = targetsByMeal[meal],
                    entryCount = mealEntries.size,
                ),
                caloriesTarget = targetsByMeal[meal]?.caloriesKcal ?: 0.0,
            )
        }

        return DiaryDay(
            date = date,
            targets = targets,
            summary = summary,
            entries = entries,
            meals = sections,
            waterMl = waterMl,
            exerciseKcal = exerciseKcal,
        )
    }

    /** Default meals first, then any custom meal names in first-seen order. */
    private fun buildMealOrder(entries: List<DiaryEntryModel>): List<String> {
        val seen = entries.map { it.meal }.distinct()
        val defaults = com.voidstack.fitness.goals.DEFAULT_MEALS
        return defaults + seen.filterNot { it in defaults }
    }

    // ------------------------------------------------------------- writing

    /**
     * Logs a food into a diary day.
     *
     * @param portion the resolved amount; its grams drive the nutrient snapshot.
     * @param meal the meal section to file it under.
     * @param timestamp the moment of eating; defaults to now.
     */
    suspend fun logFood(
        date: LocalDate,
        meal: String,
        portion: Portion,
        food: FoodModel,
        timestamp: Long,
        now: Long = System.currentTimeMillis(),
    ): DiaryEntryModel {
        val nutrients = food.per100g.forGrams(portion.grams)
        val entry = DiaryEntryModel(
            id = Ids.newId(),
            date = date,
            timestamp = timestamp,
            meal = meal,
            mealPosition = com.voidstack.fitness.goals.DEFAULT_MEALS.indexOf(meal)
                .let { if (it < 0) 99 else it },
            foodId = food.id,
            foodName = food.name,
            brand = food.brand,
            quantity = portion.quantity,
            unit = portion.unitLabel,
            grams = portion.grams,
            servings = portion.servings,
            nutrients = nutrients,
            isQuickAdd = false,
            source = food.source,
            notes = null,
            clientRecordId = null,
            createdAt = now,
            updatedAt = now,
        )
        diaryDao.upsert(DiaryMapper.toEntity(entry))
        foodLogListener.onFoodLogged(now)
        writeHook?.diaryChanged(listOf(entry.id))
        return entry
    }

    /** Adds a meal bundle (saved meal / recipe) as several diary rows. */
    suspend fun logBundle(
        date: LocalDate,
        meal: String,
        lines: List<BundleLine>,
        timestamp: Long,
        source: String = FoodSource.SAVED_MEAL,
        now: Long = System.currentTimeMillis(),
    ): List<DiaryEntryModel> {
        if (lines.isEmpty()) return emptyList()
        val position = com.voidstack.fitness.goals.DEFAULT_MEALS.indexOf(meal)
            .let { if (it < 0) 99 else it }
        val entries = lines.map { line ->
            DiaryEntryModel(
                id = Ids.newId(),
                date = date,
                timestamp = timestamp,
                meal = meal,
                mealPosition = position,
                foodId = line.foodId,
                foodName = line.name,
                brand = line.brand,
                quantity = line.quantity,
                unit = line.unit,
                grams = line.grams,
                servings = line.servings,
                nutrients = line.nutrients,
                isQuickAdd = false,
                source = source,
                notes = null,
                clientRecordId = null,
                createdAt = now,
                updatedAt = now,
            )
        }
        diaryDao.insertAll(entries.map(DiaryMapper::toEntity))
        foodLogListener.onFoodLogged(now)
        writeHook?.diaryChanged(entries.map { it.id })
        return entries
    }

    /** Quick-add calories and optional macros, with no food record behind it. */
    suspend fun quickAdd(
        date: LocalDate,
        meal: String,
        nutrients: Nutrients,
        timestamp: Long,
        label: String = "Quick add",
        now: Long = System.currentTimeMillis(),
    ): DiaryEntryModel {
        val entry = DiaryEntryModel(
            id = Ids.newId(),
            date = date,
            timestamp = timestamp,
            meal = meal,
            mealPosition = com.voidstack.fitness.goals.DEFAULT_MEALS.indexOf(meal)
                .let { if (it < 0) 99 else it },
            foodId = null,
            foodName = label,
            brand = null,
            quantity = 1.0,
            unit = "serving",
            grams = 0.0,
            servings = 1.0,
            nutrients = nutrients,
            isQuickAdd = true,
            source = FoodSource.USER,
            notes = null,
            clientRecordId = null,
            createdAt = now,
            updatedAt = now,
        )
        diaryDao.upsert(DiaryMapper.toEntity(entry))
        foodLogListener.onFoodLogged(now)
        writeHook?.diaryChanged(listOf(entry.id))
        return entry
    }

    /** Updates an existing entry, stamping `updated_at` and the new timestamp. */
    suspend fun updateEntry(entry: DiaryEntryModel, now: Long = System.currentTimeMillis()): Boolean {
        val existing = diaryDao.findById(entry.id) ?: return false
        diaryDao.upsert(
            DiaryMapper.toEntity(entry.copy(updatedAt = now, createdAt = existing.createdAt)),
        )
        writeHook?.diaryChanged(listOf(entry.id))
        return true
    }

    /** Changes an entry's eating time without touching its nutrients. */
    suspend fun retimeEntry(
        entryId: String,
        newTimestamp: Long,
        now: Long = System.currentTimeMillis(),
    ): Boolean {
        val existing = diaryDao.findById(entryId) ?: return false
        diaryDao.upsert(existing.copy(timestamp = newTimestamp, updatedAt = now))
        writeHook?.diaryChanged(listOf(entryId))
        return true
    }

    /** Moves an entry to a different meal section. */
    suspend fun moveEntry(
        entryId: String,
        newMeal: String,
        now: Long = System.currentTimeMillis(),
    ): Boolean {
        val existing = diaryDao.findById(entryId) ?: return false
        val position = com.voidstack.fitness.goals.DEFAULT_MEALS.indexOf(newMeal)
            .let { if (it < 0) 99 else it }
        diaryDao.upsert(existing.copy(meal = newMeal, mealPosition = position, updatedAt = now))
        writeHook?.diaryChanged(listOf(entryId))
        return true
    }

    suspend fun deleteEntry(entryId: String) {
        diaryDao.deleteById(entryId)
        writeHook?.diaryDeleted(listOf(entryId))
    }

    /**
     * Restores entries removed by [clearMeal].
     *
     * Uses upsert rather than insert so a double-tapped undo cannot crash on the
     * primary key, and preserves the original ids so any open edit sheet still
     * points at the same row.
     */
    suspend fun restoreEntries(entries: List<DiaryEntryModel>) {
        if (entries.isEmpty()) return
        diaryDao.upsertAll(entries.map(DiaryMapper::toEntity))
        writeHook?.diaryChanged(entries.map { it.id })
    }

    // --------------------------------------------------------------- copy

    /** Copies every entry from [from] to [to]. Returns the number copied. */
    suspend fun copyDay(from: LocalDate, to: LocalDate): Int {
        val fromDay = from.toEpochDays().toLong()
        val toDay = to.toEpochDays().toLong()
        if (fromDay == toDay) return 0
        val sourceCount = diaryDao.countFor(fromDay)
        if (sourceCount == 0) return 0
        diaryDao.copyDay(fromDay, toDay) { Ids.newId() }
        writeHook?.diaryChanged(diaryDao.entriesForDay(toDay).map { it.id })
        return sourceCount
    }

    /** Copies one meal from [from] to [to]. Returns the number copied. */
    suspend fun copyMeal(from: LocalDate, to: LocalDate, meal: String): Int {
        val fromDay = from.toEpochDays().toLong()
        val toDay = to.toEpochDays().toLong()
        val count = diaryDao.entriesForDay(fromDay).count { it.meal == meal }
        if (count == 0) return 0
        diaryDao.copyMeal(fromDay, toDay, meal) { Ids.newId() }
        writeHook?.diaryChanged(diaryDao.entriesForDay(toDay).map { it.id })
        return count
    }

    /**
     * Replays one food across a range of days — the "I eat this every morning"
     * case. Returns how many days actually received an entry.
     *
     * Days in the past are included on purpose: batch logging a week of breakfast
     * after the fact is a real workflow, not an edge case.
     */
    suspend fun logAcrossDays(
        dates: List<LocalDate>,
        meal: String,
        portion: Portion,
        food: FoodModel,
        timestampOf: (LocalDate) -> Long,
        now: Long = System.currentTimeMillis(),
    ): Int {
        if (dates.isEmpty()) return 0
        val entities = dates.map { date ->
            val nutrients = food.per100g.forGrams(portion.grams)
            DiaryMapper.toEntity(
                DiaryEntryModel(
                    id = Ids.newId(),
                    date = date,
                    timestamp = timestampOf(date),
                    meal = meal,
                    mealPosition = com.voidstack.fitness.goals.DEFAULT_MEALS.indexOf(meal)
                        .let { if (it < 0) 99 else it },
                    foodId = food.id,
                    foodName = food.name,
                    brand = food.brand,
                    quantity = portion.quantity,
                    unit = portion.unitLabel,
                    grams = portion.grams,
                    servings = portion.servings,
                    nutrients = nutrients,
                    isQuickAdd = false,
                    source = food.source,
                    notes = null,
                    clientRecordId = null,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        }
        diaryDao.insertAll(entities)
        writeHook?.diaryChanged(entities.map { it.id })
        return entities.size
    }

    /** Deletes a whole meal section for a date. */
    suspend fun clearMeal(date: LocalDate, meal: String) {
        val day = date.toEpochDays().toLong()
        val removed = diaryDao.entriesForDay(day).filter { it.meal == meal }.map { it.id }
        diaryDao.deleteForMeal(day, meal)
        writeHook?.diaryDeleted(removed)
    }

    /** Deletes an entire day's entries. */
    suspend fun clearDay(date: LocalDate) {
        val day = date.toEpochDays().toLong()
        val removed = diaryDao.entriesForDay(day).map { it.id }
        diaryDao.deleteForDay(day)
        writeHook?.diaryDeleted(removed)
    }

    companion object {
        /** Resolves a food + raw amount into a [Portion] using its serving metadata. */
        fun resolvePortion(food: FoodModel, quantity: Double, unit: com.voidstack.fitness.domain.calc.FoodUnit): Portion {
            val converted = UnitConverter.toGrams(
                amount = quantity,
                unit = unit,
                serving = food.servingInfo,
            )
            val grams = if (converted.grams.isNaN() || converted.grams <= 0.0) {
                // An unresolvable unit (e.g. "3 slices" with no per-slice weight)
                // falls back to the declared serving so logging never produces a
                // zero-calorie entry the user has to notice and fix.
                food.servingGrams * quantity.coerceAtLeast(1.0)
            } else {
                converted.grams
            }
            val servings = if (food.servingGrams > 0.0) grams / food.servingGrams else 1.0
            return Portion(
                quantity = quantity,
                unit = unit,
                grams = grams,
                servings = servings,
                unitLabel = unit.symbol,
            )
        }
    }
}

/** One line in a bundled meal (saved meal or recipe portion). */
data class BundleLine(
    val foodId: String?,
    val name: String,
    val brand: String?,
    val quantity: Double,
    val unit: String,
    val grams: Double,
    val servings: Double,
    val nutrients: Nutrients,
)

/** Epoch-millis helper for "this date at this time". */
fun timestampFor(date: LocalDate, hour: Int, minute: Int, zone: TimeZone): Long =
    Instant.fromEpochMilliseconds(0).let {
        kotlinx.datetime.LocalDateTime(date.year, date.monthNumber, date.dayOfMonth, hour, minute)
            .toInstant(zone).toEpochMilliseconds()
    }
