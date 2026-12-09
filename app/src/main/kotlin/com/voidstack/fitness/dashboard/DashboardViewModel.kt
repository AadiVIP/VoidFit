package com.voidstack.fitness.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.database.mapper.DashboardPreset
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.domain.calc.FastingSession
import com.voidstack.fitness.fasting.FastingRepository
import com.voidstack.fitness.diary.model.DiaryDay
import com.voidstack.fitness.domain.calc.DayTargets
import com.voidstack.fitness.domain.calc.MacroTargets
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.goals.GoalsProvider
import com.voidstack.fitness.tracking.TrackingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import javax.inject.Inject

/** Which group of nutrients the dashboard's bar area shows. */
enum class DashboardPresetUi(val label: String, val preset: DashboardPreset) {
    CALORIES_MACROS("Calories & macros", DashboardPreset.CALORIES_MACROS),
    HEART_HEALTHY("Heart healthy", DashboardPreset.HEART_HEALTHY),
    CARB_CONSCIOUS("Carb conscious", DashboardPreset.CARB_CONSCIOUS),
    CUSTOM("Custom", DashboardPreset.CUSTOM),
    ;

    companion object {
        fun of(preset: DashboardPreset): DashboardPresetUi =
            entries.firstOrNull { it.preset == preset } ?: CALORIES_MACROS
    }
}

/** A single dashboard bar. */
data class DashboardBar(
    val label: String,
    val consumed: Double,
    val target: Double,
    val unit: String,
    val isLimit: Boolean = false,
) {
    val progress: Double
        get() = if (target <= 0.0) 0.0 else (consumed / target).coerceIn(0.0, 1.0)

    val over: Boolean get() = isLimit && target > 0.0 && consumed > target
}

/** Everything the dashboard renders. */
data class DashboardState(
    val loaded: Boolean = false,
    val date: LocalDate,
    val preset: DashboardPresetUi = DashboardPresetUi.CALORIES_MACROS,
    val day: DiaryDay? = null,
    val targets: DayTargets? = null,
    val macros: MacroTargets? = null,
    val bars: List<DashboardBar> = emptyList(),
    val exerciseKcal: Double = 0.0,
    val streakDays: Int = 0,
    val latestWeightKg: Double? = null,
    val previousWeightKg: Double? = null,
    val netCarbsMode: Boolean = false,
    val settings: UserSettings = UserSettings.defaults(),
    val activeFast: FastingSession? = null,
) {
    val remainingKcal: Int get() = day?.remainingKcal ?: 0
    val consumedKcal: Int get() = day?.consumedKcal ?: 0
    val baseGoal: Int get() = targets?.caloriesKcal?.toInt() ?: 0
    val overBudget: Boolean get() = (day?.summary?.remainingKcal ?: 0.0) < 0.0
    val waterMl: Int get() = day?.waterMl ?: 0
    val waterGoalMl: Int get() = targets?.waterGoalMl ?: 2000

    /** Signed change against the previous weigh-in, or null with fewer than two. */
    val weightDeltaKg: Double?
        get() {
            val latest = latestWeightKg ?: return null
            val previous = previousWeightKg ?: return null
            return latest - previous
        }
}

