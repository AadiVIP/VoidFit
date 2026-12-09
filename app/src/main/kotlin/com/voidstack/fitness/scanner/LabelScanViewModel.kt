package com.voidstack.fitness.scanner

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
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
) {
    /** True when the parsed label has enough to be worth prefilling a form. */
    val ready: Boolean get() = prefill != null && parsed?.hasUsableData == true
}

/**
 * OCR nutrition-label capture.
 *
 * Text recognition hits a bundled on-device model — the image never leaves the
 * phone. Recognition is separated from parsing so both halves stay testable: this
 * class produces text, [NutritionLabelParser] turns text into numbers, and
 * nothing is ever saved without the user confirming the prefilled form.
 */
@HiltViewModel
class LabelScanViewModel @Inject constructor() : ViewModel() {

    private val _state = MutableStateFlow(LabelScanState())
    val state: StateFlow<LabelScanState> = _state.asStateFlow()

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    /** Runs OCR on a captured bitmap, then parses the result. */
    fun recognize(bitmap: Bitmap) {
        if (_state.value.reading) return
        _state.update { it.copy(reading = true, error = null) }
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

    /** Parses raw OCR text; exposed so the confirm screen can re-run it. */
    fun applyRecognizedText(text: String) {
        val parsed = NutritionLabelParser.parse(text)
        _state.update {
            it.copy(
                reading = false,
                rawText = text,
                parsed = parsed,
                prefill = LabelPrefill.fromParsedLabel(parsed),
                error = when {
                    !parsed.hasUsableData ->
                        "No nutrition table found. Try again with the label filling the frame."
                    else -> null
                },
            )
        }
    }

    fun reset() = _state.update { LabelScanState() }

    override fun onCleared() {
        runCatching { recognizer.close() }
        super.onCleared()
    }
}
