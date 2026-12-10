package com.voidstack.fitness.scanner

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.voidstack.fitness.ai.AiService
import com.voidstack.fitness.ai.AiSettingsRepository
import com.voidstack.fitness.ai.ImageEncoder
import com.voidstack.fitness.catalog.prefill.LabelPrefill
import com.voidstack.fitness.domain.parse.NutritionLabelParser
import com.voidstack.fitness.domain.parse.ParsedLabel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** OCR label scan state. */
data class LabelScanState(
    val reading: Boolean = false,
    val rawText: String? = null,
    val parsed: ParsedLabel? = null,
    val prefill: LabelPrefill? = null,
    val error: String? = null,
    /** True when an optional vision model is configured and could retry. */
    val visionAvailable: Boolean = false,
    /** True while the vision fallback is running. */
    val visionReading: Boolean = false,
    /** True when the numbers on screen came from the vision model. */
    val readByAi: Boolean = false,
    /** Why the last vision attempt did nothing useful, if it did. */
    val visionNotice: String? = null,
) {
    /** True when the parsed label has enough to be worth prefilling a form. */
    val ready: Boolean get() = prefill != null && parsed?.hasUsableData == true

    /** Offer the AI retry only when on-device OCR came up short. */
    val canTryVision: Boolean get() = visionAvailable && !reading && !visionReading
}

/**
 * OCR nutrition-label capture.
 *
 * Text recognition hits a bundled on-device model — the image never leaves the
 * phone. Recognition is separated from parsing so both halves stay testable: this
 * class produces text, [NutritionLabelParser] turns text into numbers, and
 * nothing is ever saved without the user confirming the prefilled form.
 *
 * The optional vision retry is strictly secondary: ML Kit runs first, every time,
 * and the AI is only offered when the deterministic read failed. That ordering is
 * the feature — a user with AI on gets the same instant local result as a user
 * with it off, and only pays for a network round trip when OCR could not cope.
 */
@HiltViewModel
class LabelScanViewModel @Inject constructor(
    private val aiService: AiService,
    private val aiSettings: AiSettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(LabelScanState())
    val state: StateFlow<LabelScanState> = _state.asStateFlow()

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    /** The last captured frame, kept only so the vision retry can reuse it. */
    private var lastBitmap: Bitmap? = null

    init {
        viewModelScope.launch {
            val vision = runCatching { aiSettings.visionAvailable() }.getOrDefault(false)
            _state.update { it.copy(visionAvailable = vision) }
        }
    }

    /** Runs OCR on a captured bitmap, then parses the result. */
    fun recognize(bitmap: Bitmap) {
        if (_state.value.reading) return
        lastBitmap = bitmap
        _state.update {
            it.copy(reading = true, error = null, visionNotice = null, readByAi = false)
        }
        viewModelScope.launch {
            runCatching {
                val image = InputImage.fromBitmap(bitmap, 0)
                val text = suspendCancellableCoroutine { continuation ->
                    recognizer.process(image)
                        .addOnSuccessListener { result ->
                            continuation.resume(result.text)
                        }
                        .addOnFailureListener { error ->
                            if (continuation.isActive) continuation.resumeWithException(error)
                        }
                }
                applyRecognizedText(text)
            }.onFailure { error ->
                _state.update {
                    it.copy(reading = false, error = error.message ?: "Could not read the label")
                }
            }
        }
    }

    /**
     * Retries the current frame with the optional vision model.
     *
     * The result is a [ParsedLabel] — the same type the OCR parser produces — so
     * the review screen renders it with no special case and the handoff to the
     * Custom Food form is byte-identical.
     */
    fun retryWithVision() {
        if (_state.value.visionReading) return
        val bitmap = lastBitmap
        if (bitmap == null) {
            _state.update { it.copy(visionNotice = "Capture the label first.") }
            return
        }
        val base64 = ImageEncoder.base64FromBitmap(bitmap)
        if (base64 == null) {
            _state.update { it.copy(visionNotice = "Could not prepare that photo.") }
            return
        }
        _state.update { it.copy(visionReading = true, visionNotice = null) }
        viewModelScope.launch {
            val parsed = runCatching { aiService.analyzeLabel(base64) }.getOrNull()
            if (parsed == null || !parsed.hasUsableData) {
                _state.update {
                    it.copy(
                        visionReading = false,
                        visionNotice = parsed?.warnings?.firstOrNull()
                            ?: "The vision model could not read a table either.",
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(
                    visionReading = false,
                    parsed = parsed,
                    prefill = LabelPrefill.fromParsedLabel(parsed),
                    readByAi = true,
                    visionNotice = null,
                    error = null,
                )
            }
        }
    }

    /** Parses raw OCR text; exposed so the confirm screen can re-run it. */
    fun applyRecognizedText(text: String) {
        val parsed = NutritionLabelParser.parse(text)
        _state.update {
            it.copy(
                reading = false,
                rawText = text,
                parsed = parsed,
                prefill = LabelPrefill.fromParsedLabel(parsed),
                readByAi = false,
                error = when {
                    !parsed.hasUsableData ->
                        "No nutrition table found. Try again with the label filling the frame."
                    else -> null
                },
            )
        }
    }

    fun reset() {
        lastBitmap = null
        _state.update { current ->
            LabelScanState(
                visionAvailable = current.visionAvailable,
            )
        }
    }

    override fun onCleared() {
        runCatching { recognizer.close() }
        super.onCleared()
    }
}
