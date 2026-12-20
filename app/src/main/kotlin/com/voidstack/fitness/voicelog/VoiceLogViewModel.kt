package com.voidstack.fitness.voicelog

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.ai.AiDiaryWriter
import com.voidstack.fitness.ai.AiService
import com.voidstack.fitness.ai.AiSettingsRepository
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.data.search.FoodSearchRepository
import com.voidstack.fitness.database.mapper.FoodModel
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.diary.timestampFor
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.domain.calc.UnitConverter
import com.voidstack.fitness.domain.parse.ParsedFoodMention
import com.voidstack.fitness.domain.parse.VoiceFoodParser
import com.voidstack.fitness.quickadd.hourOfDay
import com.voidstack.fitness.quickadd.minuteOfHour
import com.voidstack.fitness.ui.components.NumericInput
import com.voidstack.fitness.ui.components.toDecimalOrNull
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import javax.inject.Inject

/** A parsed mention paired with the best local match, if one was found. */
data class ResolvedMention(
    val mention: ParsedFoodMention,
    val candidates: List<FoodModel>,
    val selectedIndex: Int = 0,
    val include: Boolean = true,
    val grams: Double,
    /**
     * The raw text of the grams field. [grams] is the parsed value behind it;
     * keeping the draft separate is what lets the user backspace "200" to ""
     * without the field snapping back to the old number.
     */
    val gramsInput: String = NumericInput.format(grams, 1),
    /**
     * Nutrition the model estimated when no local food matched.
     *
     * Kept separate from [candidates] on purpose: a match is *data* from the food
     * table, an estimate is the model's opinion. The screen badges the latter so
     * the two can never be confused in review.
     */
    val estimate: Nutrients? = null,
) {
    val selected: FoodModel? get() = candidates.getOrNull(selectedIndex)
    val hasMatch: Boolean get() = candidates.isNotEmpty()

    /** True when this row will be saved from the model's estimate, not the DB. */
    val usingEstimate: Boolean get() = !hasMatch && estimate != null

    /** Nutrition for the chosen portion, from the match or the estimate. */
    val calories: Double
        get() = selected?.per100g?.forGrams(grams)?.caloriesKcal
            ?: estimate?.forGrams(grams)?.caloriesKcal
            ?: 0.0

    /** True when this row can be included in the save at all. */
    val saveable: Boolean get() = hasMatch || usingEstimate

    /** Null when the grams draft is usable; otherwise what to show under it. */
    val gramsError: String?
        get() {
            if (!saveable) return null
            if (gramsInput.isBlank()) return "Enter grams"
            val parsed = gramsInput.toDecimalOrNull() ?: return "Enter a number"
            return if (parsed in 1.0..100_000.0) null else "Enter at least 1 g"
        }
}

/** Voice/text quick-log state. */
data class VoiceLogState(
    val input: String = "",
    val listening: Boolean = false,
    val resolving: Boolean = false,
    val mentions: List<ResolvedMention> = emptyList(),
    val meal: String = "Breakfast",
    val date: LocalDate,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: String? = null,
    val microphoneAvailable: Boolean = true,
    /** True when optional AI is configured for text, so the hint line can say so. */
    val aiAvailable: Boolean = false,
    /** True when the last parse actually used the model rather than the parser. */
    val aiUsed: Boolean = false,
    /** A quiet one-liner about a fallback — never an error. */
    val notice: String? = null,
) {
    /** True when at least one included row can be logged and none is invalid. */
    val readyToSave: Boolean
        get() = mentions.any { it.include && it.saveable && it.gramsError == null } &&
            mentions.none { it.include && it.saveable && it.gramsError != null }

    val totalCalories: Double
        get() = mentions.filter { it.include && it.saveable }.sumOf { it.calories }
}

/**
 * Voice / text quick log.
 *
 * The pipeline is: speech-or-typing → [VoiceFoodParser] → local FTS4 search →
 * per-mention editable confirmation → diary. Nothing is logged until the user
 * confirms, because speech recognition mishears "two eggs" as "two legs" often
 * enough that auto-saving would be hostile.
 *
 * The parser and the search are both pure and injected, so this class is
 * testable end-to-end without a microphone or a network.
 */