/**
 * The dashboard's state.
 *
 * Bars are built here rather than in the composable: "is sodium a ceiling or a
 * floor" is domain knowledge, and putting it in a testable place means the
 * Heart-Healthy preset cannot silently drift from the Carb-Conscious one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val diaryRepository: DiaryRepository,
    private val trackingRepository: TrackingRepository,
    private val goalsProvider: GoalsProvider,
    private val fastingRepository: FastingRepository,
    private val clock: AppClock,
) : ViewModel() {

    private val selectedDate = MutableStateFlow(clock.today())

    private val live: kotlinx.coroutines.flow.Flow<DashboardState> = selectedDate.flatMapLatest { date ->
        combine(
            diaryRepository.observeDay(
                date = date,
                targets = goalsProvider.targets(date),
                exerciseKcal = trackingRepository.observeExercise(date),
                waterMl = trackingRepository.observeWater(date),
            ),
            goalsProvider.targets(date),
            goalsProvider.settings,
            trackingRepository.observeAllWeights(),
            fastingRepository.active,
        ) { day, targets, settings, weights, activeFast ->
            val latest = weights.maxByOrNull { it.date }
            val previous = weights.filter { it.date != latest?.date }.maxByOrNull { it.date }
            DashboardState(
                loaded = true,
                date = date,
                preset = DashboardPresetUi.of(settings.dashboardPreset),
                day = day,
                targets = targets,
                macros = targets.macroTargets,
                bars = buildBars(day, targets, settings.dashboardPreset),
                exerciseKcal = day.exerciseKcal,
                latestWeightKg = latest?.weightKg,
                previousWeightKg = previous?.weightKg,
                netCarbsMode = settings.netCarbsMode,
                settings = settings,
                activeFast = activeFast,
            )
        }
    }

    val state: StateFlow<DashboardState> = combine(
        live,
        selectedDate,
        trackingRepository.currentStreakFlow(clock.today()),
    ) { base, date, streak ->
        base.copy(date = date, streakDays = streak)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DashboardState(date = clock.today()),
    )

    fun setPreset(preset: DashboardPresetUi) {
        viewModelScope.launch { goalsProvider.saveDashboardPreset(preset.preset) }
    }

    fun addWater(amountMl: Int) {
        viewModelScope.launch { trackingRepository.addWater(selectedDate.value, amountMl) }
    }

    fun undoWater() {
        viewModelScope.launch { trackingRepository.undoLastWater(selectedDate.value) }
    }

    fun setWaterGoal(ml: Int) {
        viewModelScope.launch { goalsProvider.saveWaterGoal(ml) }
    }

    fun logWeight(weightKg: Double, bodyFatPercent: Double? = null) {
        viewModelScope.launch { trackingRepository.logWeight(selectedDate.value, weightKg, bodyFatPercent) }
    }

    fun setDate(date: LocalDate) {
        selectedDate.value = date
    }

    private fun buildBars(
        day: DiaryDay?,
        targets: DayTargets,
        preset: DashboardPreset,
    ): List<DashboardBar> {
        val food: Nutrients = day?.nutrients ?: Nutrients.EMPTY
        val macro = targets.macroTargets
        return when (preset) {
            DashboardPreset.CALORIES_MACROS -> listOf(
                DashboardBar("Protein", food.proteinG, macro.proteinG, "g"),
                DashboardBar(
                    if (targets.netCarbsMode) "Net carbs" else "Carbs",
                    if (targets.netCarbsMode) food.netCarbsG else food.carbsG,
                    macro.carbsG,
                    "g",
                ),
                DashboardBar("Fat", food.fatG, macro.fatG, "g"),
                DashboardBar("Fiber", food.fiberG, 28.0, "g"),
            )
            DashboardPreset.HEART_HEALTHY -> listOf(
                DashboardBar("Sodium", food.sodiumMg, 2300.0, "mg", isLimit = true),
                DashboardBar("Saturated fat", food.saturatedFatG, 20.0, "g", isLimit = true),
                DashboardBar("Fiber", food.fiberG, 28.0, "g"),
                DashboardBar("Potassium", food.potassiumMg, 3500.0, "mg"),
                DashboardBar("Cholesterol", food.cholesterolMg, 300.0, "mg", isLimit = true),
            )
            DashboardPreset.CARB_CONSCIOUS -> listOf(
                DashboardBar("Net carbs", food.netCarbsG, macro.carbsG, "g"),
                DashboardBar("Total carbs", food.carbsG, macro.carbsG, "g"),
                DashboardBar("Fiber", food.fiberG, 28.0, "g"),
                DashboardBar("Sugar", food.sugarG, 50.0, "g", isLimit = true),
                DashboardBar("Protein", food.proteinG, macro.proteinG, "g"),
            )
            DashboardPreset.CUSTOM -> listOf(
                DashboardBar("Protein", food.proteinG, macro.proteinG, "g"),
                DashboardBar("Carbs", food.carbsG, macro.carbsG, "g"),
                DashboardBar("Fat", food.fatG, macro.fatG, "g"),
                DashboardBar("Sugar", food.sugarG, 50.0, "g", isLimit = true),
                DashboardBar("Sodium", food.sodiumMg, 2300.0, "mg", isLimit = true),
                DashboardBar("Fiber", food.fiberG, 28.0, "g"),
            )
        }
    }
}
