package com.voidstack.fitness.progress

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.database.mapper.WeightLogModel
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.goals.GoalsProvider
import com.voidstack.fitness.tracking.TrackingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import javax.inject.Inject

/** One day in the 30-day calorie sparkline. */
data class CalorieDay(
    val date: LocalDate,
    val consumedKcal: Double,
    val targetKcal: Double,
) {
    val fraction: Double
        get() = if (targetKcal <= 0.0) 0.0 else (consumedKcal / targetKcal).coerceIn(0.0, 1.5)
    val logged: Boolean get() = consumedKcal > 0.0
    val onTarget: Boolean
        get() = targetKcal > 0.0 && kotlin.math.abs(consumedKcal - targetKcal) / targetKcal <= 0.1
}

/** Progress tab state. */
data class ProgressState(
    val loaded: Boolean = false,
    val days: List<CalorieDay> = emptyList(),
    val weights: List<WeightLogModel> = emptyList(),
    val streakDays: Int = 0,
    val today: LocalDate,
) {
    val loggedDays: Int get() = days.count { it.logged }
    val onTargetDays: Int get() = days.count { it.onTarget }
    val adherencePct: Double
        get() = if (loggedDays == 0) 0.0 else onTargetDays.toDouble() / loggedDays * 100.0
    val averageKcal: Double
        get() = days.filter { it.logged }.map { it.consumedKcal }.takeIf { it.isNotEmpty() }
            ?.average() ?: 0.0
    val firstWeightKg: Double? get() = weights.firstOrNull()?.weightKg
    val latestWeightKg: Double? get() = weights.lastOrNull()?.weightKg
    val weightChangeKg: Double?
        get() {
            val first = firstWeightKg ?: return null
            val last = latestWeightKg ?: return null
            return last - first
        }
    val weeklyAverageKcal: Double
        get() = days.takeLast(7).filter { it.logged }.map { it.consumedKcal }
            .takeIf { it.isNotEmpty() }?.average() ?: 0.0
}

/**
 * Progress: thirty days of adherence plus the weigh-in series.
 *
 * Everything here is derived from data the diary already stores — no separate
 * "insights" table, no analytics pipeline. Calories per day are summed from
 * snapshotted entry nutrients, which means the numbers cannot drift if a food's
 * definition is later corrected upstream.
 */
@HiltViewModel
class ProgressViewModel @Inject constructor(
    private val diaryRepository: DiaryRepository,
    private val trackingRepository: TrackingRepository,
    private val goalsProvider: GoalsProvider,
    private val clock: AppClock,
) : ViewModel() {

    /** Bumped by [refresh] so the one-shot diary read can be re-run on demand. */
    private val revision = MutableStateFlow(0)

    private val windowDays = 30

    val state: StateFlow<ProgressState> = combine(
        revision,
        trackingRepository.observeAllWeights(),
        trackingRepository.currentStreakFlow(clock.today()),
    ) { _, weights, streak ->
        val today = clock.today()
        val from = today.minus(windowDays - 1, DateTimeUnit.DAY)
        val entries = runCatching { diaryRepository.entriesBetween(from, today) }
            .getOrDefault(emptyList())
        val byDate = entries.groupBy { it.date }
        val targetsByDate = runCatching { goalsProvider.targetsRange(from, today) }
            .getOrDefault(emptyMap())
        val days = (0 until windowDays).map { offset ->
            val date = from.plus2(offset)
            CalorieDay(
                date = date,
                consumedKcal = byDate[date].orEmpty().sumOf { it.nutrients.caloriesKcal },
                targetKcal = targetsByDate[date]?.caloriesKcal ?: 0.0,
            )
        }
        ProgressState(
            loaded = true,
            days = days,
            weights = weights.sortedBy { it.date },
            streakDays = streak,
            today = today,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ProgressState(today = clock.today()),
    )

    fun refresh() = revision.update { it + 1 }
}

/** Local helper so the offset arithmetic stays readable. */
private fun LocalDate.plus2(days: Int): LocalDate =
    kotlinx.datetime.LocalDate.fromEpochDays(toEpochDays() + days)
