package com.voidstack.fitness.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.database.mapper.DiaryEntryModel
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.domain.ai.AiCoachContext
import com.voidstack.fitness.domain.ai.AiErrorKind
import com.voidstack.fitness.domain.ai.AiMessage
import com.voidstack.fitness.domain.ai.AiResult
import com.voidstack.fitness.domain.ai.AiRole
import com.voidstack.fitness.domain.analytics.AnalyzedEntry
import com.voidstack.fitness.domain.analytics.RuleBasedCoach
import com.voidstack.fitness.domain.calc.FastingSession
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.goals.GoalsProvider
import com.voidstack.fitness.tracking.TrackingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import javax.inject.Inject
import kotlin.math.abs

/** One turn in the coach conversation. */
data class CoachTurn(
    val fromUser: Boolean,
    val text: String,
    /** True when the reply is the deterministic fallback, not the model's words. */
    val offline: Boolean = false,
)

/** Coach chat state. */
data class CoachState(
    val loaded: Boolean = false,
    /** True when AI is enabled and configured, so the chat input is live. */
    val aiAvailable: Boolean = false,
    val contextJson: String = "",
    val digestText: String = "",
    val insights: List<String> = emptyList(),
    val turns: List<CoachTurn> = emptyList(),
    val input: String = "",
    val sending: Boolean = false,
    val error: String? = null,
) {
    val canSend: Boolean get() = aiAvailable && input.isNotBlank() && !sending
}

/**
 * The AI coach.
 *
 * Two design decisions worth stating:
 *
 *  1. The deterministic digest is built *before* any AI call and always rendered
 *     at the top. If the provider fails, the user still sees their numbers and the
 *     rule-based insights — the chat degrades to an empty transcript with a
 *     notice, not to a broken screen.
 *  2. The context sent to the model is built by [AiCoachContext], which only ever
 *     sees numbers and food names. No profile rows, no identifiers, no keys.
 */
