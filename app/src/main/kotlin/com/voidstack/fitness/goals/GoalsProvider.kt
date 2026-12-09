package com.voidstack.fitness.goals

import com.voidstack.fitness.data.SettingsPreferences
import com.voidstack.fitness.data.UserSettingsRepository
import com.voidstack.fitness.database.dao.ProfileDao
import com.voidstack.fitness.database.mapper.DayGoalOverride
import com.voidstack.fitness.database.mapper.DayGoalOverrideMapper
import com.voidstack.fitness.database.mapper.MealTargetMapper
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.domain.calc.DayTargets
import com.voidstack.fitness.domain.calc.MealTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.math.roundToInt

/**
 * Everything needed to compute today's (or any day's) targets, kept live.
 *
 * Screens never call [TargetEngine] directly. They read this, which merges the
 * four independent inputs — profile settings, UI preferences, per-date
 * overrides, per-meal overrides — into one reactive answer. When a user edits
 * their goal in onboarding, the dashboard and the diary both update without
 * either screen knowing the other exists.
 */
class GoalsProvider(
    private val settingsRepository: UserSettingsRepository,
    private val profileDao: ProfileDao,
    private val preferences: SettingsPreferences,
) {

    /** Profile + goal settings, live. */
    val settings: Flow<UserSettings> = settingsRepository.observe().distinctUntilChanged()

    /** Weekday cycling multipliers, live. */
    val weekdayMultipliers: Flow<Map<DayOfWeek, Double>> =
        preferences.preferences.map { it.weekdayMultipliers }.distinctUntilChanged()

    /** Per-meal target overrides, live. */
    val mealTargets: Flow<List<MealTarget>> =
        profileDao.observeMealTargets().map { rows -> rows.map(MealTargetMapper::toModel) }
            .distinctUntilChanged()

    /**
     * Live targets for one date.
     *
     * The override is read inside the flow so editing a day's target from the
     * diary updates the ring immediately.
     */
    fun targets(date: LocalDate): Flow<DayTargets> {
        val epochDay = date.toEpochDays().toLong()
        return combine(
            settings,
            weekdayMultipliers,
            mealTargets,
        ) { settings, multipliers, meals ->
            val override = profileDao.dayOverride(epochDay)?.let(DayGoalOverrideMapper::toModel)
            TargetEngine.targetsFor(
                settings = settings,
                date = date,
                weekdayMultipliers = multipliers,
                override = override,
                mealTargets = meals,
            )
        }.distinctUntilChanged()
    }

    /** Non-reactive target computation for a background task or a snapshot. */
    suspend fun targetsNow(date: LocalDate): DayTargets {
        val settings = settingsRepository.current()
        val multipliers = preferences.preferences.first().weekdayMultipliers
        val override = profileDao.dayOverride(date.toEpochDays().toLong())
            ?.let(DayGoalOverrideMapper::toModel)
        val meals = profileDao.mealTargets().map(MealTargetMapper::toModel)
        return TargetEngine.targetsFor(
            settings = settings,
            date = date,
            weekdayMultipliers = multipliers,
            override = override,
            mealTargets = meals,
        )
    }

    /**
     * Targets for a contiguous range of dates.
     *
     * The thirty-day progress view needs one target per day; calling
     * [targetsNow] in a loop would re-read the profile row and the override
     * table thirty times over. This reads each input exactly once and reuses
     * [TargetEngine] for the per-day maths.
     */
    suspend fun targetsRange(from: LocalDate, to: LocalDate): Map<LocalDate, DayTargets> {
        val settings = settingsRepository.current()
        val multipliers = preferences.preferences.first().weekdayMultipliers
        val meals = profileDao.mealTargets().map(MealTargetMapper::toModel)
        val overrides = profileDao.dayOverridesBetween(
            from.toEpochDays().toLong(),
            to.toEpochDays().toLong(),
        ).associate { entity -> entity.epochDay to DayGoalOverrideMapper.toModel(entity) }
        val result = LinkedHashMap<LocalDate, DayTargets>()
        var cursor = from
        while (cursor <= to) {
            result[cursor] = TargetEngine.targetsFor(
                settings = settings,
                date = cursor,
                weekdayMultipliers = multipliers,
                override = overrides[cursor.toEpochDays().toLong()],
                mealTargets = meals,
            )
            cursor = LocalDate.fromEpochDays(cursor.toEpochDays() + 1)
        }
        return result
    }

    /** Stores or clears a per-date calorie/macro override. */
    suspend fun setDayOverride(override: DayGoalOverride?): Boolean {
        if (override == null) return false
        profileDao.upsertDayOverride(DayGoalOverrideMapper.toEntity(override))
        return true
    }

    suspend fun clearDayOverride(date: LocalDate) {
        profileDao.deleteDayOverride(date.toEpochDays().toLong())
    }

    suspend fun dayOverride(date: LocalDate): DayGoalOverride? =
        profileDao.dayOverride(date.toEpochDays().toLong())?.let(DayGoalOverrideMapper::toModel)

    // ------------------------------------------------------ quick setters

    /** Persists a dashboard preset choice made on the dashboard itself. */
    suspend fun saveDashboardPreset(preset: com.voidstack.fitness.database.mapper.DashboardPreset) {
        updateSettings { it.copy(dashboardPreset = preset) }
    }

    /** Persists a new daily water target. */
    suspend fun saveWaterGoal(ml: Int) {
        updateSettings { it.copy(waterGoalMl = ml.coerceIn(250, 8000)) }
    }

    /** Persists a theme choice so the root theme follows it immediately. */
    suspend fun saveTheme(mode: com.voidstack.fitness.database.mapper.ThemeMode) {
        updateSettings { it.copy(themeMode = mode) }
    }

    suspend fun saveDynamicColor(enabled: Boolean) {
        updateSettings { it.copy(useDynamicColor = enabled) }
    }

    suspend fun saveNetCarbs(enabled: Boolean) {
        updateSettings { it.copy(netCarbsMode = enabled) }
    }

    suspend fun saveExerciseCredit(mode: com.voidstack.fitness.domain.calc.ExerciseCreditMode) {
        updateSettings { it.copy(exerciseCreditMode = mode) }
    }

    /**
     * Applies an adaptive-TDEE suggestion as the new calorie goal.
     *
     * The request is clamped to the range the goal engine already treats as
     * safe, so a noisy check-in cannot write a 600 kcal target. Returns false
     * when the input is not a finite positive number.
     */
    suspend fun saveCalorieGoal(kcal: Double): Boolean {
        if (!kcal.isFinite() || kcal <= 0.0) return false
        val safe = kcal.roundToInt().coerceIn(1200, 6000)
        updateSettings { it.copy(customCalorieTarget = safe) }
        return true
    }

    /** Read-modify-write of the single profile row. */
    private suspend fun updateSettings(transform: (UserSettings) -> UserSettings) {
        settingsRepository.save(transform(settingsRepository.current()))
    }
}
