package com.voidstack.fitness.progress

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.database.mapper.BodyMeasurementModel
import com.voidstack.fitness.database.mapper.DiaryEntryModel
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.database.mapper.WeightLogModel
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.fasting.FastingRepository
import com.voidstack.fitness.domain.analytics.AnalyzedEntry
import com.voidstack.fitness.domain.analytics.FoodAnalysis
import com.voidstack.fitness.domain.analytics.FoodAnalysisReport
import com.voidstack.fitness.domain.analytics.Insight
import com.voidstack.fitness.domain.analytics.RuleBasedCoach
import com.voidstack.fitness.domain.analytics.WeeklyDigest
import com.voidstack.fitness.domain.analytics.WeeklyDigestBuilder
import com.voidstack.fitness.domain.calc.AdaptiveTdee
import com.voidstack.fitness.domain.calc.AdaptiveTdeeResult
import com.voidstack.fitness.domain.calc.DailyObservation
import com.voidstack.fitness.domain.calc.FastingSession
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.minus
import javax.inject.Inject
import kotlin.math.abs

/** Chart range buttons. */
enum class ChartWindow(val label: String, val days: Int?) {
    SEVEN("7D", 7),
    THIRTY("30D", 30),
    NINETY("90D", 90),
    ALL("All", null),
}

/** One day in the 30-day calorie strip. */
data class CalorieDay(
    val date: LocalDate,
    val consumedKcal: Double,
    val targetKcal: Double,
) {
    val fraction: Double
        get() = if (targetKcal <= 0.0) 0.0 else (consumedKcal / targetKcal).coerceIn(0.0, 1.5)
    val logged: Boolean get() = consumedKcal > 0.0
    val onTarget: Boolean
        get() = targetKcal > 0.0 && abs(consumedKcal - targetKcal) / targetKcal <= 0.1
}

/** One plotted weigh-in plus its EWMA trend value. */
data class WeightPoint(
    val date: LocalDate,
    val rawKg: Double,
    val trendKg: Double,
)

/** A weekly or monthly summary card. */
data class DigestCard(
    val label: String,
    val digest: WeeklyDigest,
)

/** Progress tab state. */
data class ProgressState(
    val loaded: Boolean = false,
    val days: List<CalorieDay> = emptyList(),
    val weights: List<WeightLogModel> = emptyList(),
    val streakDays: Int = 0,
    val today: LocalDate,
    val chartWindow: ChartWindow = ChartWindow.THIRTY,
    val chartPoints: List<WeightPoint> = emptyList(),
    val targetWeightKg: Double? = null,
    val measurements: List<BodyMeasurementModel> = emptyList(),
    val analysisWindow: Int = 7,
    val analysis: FoodAnalysisReport? = null,
    val weeklyDigests: List<DigestCard> = emptyList(),
    val monthlyDigests: List<DigestCard> = emptyList(),
    val insights: List<Insight> = emptyList(),
    val tdee: AdaptiveTdeeResult? = null,
    val currentCaloriesTarget: Double = 0.0,
    val message: String? = null,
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

    val latest: BodyMeasurementModel? get() = measurements.maxByOrNull { it.date }

    /** Latest measured value for the shared body-measurement rows. */
    fun latestMeasurement(selector: (BodyMeasurementModel) -> Double?): BodyMeasurementModel? =
        measurements.lastOrNull { selector(it) != null }
}

/** A single input snapshot so window toggles do not re-read the database. */
private data class ProgressBase(
    val today: LocalDate,
    val weights: List<WeightLogModel>,
    val measurements: List<BodyMeasurementModel>,
    val settings: UserSettings,
    val entries: List<DiaryEntryModel>,
    val fasting: List<FastingSession>,
    val targetToday: Double,
    val proteinTarget: Double,
)

private data class ViewOptions(
    val chart: ChartWindow = ChartWindow.THIRTY,
    val analysisDays: Int = 7,
)

