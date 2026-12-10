package com.voidstack.fitness.more

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.data.SettingsPreferences
import com.voidstack.fitness.database.mapper.MealTargetMapper
import com.voidstack.fitness.database.mapper.ThemeMode
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.database.dao.ProfileDao
import com.voidstack.fitness.domain.calc.DayTargets
import com.voidstack.fitness.domain.calc.ExerciseCreditMode
import com.voidstack.fitness.domain.calc.MealTarget
import com.voidstack.fitness.goals.DEFAULT_MEALS
import com.voidstack.fitness.goals.GoalsProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import javax.inject.Inject

/** Settings-tab state. */
data class MoreState(
    val loaded: Boolean = false,
    val settings: UserSettings = UserSettings.defaults(),
    val targets: DayTargets? = null,
    val weekdayMultipliers: Map<DayOfWeek, Double> = emptyMap(),
    val mealTargets: List<MealTarget> = emptyList(),
    val today: LocalDate,
    val message: String? = null,
    /** Optional AI summary for the row subtitle — never contains the key. */
    val aiEnabled: Boolean = false,
    val aiTextReady: Boolean = false,
    val aiVisionReady: Boolean = false,
    val aiProviderLabel: String = "Not configured",
)

/**
 * Settings and profile, one screen.
 *
 * Two classes of setting live here and they behave differently on purpose:
 * presentation (theme, dynamic colour) takes effect immediately because the user
 * is looking at it; nutrition settings (net carbs, exercise credit, cycling) also
 * apply immediately but the preview targets underneath update with them so the
 * effect is visible rather than theoretical.
 */
@HiltViewModel
class MoreViewModel @Inject constructor(
    private val goalsProvider: GoalsProvider,
    private val preferences: SettingsPreferences,
    private val profileDao: ProfileDao,
    private val clock: AppClock,
    private val aiSettings: com.voidstack.fitness.ai.AiSettingsRepository,
) : ViewModel() {

    private val feed = MutableStateFlow(0)

    /** Preferences plus the AI summary, merged so [combine] stays at five flows. */
    private val uiPreferences = combine(
        preferences.preferences,
        aiSettings.config,
    ) { prefs, ai -> prefs to ai }

    val state: StateFlow<MoreState> = combine(
        goalsProvider.settings,
        goalsProvider.targets(clock.today()),
        uiPreferences,
        goalsProvider.mealTargets,
        feed,
    ) { settings, targets, merged, meals, _ ->
        val (prefs, ai) = merged
        MoreState(
            loaded = true,
            settings = settings,
            targets = targets,
            weekdayMultipliers = prefs.weekdayMultipliers,
            mealTargets = meals,
            today = clock.today(),
            aiEnabled = ai.enabled,
            aiTextReady = ai.textReady,
            aiVisionReady = ai.visionReady,
            aiProviderLabel = when {
                !ai.enabled -> "Off"
                !ai.textReady -> "Incomplete setup"
                ai.preset != null -> ai.preset!!.label.split(" (").first()
                else -> "Custom provider"
            },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MoreState(today = clock.today()),
    )

    fun consumeMessage() = feed.update { it }

    fun setTheme(mode: ThemeMode) {
        viewModelScope.launch { goalsProvider.saveTheme(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { goalsProvider.saveDynamicColor(enabled) }
    }

    fun setNetCarbs(enabled: Boolean) {
        viewModelScope.launch { goalsProvider.saveNetCarbs(enabled) }
    }

    fun setExerciseCredit(mode: ExerciseCreditMode) {
        viewModelScope.launch { goalsProvider.saveExerciseCredit(mode) }
    }

    fun setWaterGoal(ml: Int) {
        viewModelScope.launch { goalsProvider.saveWaterGoal(ml) }
    }

    /**
     * Assigns a weekday multiplier.
     *
     * A multiplier of exactly 1 is stored as "no cycling for this day" — keeping
     * a full seven-entry map of ones would make [TargetEngine] run the cycling
     * maths for every user whether they asked for it or not.
     */
    fun setWeekdayMultiplier(day: DayOfWeek, multiplier: Double) {
        viewModelScope.launch {
            val current = state.value.weekdayMultipliers.toMutableMap()
            if (multiplier == 1.0) current.remove(day) else current[day] = multiplier
            preferences.setWeekdayMultipliers(current)
        }
    }

    fun clearWeekdayCycling() {
        viewModelScope.launch { preferences.setWeekdayMultipliers(emptyMap()) }
    }

    /**
     * Replaces the per-meal calorie split.
     *
     * Passing an empty list clears every override and restores the default
     * 25/30/35/10 split, which is the only way to "unsplit" a day.
     */
    fun saveMealSplit(percentages: Map<String, Double>) {
        viewModelScope.launch {
            val targets = state.value.targets ?: return@launch
            val calories = targets.caloriesKcal
            val clean = percentages.filterValues { it > 0.0 }
            if (clean.isEmpty()) {
                profileDao.clearMealTargets()
                return@launch
            }
            profileDao.clearMealTargets()
            profileDao.upsertMealTargets(
                DEFAULT_MEALS.mapIndexedNotNull { index, meal ->
                    val pct = clean[meal] ?: return@mapIndexedNotNull null
                    val kcal = calories * pct / 100.0
                    MealTargetMapper.toEntity(
                        MealTarget(
                            mealName = meal,
                            caloriesKcal = kcal,
                            proteinG = targets.proteinG * pct / 100.0,
                            carbsG = targets.carbsG * pct / 100.0,
                            fatG = targets.fatG * pct / 100.0,
                        ),
                        id = "meal_$meal",
                        position = index,
                    )
                },
            )
        }
    }

    fun resetMealSplit() {
        viewModelScope.launch { profileDao.clearMealTargets() }
    }
}