@HiltViewModel
class VoiceLogViewModel @Inject constructor(
    private val searchRepository: FoodSearchRepository,
    private val diaryRepository: DiaryRepository,
    private val clock: AppClock,
    private val aiService: AiService,
    private val aiSettings: AiSettingsRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val dateArg: String = savedStateHandle["date"] ?: clock.today().toString()
    private val mealArg: String = savedStateHandle["meal"] ?: "Breakfast"

    private val _state = MutableStateFlow(
        VoiceLogState(
            date = runCatching { LocalDate.parse(dateArg) }.getOrDefault(clock.today()),
            meal = mealArg,
        ),
    )
    val state: StateFlow<VoiceLogState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val available = runCatching { aiSettings.textAvailable() }.getOrDefault(false)
            _state.update { it.copy(aiAvailable = available) }
        }
    }

    fun setInput(text: String) {
        _state.update { it.copy(input = text, error = null) }
    }

    fun setListening(listening: Boolean) = _state.update { it.copy(listening = listening) }

    fun setMeal(meal: String) = _state.update { it.copy(meal = meal) }

    fun setMicrophoneAvailable(available: Boolean) =
        _state.update { it.copy(microphoneAvailable = available) }

    /** Recovery hint when the user declines the microphone permission. */
    fun setPermissionDenied() = _state.update {
        it.copy(
            error = "Microphone permission is needed for voice entry. Type instead.",
        )
    }

    /**
     * Parses the current input.
     *
     * Tries the optional AI path first; on any failure (off, timeout, unreadable
     * answer) it falls back to [VoiceFoodParser] — which is the exact Phase 3
     * behaviour, byte for byte. The two paths converge on [ResolvedMention], so
     * the screen has one renderer and the offline path cannot bit-rot.
     */
    fun parse() {
        val text = _state.value.input
        if (text.isBlank()) {
            _state.update { it.copy(mentions = emptyList()) }
            return
        }
        _state.update { it.copy(resolving = true, error = null, notice = null) }
        viewModelScope.launch {
            val result = runCatching { aiService.analyzeText(text) }
                .getOrElse { AiService.FoodLogResult.Fallback(VoiceFoodParser.parse(text), null) }

            when (result) {
                is AiService.FoodLogResult.Ai -> {
                    val resolved = result.analysis.items.map { item ->
                        ResolvedMention(
                            mention = ParsedFoodMention(
                                rawText = item.draft.query,
                                query = item.draft.query,
                                quantity = item.grams,
                                unit = null,
                                mealHint = item.draft.mealHint,
                                startIndex = 0,
                                endIndex = 0,
                                grams = item.grams,
                            ),
                            candidates = item.candidates,
                            selectedIndex = item.selectedIndex,
                            grams = item.grams,
                            gramsInput = NumericInput.format(item.grams, 1),
                            estimate = item.estimate,
                        )
                    }
                    _state.update {
                        it.copy(
                            mentions = resolved,
                            resolving = false,
                            aiUsed = resolved.isNotEmpty(),
                            notice = result.analysis.notice,
                            error = if (resolved.isEmpty()) "Nothing recognisable in that" else null,
                        )
                    }
                }
                is AiService.FoodLogResult.Fallback -> {
                    if (result.mentions.isEmpty()) {
                        _state.update {
                            it.copy(
                                mentions = emptyList(),
                                resolving = false,
                                aiUsed = false,
                                notice = null,
                                error = "Nothing recognisable in that",
                            )
                        }
                        return@launch
                    }
                    val resolved = resolveDeterministically(result.mentions)
                    _state.update {
                        it.copy(
                            mentions = resolved,
                            resolving = false,
                            aiUsed = false,
                            notice = result.notice,
                        )
                    }
                }
            }
        }
    }

    /** The deterministic match pipeline, unchanged from Phase 3. */
    private suspend fun resolveDeterministically(
        mentions: List<ParsedFoodMention>,
    ): List<ResolvedMention> = mentions.map { mention ->
        val hits = runCatching {
            searchRepository.searchLocal(mention.query, limit = 5)
        }.getOrDefault(emptyList()).map { it.food }

        val best = hits.firstOrNull()
        val grams = mention.grams
            ?: best?.let { food ->
                val unit = mention.unit
                if (unit != null) {
                    // Resolve through the food's own serving metadata so
                    // "2 slices" uses that bread's slice weight.
                    UnitConverter.toGrams(
                        amount = mention.quantity ?: 1.0,
                        unit = unit,
                        serving = food.servingInfo,
                    ).grams.takeIf { g -> g.isFinite() && g > 0.0 }
                        ?: food.servingGrams * (mention.quantity ?: 1.0)
                } else {
                    food.servingGrams * (mention.quantity ?: 1.0)
                }
            }
            ?: (mention.quantity ?: 1.0) * 100.0

        ResolvedMention(
            mention = mention,
            candidates = hits,
            grams = grams.coerceAtLeast(1.0),
            gramsInput = NumericInput.format(grams.coerceAtLeast(1.0), 1),
        )
    }

    fun toggleInclude(index: Int) = updateMention(index) { it.copy(include = !it.include) }

    fun selectCandidate(index: Int, candidateIndex: Int) = updateMention(index) { mention ->
        val food = mention.candidates.getOrNull(candidateIndex) ?: return@updateMention mention
        // Re-derive the weight for the newly chosen food: 100 g of one brand
        // is not 100 g of another when the unit is "2 slices".
        val grams = mention.mention.unit?.let { unit ->
            UnitConverter.toGrams(
                amount = mention.mention.quantity ?: 1.0,
                unit = unit,
                serving = food.servingInfo,
            ).grams.takeIf { g -> g.isFinite() && g > 0.0 }
                ?: food.servingGrams * (mention.mention.quantity ?: 1.0)
        } ?: (food.servingGrams * (mention.mention.quantity ?: 1.0))
        mention.copy(
            selectedIndex = candidateIndex,
            grams = grams,
            gramsInput = NumericInput.format(grams, 1),
        )
    }

    /** Raw grams-field input: keeps the draft and parses it without clamping. */
    fun setGramsInput(index: Int, raw: String) = updateMention(index) { mention ->
        val filtered = NumericInput.filterDecimal(raw, maxIntegerDigits = 6, maxDecimals = 1)
        mention.copy(
            gramsInput = filtered,
            grams = filtered.toDecimalOrNull() ?: 0.0,
        )
    }

    fun setGrams(index: Int, grams: Double) = updateMention(index) {
        it.copy(grams = grams, gramsInput = NumericInput.format(grams, 1))
    }

    private fun updateMention(index: Int, transform: (ResolvedMention) -> ResolvedMention) {
        _state.update { current ->
            current.copy(
                mentions = current.mentions.mapIndexed { i, mention ->
                    if (i == index) transform(mention) else mention
                },
            )
        }
    }

    /** Persists every included mention that resolved to a food or an estimate. */
    fun log() {
        val current = _state.value
        if (!current.readyToSave || current.saving) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            runCatching {
                val timestamp = timestampFor(
                    date = current.date,
                    hour = clock.hourOfDay(),
                    minute = clock.minuteOfHour(),
                    zone = clock.zone(),
                )
                current.mentions.filter { it.include && it.saveable }.forEach { resolved ->
                    AiDiaryWriter.log(
                        diaryRepository = diaryRepository,
                        item = resolved.toReviewItem(),
                        date = current.date,
                        meal = current.meal,
                        timestamp = timestamp,
                    )
                }
            }.onSuccess {
                _state.update { it.copy(saving = false, saved = true) }
            }.onFailure { error ->
                _state.update {
                    it.copy(saving = false, error = error.message ?: "Could not log")
                }
            }
        }
    }
}

/**
 * Adapts a resolved voice mention to the shared review-item shape.
 *
 * This is what lets one writer ([AiDiaryWriter]) serve the voice, photo and text
 * flows: the three inputs differ, the write does not.
 */
internal fun ResolvedMention.toReviewItem(): com.voidstack.fitness.ai.AiReviewItem =
    com.voidstack.fitness.ai.AiReviewItem(
        draft = com.voidstack.fitness.domain.ai.AiFoodDraft(
            query = mention.query,
            grams = grams,
            mealHint = mention.mealHint,
        ),
        candidates = candidates,
        selectedIndex = selectedIndex,
        include = include,
        grams = grams,
        estimate = estimate,
    )