/**
 * Progress: weight trend, measurements, food rankings, digests, coach and the
 * adaptive-TDEE check-in.
 *
 * All analysis is derived from diary snapshots on demand. Nothing is persisted
 * as an "insight" row, so a corrected log immediately changes every number on
 * this screen with no cache invalidation to get wrong.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ProgressViewModel @Inject constructor(
    private val diaryRepository: DiaryRepository,
    private val trackingRepository: TrackingRepository,
    private val goalsProvider: GoalsProvider,
    private val fastingRepository: FastingRepository,
    private val clock: AppClock,
) : ViewModel() {

    private val revision = MutableStateFlow(0)
    private val options = MutableStateFlow(ViewOptions())
    private val messages = MutableStateFlow<String?>(null)

    private val base = combine(
        revision,
        trackingRepository.observeAllWeights(),
        trackingRepository.observeMeasurements(),
        goalsProvider.settings,
        fastingRepository.history,
    ) { _, weights, measurements, settings, fasting ->
        val today = clock.today()
        val from = today.minus(730, DateTimeUnit.DAY)
        val entries = runCatching { diaryRepository.entriesBetween(from, today) }
            .getOrDefault(emptyList())
        val targets = runCatching { goalsProvider.targetsNow(today) }.getOrNull()
        ProgressBase(
            today = today,
            weights = weights.sortedBy { it.date },
            measurements = measurements.sortedBy { it.date },
            settings = settings,
            entries = entries,
            fasting = fasting,
            targetToday = targets?.caloriesKcal ?: 0.0,
            proteinTarget = targets?.proteinG ?: 0.0,
        )
    }

    val state: StateFlow<ProgressState> = combine(base, options, messages) { snapshot, opts, message ->
        buildState(snapshot, opts).copy(message = message)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ProgressState(today = clock.today()),
    )


    private suspend fun buildState(base: ProgressBase, opts: ViewOptions): ProgressState {
        val today = base.today
        val byDate = base.entries.groupBy { it.date }
        val from30 = today.minus(29, DateTimeUnit.DAY)
        val targets = runCatching { goalsProvider.targetsRange(from30, today) }
            .getOrDefault(emptyMap())
        val days = (0 until 30).map { offset ->
            val date = LocalDate.fromEpochDays(from30.toEpochDays() + offset)
            CalorieDay(
                date = date,
                consumedKcal = byDate[date].orEmpty().sumOf { it.nutrients.caloriesKcal },
                targetKcal = targets[date]?.caloriesKcal ?: 0.0,
            )
        }

        val trendValues = AdaptiveTdee.ewmaWeights(base.weights.map { it.weightKg })
        val allPoints = base.weights.mapIndexed { index, weight ->
            WeightPoint(weight.date, weight.weightKg, trendValues[index])
        }
        val chartPoints = opts.chart.days?.let { span ->
            val cutoff = today.minus(span - 1, DateTimeUnit.DAY)
            allPoints.filter { it.date >= cutoff }
        } ?: allPoints

        val analyzed = base.entries.map { entry ->
            AnalyzedEntry(
                foodName = entry.foodName,
                meal = entry.meal,
                grams = entry.grams,
                nutrients = entry.nutrients,
                epochDay = entry.date.toEpochDays().toLong(),
            )
        }
        val analysisFrom = today.minus(opts.analysisDays - 1, DateTimeUnit.DAY).toEpochDays()
        val report = runCatching {
            FoodAnalysis.analyze(
                analyzed.filter { it.epochDay >= analysisFrom },
                opts.analysisDays,
            )
        }.getOrNull()

        val (weeklyDigests, monthlyDigests) = buildDigests(base, allPoints)
        val latestWeekly = weeklyDigests.firstOrNull()?.digest
        val insights = latestWeekly?.let {
            RuleBasedCoach.insights(it, base.proteinTarget)
        }.orEmpty()

        return ProgressState(
            loaded = true,
            days = days,
            weights = base.weights,
            streakDays = currentStreak(byDate.keys, today),
            today = today,
            chartWindow = opts.chart,
            chartPoints = chartPoints,
            targetWeightKg = base.settings.targetWeightKg,
            measurements = base.measurements,
            analysisWindow = opts.analysisDays,
            analysis = report,
            weeklyDigests = weeklyDigests,
            monthlyDigests = monthlyDigests,
            insights = insights,
            tdee = tdeeCheckIn(base, byDate),
            currentCaloriesTarget = base.targetToday,
        )
    }

    private fun buildDigests(
        base: ProgressBase,
        points: List<WeightPoint>,
    ): Pair<List<DigestCard>, List<DigestCard>> {
        if (base.entries.isEmpty()) return emptyList<DigestCard>() to emptyList()
        val firstEntry = base.entries.minOf { it.date }
        val start = maxOf(firstEntry, base.today.minus(364, DateTimeUnit.DAY))
        val weekly = mutableListOf<DigestCard>()
        val trendByDate = points.associate { it.date to it.trendKg }
        var cursor = start
        while (cursor <= base.today && weekly.size < 120) {
            val end = LocalDate.fromEpochDays(
                (cursor.toEpochDays() + 6).coerceAtMost(base.today.toEpochDays()),
            )
            val windowEntries = base.entries.filter { it.date in cursor..end }
            if (windowEntries.isNotEmpty()) {
                weekly += DigestCard(
                    "${cursor.short()} – ${end.short()}",
                    digestFor(base, windowEntries, cursor, end, 7, trendByDate),
                )
            }
            cursor = LocalDate.fromEpochDays(end.toEpochDays() + 1)
        }

        // Monthly summaries from the same entries, newest first.
        val monthly = base.entries.groupBy { it.date.year * 100 + it.date.monthNumber }
            .toSortedMap(reverseOrder())
            .map { (key, entries) ->
                val monthStart = LocalDate(key / 100, key % 100, 1)
                val monthEnd = LocalDate.fromEpochDays(
                    monthStart.plusMonths(1).toEpochDays() - 1,
                )
                DigestCard(
                    "${monthStart.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }} ${monthStart.year}",
                    digestFor(
                        base,
                        entries,
                        monthStart,
                        monthEnd,
                        entries.map { it.date }.distinct().size.coerceAtLeast(1),
                        trendByDate,
                    ),
                )
            }
        return weekly.reversed() to monthly
    }

    private fun digestFor(
        base: ProgressBase,
        entries: List<DiaryEntryModel>,
        start: LocalDate,
        end: LocalDate,
        windowDays: Int,
        trendByDate: Map<LocalDate, Double>,
    ): WeeklyDigest {
        val analyzed = entries.map {
            AnalyzedEntry(it.foodName, it.meal, it.grams, it.nutrients, it.date.toEpochDays().toLong())
        }
        val inRange = base.weights.filter { it.date in start..end }
        val rawChange = if (inRange.size >= 2) {
            inRange.last().weightKg - inRange.first().weightKg
        } else null
        val trendStart = trendByDate.entries.filter { it.key in start..end }.minByOrNull { it.key }
        val trendEnd = trendByDate.entries.filter { it.key in start..end }.maxByOrNull { it.key }
        val trendChange = if (trendStart != null && trendEnd != null) {
            trendEnd.value - trendStart.value
        } else null
        val fasts = base.fasting.count { session ->
            val date = session.startTime.toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault()).date
            date in start..end
        }
        return WeeklyDigestBuilder.build(
            entries = analyzed,
            windowDays = windowDays,
            dailyCalorieTarget = base.targetToday,
            weightChangeKg = rawChange,
            trendWeightChangeKg = trendChange,
            fastingSessionsCount = fasts,
            streakDays = currentStreak(entries.map { it.date }.toSet(), base.today),
        )
    }

    private fun tdeeCheckIn(
        base: ProgressBase,
        byDate: Map<LocalDate, List<DiaryEntryModel>>,
    ): AdaptiveTdeeResult {
        val end = base.today
        val start = end.minus(27, DateTimeUnit.DAY)
        val weightByDate = base.weights.associate { it.date to it.weightKg }
        val observations = (0 until 28).map { offset ->
            val date = LocalDate.fromEpochDays(start.toEpochDays() + offset)
            val kcal = byDate[date].orEmpty().sumOf { it.nutrients.caloriesKcal }
            DailyObservation(
                date = date,
                weightKg = weightByDate[date],
                caloriesKcal = kcal.takeIf { it > 0.0 },
                hadCompleteLogging = kcal > 0.0,
            )
        }
        return AdaptiveTdee.checkIn(
            observations = observations,
            windowDays = 28,
            currentTargetKcal = base.targetToday.takeIf { it > 0.0 },
        )
    }

    fun setChartWindow(window: ChartWindow) = options.update { it.copy(chart = window) }

    fun setAnalysisWindow(days: Int) =
        options.update { it.copy(analysisDays = if (days == 30) 30 else 7) }

    /** Applies the TDEE suggestion to the profile's calorie goal. */
    fun applyTdee() {
        val result = state.value.tdee ?: return
        val target = result.suggestedTargetKcal ?: result.observedTdeeKcal ?: return
        viewModelScope.launch {
            val ok = goalsProvider.saveCalorieGoal(target)
            messages.value = if (ok) "Calorie goal updated to ${target.toInt()} kcal" else "Could not update the goal"
        }
    }

    fun consumeMessage() = messages.update { null }

    fun refresh() = revision.update { it + 1 }

    private fun currentStreak(loggedDates: Set<LocalDate>, today: LocalDate): Int {
        var day = today
        if (day !in loggedDates) day = day.minus(1, DateTimeUnit.DAY)
        var streak = 0
        while (day in loggedDates && streak < 3_650) {
            streak++
            day = day.minus(1, DateTimeUnit.DAY)
        }
        return streak
    }
}

/** Local helper so the offset arithmetic stays readable. */
private fun LocalDate.plus2(days: Int): LocalDate =
    LocalDate.fromEpochDays(toEpochDays() + days)

private fun LocalDate.short(): String =
    "${month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }} ${dayOfMonth}"

private fun LocalDate.plusMonths(months: Int): LocalDate {
    val total = year * 12 + (monthNumber - 1) + months
    return LocalDate(total / 12, total % 12 + 1, 1)
}