@HiltViewModel
class CoachViewModel @Inject constructor(
    private val library: CoachLibrary,
    private val service: AiService,
) : ViewModel() {

    private val _state = MutableStateFlow(CoachState())
    val state: StateFlow<CoachState> = _state.asStateFlow()

    private val history = mutableListOf<AiMessage>()

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val input = runCatching { library.buildInput() }.getOrNull()
        if (input == null) {
            _state.update { it.copy(loaded = true, error = "Could not read your logs.") }
            return
        }
        val contextJson = runCatching { AiCoachContext.buildJson(input) }.getOrDefault("{}")
        val digestText = runCatching { AiCoachContext.summarize(input) }.getOrDefault("")
        val insights = runCatching {
            RuleBasedCoach.insights(
                com.voidstack.fitness.domain.analytics.WeeklyDigestBuilder.build(
                    entries = input.entries,
                    windowDays = input.windowDays,
                    dailyCalorieTarget = input.dailyCalorieTarget,
                    weightChangeKg = null,
                    trendWeightChangeKg = null,
                    fastingSessionsCount = input.fastingDays,
                    streakDays = input.streakDays,
                ),
                input.dailyProteinTarget,
            )
        }.getOrDefault(emptyList()).map { it.title + " — " + it.body }

        val available = runCatching { library.aiReady() }.getOrDefault(false)
        _state.update {
            it.copy(
                loaded = true,
                aiAvailable = available,
                contextJson = contextJson,
                digestText = digestText,
                insights = insights,
            )
        }
    }

    fun setInput(text: String) = _state.update { it.copy(input = text, error = null) }

    fun send() {
        val current = _state.value
        if (!current.canSend) return
        val question = current.input.trim()
        if (question.isEmpty()) return
        _state.update {
            it.copy(
                input = "",
                sending = true,
                error = null,
                turns = it.turns + CoachTurn(fromUser = true, text = question),
            )
        }
        viewModelScope.launch {
            val result = runCatching {
                service.coachReply(
                    contextJson = current.contextJson,
                    history = history.toList(),
                    question = question,
                )
            }.getOrElse { AiResult.Failure(AiErrorKind.OFFLINE) }

            when (result) {
                is AiResult.Success -> {
                    history += AiMessage(AiRole.USER, question)
                    history += AiMessage(AiRole.ASSISTANT, result.text)
                    // A runaway conversation would eventually blow the context
                    // window (and the bill). The last six turns are plenty of
                    // continuity for a nutrition chat.
                    trimHistory()
                    _state.update {
                        it.copy(
                            sending = false,
                            turns = it.turns + CoachTurn(fromUser = false, text = result.text),
                        )
                    }
                }
                is AiResult.Failure -> {
                    _state.update {
                        it.copy(
                            sending = false,
                            error = result.userMessage,
                            turns = it.turns + CoachTurn(
                                fromUser = false,
                                text = offlineReply(question),
                                offline = true,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun reset() {
        history.clear()
        _state.update { it.copy(turns = emptyList(), input = "", error = null) }
    }

    private fun trimHistory() {
        while (history.size > MAX_HISTORY_MESSAGES) {
            history.removeAt(0)
        }
    }

    /** A deterministic answer when the provider is unavailable. */
    private fun offlineReply(question: String): String = buildString {
        append("I could not reach the AI service, so here is what your logs say instead.\n\n")
        append(_state.value.digestText)
        val related = _state.value.insights.firstOrNull()
        if (related != null) {
            append("\n\nHeadline: ")
            append(related)
        }
        if (question.isNotBlank()) {
            append("\n\nFor a specific question, check the numbers above — or retry when you are online.")
        }
    }

    private companion object {
        const val MAX_HISTORY_MESSAGES = 12
    }
}

/**
 * Assembles the 14-day snapshot the coach reads.
 *
 * Kept separate from the ViewModel so tests can build the exact payload without a
 * Compose host or a database. Every source here is a read-only snapshot of data
 * the Progress tab already computes.
 */
class CoachLibrary(
    private val diaryRepository: DiaryRepository,
    private val trackingRepository: TrackingRepository,
    private val goalsProvider: GoalsProvider,
    private val fastingRepository: com.voidstack.fitness.fasting.FastingRepository,
    private val settingsRepository: com.voidstack.fitness.data.UserSettingsRepository,
    private val aiSettings: AiSettingsRepository,
    private val clock: AppClock,
) {

    /** True when the text path is configured right now. */
    suspend fun aiReady(): Boolean = runCatching { aiSettings.textAvailable() }.getOrDefault(false)

    suspend fun buildInput(windowDays: Int = 14): AiCoachContext.Input {
        val today = clock.today()
        val from = today.minus(windowDays - 1, DateTimeUnit.DAY)
        val entries = runCatching { diaryRepository.entriesBetween(from, today) }
            .getOrDefault(emptyList())
        val targets = runCatching { goalsProvider.targetsNow(today) }.getOrNull()
        val settings = runCatching { settingsRepository.current() }.getOrNull()
            ?: UserSettings.defaults()
        val weights = runCatching { trackingRepository.observeAllWeights().first() }
            .getOrDefault(emptyList())
            .filter { it.date in from..today }
            .sortedBy { it.date }
            .map { it.date to it.weightKg }
        val fasting = runCatching { fastingRepository.history.first() }
            .getOrDefault(emptyList())
        val fastingDays = countFastingDays(fasting, from, today)

        val analyzed = entries.map {
            AnalyzedEntry(
                foodName = it.foodName,
                meal = it.meal,
                grams = it.grams,
                nutrients = it.nutrients,
                epochDay = it.date.toEpochDays().toLong(),
            )
        }
        val calorieTarget = targets?.caloriesKcal ?: 0.0
        return AiCoachContext.Input(
            today = today,
            windowDays = windowDays,
            entries = analyzed,
            dailyCalorieTarget = calorieTarget,
            dailyProteinTarget = targets?.proteinG ?: 0.0,
            dailyCarbTarget = targets?.carbsG ?: 0.0,
            dailyFatTarget = targets?.fatG ?: 0.0,
            weighIns = weights,
            streakDays = streak(entries),
            fastingDays = fastingDays,
            adherenceRate = adherence(entries, calorieTarget),
        )
    }

    private fun streak(entries: List<DiaryEntryModel>): Int {
        val days = entries.map { it.date }.toSet()
        var day = clock.today()
        if (day !in days) day = day.minus(1, DateTimeUnit.DAY)
        var count = 0
        while (day in days && count < 3_650) {
            count++
            day = day.minus(1, DateTimeUnit.DAY)
        }
        return count
    }

    private fun adherence(entries: List<DiaryEntryModel>, target: Double): Double {
        if (target <= 0.0) return 0.0
        val byDay = entries.groupBy { it.date }
        if (byDay.isEmpty()) return 0.0
        val onTarget = byDay.values.count { day ->
            val kcal = day.fold(0.0) { acc, entry -> acc + entry.nutrients.caloriesKcal }
            abs(kcal - target) / target <= 0.10
        }
        return onTarget.toDouble() / byDay.size
    }

    private fun countFastingDays(
        sessions: List<FastingSession>,
        from: LocalDate,
        to: LocalDate,
    ): Int = sessions.count { session ->
        val date = session.startTime.toLocalDateTime(clock.zone()).date
        date in from..to
    }
}
