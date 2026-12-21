package com.voidstack.fitness.tracking

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.database.mapper.WeightLogModel
import com.voidstack.fitness.domain.model.UnitSystem
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.data.UserSettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import javax.inject.Inject

/** Weight-entry sheet state. */
data class WeightState(
    val date: LocalDate,
    val latest: WeightLogModel? = null,
    val weightInput: String = "",
    val bodyFatInput: String = "",
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: String? = null,
    /** True once the user has typed into either field; stops sync prefills clobbering edits. */
    val edited: Boolean = false,
) {
    /** Pounds are converted before validation so the same bounds apply. */
    val weightKg: Double?
        get() = weightInput.toDoubleOrNull()?.let {
            if (unitSystem == UnitSystem.IMPERIAL) it * 0.45359237 else it
        }

    val bodyFat: Double? get() = bodyFatInput.toDoubleOrNull()

    /** Null until something has been typed; then says what is wrong with it. */
    val weightError: String?
        get() {
            if (weightInput.isBlank()) return null
            val kg = weightKg ?: return "Enter a number"
            if (kg !in 20.0..700.0) {
                return if (unitSystem == UnitSystem.IMPERIAL) "Enter 44–1543 lb" else "Enter 20–700 kg"
            }
            return null
        }

    val bodyFatError: String?
        get() {
            if (bodyFatInput.isBlank()) return null
            val bf = bodyFat ?: return "Enter a number"
            if (bf !in 1.0..75.0) return "Enter 1–75%"
            return null
        }

    val canSave: Boolean
        get() = weightError == null && bodyFatError == null &&
            weightKg?.let { it in 20.0..700.0 } == true
}

/**
 * Weigh-in entry, shared by the dashboard card, the progress tab and the quick
 * add sheet.
 *
 * One entry per day on purpose: stepping on the scale twice in a morning should
 * correct the number, not add a second reading that makes the trend line wobble.
 */
@HiltViewModel
class WeightViewModel @Inject constructor(
    private val trackingRepository: TrackingRepository,
    private val settingsRepository: UserSettingsRepository,
    private val clock: AppClock,
) : ViewModel() {

    private val _state = MutableStateFlow(WeightState(date = clock.today()))
    val state: StateFlow<WeightState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val settings: UserSettings = settingsRepository.current()
            _state.update { it.copy(unitSystem = settings.profile.unitSystem) }
            // Observe rather than read once: a smart-scale import from Health
            // Connect can land while this screen is open, and the latest card
            // (and an untouched draft) must follow it.
            trackingRepository.observeAllWeights().collect { weights ->
                val latest = weights.maxByOrNull { it.date }
                _state.update { current ->
                    val prefill = latest != null && !current.edited
                    current.copy(
                        latest = latest,
                        weightInput = if (prefill) {
                            formatWeightInput(latest!!.weightKg, current.unitSystem)
                        } else {
                            current.weightInput
                        },
                        bodyFatInput = if (prefill) {
                            latest!!.bodyFatPercent?.let {
                                String.format(java.util.Locale.US, "%.1f", it)
                            }.orEmpty()
                        } else {
                            current.bodyFatInput
                        },
                    )
                }
            }
        }
    }

    private fun formatWeightInput(kg: Double, unitSystem: UnitSystem): String {
        val value = if (unitSystem == UnitSystem.IMPERIAL) kg / 0.45359237 else kg
        return String.format(java.util.Locale.US, "%.1f", value)
    }

    fun setWeight(value: String) =
        _state.update { it.copy(weightInput = decimal(value), error = null, edited = true) }

    fun setBodyFat(value: String) =
        _state.update { it.copy(bodyFatInput = decimal(value), error = null, edited = true) }

    fun setDate(date: LocalDate) = _state.update { it.copy(date = date) }

    fun save() {
        val current = _state.value
        val kg = current.weightKg
        if (kg == null || !current.canSave || current.saving) {
            _state.update { it.copy(error = "Enter a weight between 20 and 700 kg") }
            return
        }
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            runCatching {
                trackingRepository.logWeight(
                    date = current.date,
                    weightKg = kg,
                    bodyFatPercent = current.bodyFat?.takeIf { it in 1.0..75.0 },
                    now = clock.nowMillis(),
                )
            }.onSuccess { ok ->
                _state.update {
                    it.copy(
                        saving = false,
                        saved = ok,
                        error = if (ok) null else "Could not save that weight",
                    )
                }
            }.onFailure { e ->
                _state.update { it.copy(saving = false, error = e.message ?: "Could not save") }
            }
        }
    }

    private fun decimal(value: String): String {
        val filtered = value.filter { it.isDigit() || it == '.' }
        return if (filtered.count { it == '.' } > 1) filtered.dropLast(1) else filtered
    }
}
