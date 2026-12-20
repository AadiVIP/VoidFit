package com.voidstack.fitness.measure

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.data.UserSettingsRepository
import com.voidstack.fitness.database.mapper.BodyMeasurementModel
import com.voidstack.fitness.domain.model.UnitSystem
import com.voidstack.fitness.tracking.TrackingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToInt

private const val CM_PER_INCH = 2.54

data class MeasurementDraft(
    val neck: String = "",
    val chest: String = "",
    val waist: String = "",
    val hips: String = "",
    val biceps: String = "",
    val thighs: String = "",
    val bodyFat: String = "",
)

data class MeasurementsState(
    val rows: List<BodyMeasurementModel> = emptyList(),
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val draft: MeasurementDraft = MeasurementDraft(),
    val saving: Boolean = false,
    val message: String? = null,
) {
    val isImperial: Boolean get() = unitSystem == UnitSystem.IMPERIAL
    val unit: String get() = if (isImperial) "in" else "cm"

    fun displayCm(cm: Double): String =
        if (isImperial) "%.1f".format(cm / CM_PER_INCH) else "%.1f".format(cm)

    fun inputToCm(value: String): Double? =
        value.toDoubleOrNull()?.takeIf { it > 0.0 }?.let { if (isImperial) it * CM_PER_INCH else it }

    val latest: BodyMeasurementModel? get() = rows.maxByOrNull { it.date }

    /** Previous snapshot that actually measured the same field. */
    fun previousFor(selector: (BodyMeasurementModel) -> Double?): BodyMeasurementModel? =
        latest?.let { last -> rows.filter { it.date < last.date && selector(it) != null }
            .maxByOrNull { it.date } }

    /** Null while blank; otherwise whether the typed tape measurement is usable. */
    fun fieldError(raw: String): String? {
        if (raw.isBlank()) return null
        val v = raw.toDoubleOrNull() ?: return "Enter a number"
        return if (v > 0.0) null else "Enter a number above 0"
    }

    val bodyFatError: String?
        get() {
            if (draft.bodyFat.isBlank()) return null
            val v = draft.bodyFat.toDoubleOrNull() ?: return "Enter a number"
            if (v !in 1.0..75.0) return "Enter 1–75%"
            return null
        }

    val canSave: Boolean
        get() {
            if (bodyFatError != null) return false
            val fields = listOf(
                draft.neck, draft.chest, draft.waist,
                draft.hips, draft.biceps, draft.thighs,
            )
            if (fields.any { fieldError(it) != null }) return false
            return fields.any { it.toDoubleOrNull()?.let { v -> v > 0.0 } == true }
        }
}

/**
 * Tape measurements.
 *
 * Everything is persisted in centimetres; the imperial toggle only changes how
 * a value is typed and shown. Storing the display unit would make a history row
 * ambiguous the moment the user switches systems.
 */
@HiltViewModel
class MeasurementsViewModel @Inject constructor(
    private val trackingRepository: TrackingRepository,
    private val settingsRepository: UserSettingsRepository,
    private val clock: AppClock,
) : ViewModel() {

    private val draft = MutableStateFlow(MeasurementDraft())
    private val saving = MutableStateFlow(false)
    private val messages = MutableStateFlow<String?>(null)
    private val overrideUnit = MutableStateFlow<UnitSystem?>(null)

    val state: StateFlow<MeasurementsState> = combine(
        combine(
            trackingRepository.observeMeasurements(),
            settingsRepository.observe(),
        ) { measurements, settings -> measurements to settings },
        draft,
        saving,
        messages,
        overrideUnit,
    ) { (measurements, settings), draftValue, isSaving, message, unit ->
        MeasurementsState(
            rows = measurements.sortedByDescending { it.date },
            unitSystem = unit ?: settings.profile.unitSystem,
            draft = draftValue,
            saving = isSaving,
            message = message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MeasurementsState(),
    )

    fun setUnitSystem(unit: UnitSystem) {
        overrideUnit.value = unit
    }

    fun setNeck(value: String) = updateDraft { it.copy(neck = decimal(value)) }
    fun setChest(value: String) = updateDraft { it.copy(chest = decimal(value)) }
    fun setWaist(value: String) = updateDraft { it.copy(waist = decimal(value)) }
    fun setHips(value: String) = updateDraft { it.copy(hips = decimal(value)) }
    fun setBiceps(value: String) = updateDraft { it.copy(biceps = decimal(value)) }
    fun setThighs(value: String) = updateDraft { it.copy(thighs = decimal(value)) }
    fun setBodyFat(value: String) = updateDraft { it.copy(bodyFat = decimal(value)) }

    private fun updateDraft(transform: (MeasurementDraft) -> MeasurementDraft) {
        draft.update(transform)
        messages.update { null }
    }

    fun save() {
        val current = state.value
        if (!current.canSave || saving.value) return
        val bodyFat = current.draft.bodyFat.toDoubleOrNull()?.takeIf { it in 1.0..75.0 }
        saving.value = true
        viewModelScope.launch {
            val ok = trackingRepository.logMeasurement(
                date = clock.today(),
                neckCm = current.inputToCm(current.draft.neck),
                chestCm = current.inputToCm(current.draft.chest),
                waistCm = current.inputToCm(current.draft.waist),
                hipsCm = current.inputToCm(current.draft.hips),
                bicepsCm = current.inputToCm(current.draft.biceps),
                thighsCm = current.inputToCm(current.draft.thighs),
                bodyFatPercent = bodyFat,
                now = clock.nowMillis(),
            )
            saving.value = false
            if (ok) draft.value = MeasurementDraft()
            messages.value = if (ok) "Measurement saved" else "Enter at least one value"
        }
    }

    fun delete(id: String) {
        viewModelScope.launch { trackingRepository.deleteMeasurement(id) }
    }

    fun consumeMessage() = messages.update { null }

    private fun decimal(value: String): String {
        val filtered = value.filter { it.isDigit() || it == '.' }.take(6)
        return if (filtered.count { it == '.' } > 1) filtered.dropLast(1) else filtered
    }

    fun formatDelta(cm: Double): String {
        val value = if (state.value.isImperial) cm / CM_PER_INCH else cm
        val rounded = (value * 10).roundToInt() / 10.0
        val sign = when {
            rounded > 0 -> "+"
            rounded < 0 -> "−"
            else -> ""
        }
        return "$sign${"%.1f".format(kotlin.math.abs(rounded))} ${state.value.unit}"
    }
}
