package com.voidstack.fitness.ai

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.diary.timestampFor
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
import kotlinx.datetime.toLocalDateTime
import javax.inject.Inject

/** Which AI surface the review sheet is standing in for. */
enum class AiCaptureSource { TEXT, PHOTO }

/** State for the meal photo / AI text review flow. */
data class AiCaptureState(
    val available: Boolean = false,
    val busy: Boolean = false,
    val items: List<AiReviewItem> = emptyList(),
    val meal: String = "Breakfast",
    val notice: String? = null,
    val usedFallback: Boolean = false,
    val error: String? = null,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val source: AiCaptureSource = AiCaptureSource.PHOTO,
    val date: LocalDate,
) {
    val readyToSave: Boolean
        get() = items.any { it.include && (it.hasMatch || it.usingEstimate) && it.gramsError == null } &&
            items.none { it.include && (it.hasMatch || it.usingEstimate) && it.gramsError != null }

    val totalCalories: Double
        get() = items.filter { it.include && (it.hasMatch || it.usingEstimate) }
            .sumOf { it.calories }
}

/**
 * Drives the AI photo review and its text sibling.
 *
 * The photo path has one extra responsibility the text path does not: proving the
 * user *meant* to send an image. [analyzeBitmap] is only called from the camera
 * preview after a capture, and the encoded JPEG is kept in memory only for the
 * duration of the request — never written to disk, never in the backup, never
 * logged.
 */
@HiltViewModel
class AiCaptureViewModel @Inject constructor(
    private val service: AiService,
    private val settingsRepository: AiSettingsRepository,
    private val diaryRepository: DiaryRepository,
    private val clock: AppClock,
) : ViewModel() {

    private val _state = MutableStateFlow(
        AiCaptureState(
            date = clock.today(),
            meal = defaultMealForHour(clock),
        ),
    )
    val state: StateFlow<AiCaptureState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val vision = runCatching { settingsRepository.visionAvailable() }.getOrDefault(false)
            _state.update { it.copy(available = vision) }
        }
    }

    fun setMeal(meal: String) = _state.update { it.copy(meal = meal) }

    fun setDate(date: LocalDate) = _state.update { it.copy(date = date) }

    fun toggleItem(index: Int) = updateItem(index) { it.copy(include = !it.include) }

    fun selectCandidate(index: Int, candidateIndex: Int) = updateItem(index) { item ->
        val food = item.candidates.getOrNull(candidateIndex) ?: return@updateItem item
        item.copy(
            selectedIndex = candidateIndex,
            // Re-derive grams by serving ratio so switching brands does not turn
            // "one slice" into 100 g of a denser bread.
            grams = item.grams,
        )
    }

    /** Raw grams-field input: keeps the draft and parses it without clamping. */
    fun setGramsInput(index: Int, raw: String) = updateItem(index) { item ->
        val filtered = NumericInput.filterDecimal(raw, maxIntegerDigits = 6, maxDecimals = 1)
        item.copy(
            gramsInput = filtered,
            grams = filtered.toDecimalOrNull() ?: 0.0,
        )
    }

    /** Slider / preset path — updates both the number and its draft text. */
    fun setGrams(index: Int, grams: Double) = updateItem(index) {
        it.copy(grams = grams, gramsInput = NumericInput.format(grams, 1))
    }

    /** Encodes and sends a captured photo. */
    fun analyzeBitmap(bitmap: Bitmap, rotationDegrees: Int = 0) {
        if (_state.value.busy) return
        val base64 = ImageEncoder.base64FromBitmap(bitmap, rotationDegrees)
        if (base64 == null) {
            _state.update { it.copy(error = "Could not prepare that photo. Try again.") }
            return
        }
        analyzeBase64(base64, AiCaptureSource.PHOTO)
    }

    /** Sends an already-encoded JPEG (the picker path). */
    fun analyzeBase64(base64: String, source: AiCaptureSource) {
        if (_state.value.busy) return
        _state.update {
            it.copy(busy = true, error = null, items = emptyList(), notice = null, source = source)
        }
        viewModelScope.launch {
            val analysis = runCatching { service.analyzePhoto(base64) }.getOrNull()
            if (analysis == null) {
                _state.update {
                    it.copy(
                        busy = false,
                        available = false,
                        error = "Meal photo scan needs vision AI. Configure a vision model to use it.",
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(
                    busy = false,
                    items = analysis.items,
                    notice = analysis.notice,
                    usedFallback = analysis.usedFallback,
                    error = if (analysis.items.isEmpty()) {
                        "No food was recognised in that photo. Try a clearer shot."
                    } else {
                        null
                    },
                )
            }
        }
    }

    /** Writes the confirmed rows. Mirrors [DiaryRepository.logFood]'s contract. */
    fun confirm() {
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
                current.items
                    .filter { it.include && (it.hasMatch || it.usingEstimate) }
                    .forEach { item -> logItem(item, current.date, current.meal, timestamp) }
            }.onSuccess {
                _state.update { it.copy(saving = false, saved = true) }
            }.onFailure { error ->
                _state.update {
                    it.copy(saving = false, error = error.message ?: "Could not log those items")
                }
            }
        }
    }

    private suspend fun logItem(
        item: AiReviewItem,
        date: LocalDate,
        meal: String,
        timestamp: Long,
    ) {
        AiDiaryWriter.log(diaryRepository, item, date, meal, timestamp)
    }

    private fun updateItem(index: Int, transform: (AiReviewItem) -> AiReviewItem) {
        _state.update { current ->
            current.copy(
                items = current.items.mapIndexed { i, item ->
                    if (i == index) transform(item) else item
                },
            )
        }
    }

    private fun defaultMealForHour(clock: AppClock): String {
        val hour = kotlinx.datetime.Instant.fromEpochMilliseconds(clock.nowMillis())
            .toLocalDateTime(clock.zone()).hour
        return when (hour) {
            in 4..10 -> "Breakfast"
            in 11..14 -> "Lunch"
            in 17..21 -> "Dinner"
            else -> "Snacks"
        }
    }
}
