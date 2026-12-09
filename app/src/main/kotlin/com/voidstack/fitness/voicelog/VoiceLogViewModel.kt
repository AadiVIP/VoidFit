package com.voidstack.fitness.voicelog

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.data.search.FoodSearchRepository
import com.voidstack.fitness.database.mapper.FoodModel
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.diary.model.Portion
import com.voidstack.fitness.diary.timestampFor
import com.voidstack.fitness.domain.calc.FoodUnit
import com.voidstack.fitness.domain.calc.UnitConverter
import com.voidstack.fitness.domain.parse.ParsedFoodMention
import com.voidstack.fitness.domain.parse.VoiceFoodParser
import com.voidstack.fitness.quickadd.hourOfDay
import com.voidstack.fitness.quickadd.minuteOfHour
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
) {
    val selected: FoodModel? get() = candidates.getOrNull(selectedIndex)
    val hasMatch: Boolean get() = candidates.isNotEmpty()

    /** Nutrition for the chosen portion. */
    val calories: Double
        get() = selected?.per100g?.forGrams(grams)?.caloriesKcal ?: 0.0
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
) {
    val readyToSave: Boolean
        get() = mentions.any { it.include && it.hasMatch }

    val totalCalories: Double
        get() = mentions.filter { it.include && it.hasMatch }.sumOf { it.calories }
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
     * Parses the current input and resolves each mention against the offline
     * index. Runs automatically on every accepted utterance.
     */
    fun parse() {
        val text = _state.value.input
        if (text.isBlank()) {
            _state.update { it.copy(mentions = emptyList()) }
            return
        }
        val mentions = VoiceFoodParser.parse(text)
        if (mentions.isEmpty()) {
            _state.update {
                it.copy(mentions = emptyList(), error = "Nothing recognisable in that")
            }
            return
        }
        _state.update { it.copy(resolving = true, error = null) }
        viewModelScope.launch {
            val resolved = mentions.map { mention ->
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
                )
            }
            _state.update { it.copy(mentions = resolved, resolving = false) }
        }
    }

    fun toggleInclude(index: Int) = updateMention(index) { it.copy(include = !it.include) }

    fun selectCandidate(index: Int, candidateIndex: Int) = updateMention(index) { mention ->
        val food = mention.candidates.getOrNull(candidateIndex) ?: return@updateMention mention
        mention.copy(
            selectedIndex = candidateIndex,
            // Re-derive the weight for the newly chosen food: 100 g of one brand
            // is not 100 g of another when the unit is "2 slices".
            grams = mention.mention.unit?.let { unit ->
                UnitConverter.toGrams(
                    amount = mention.mention.quantity ?: 1.0,
                    unit = unit,
                    serving = food.servingInfo,
                ).grams.takeIf { g -> g.isFinite() && g > 0.0 }
                    ?: food.servingGrams * (mention.mention.quantity ?: 1.0)
            } ?: (food.servingGrams * (mention.mention.quantity ?: 1.0)),
        )
    }

    fun setGrams(index: Int, grams: Double) = updateMention(index) {
        it.copy(grams = grams.coerceAtLeast(1.0))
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

    /** Persists every included mention whose match has calories. */
    fun log() {
        val current = _state.value
        if (!current.readyToSave || current.saving) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            runCatching {
                current.mentions.filter { it.include && it.hasMatch }.forEach { resolved ->
                    val food = resolved.selected ?: return@forEach
                    val portion = Portion(
                        quantity = resolved.grams,
                        unit = FoodUnit.GRAM,
                        grams = resolved.grams,
                        servings = if (food.servingGrams > 0) resolved.grams / food.servingGrams else 1.0,
                        unitLabel = "g",
                    )
                    diaryRepository.logFood(
                        date = current.date,
                        meal = current.meal,
                        portion = portion,
                        food = food,
                        timestamp = timestampFor(
                            date = current.date,
                            hour = clock.hourOfDay(),
                            minute = clock.minuteOfHour(),
                            zone = clock.zone(),
                        ),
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
