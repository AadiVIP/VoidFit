package com.voidstack.fitness.exercise

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.data.UserSettingsRepository
import com.voidstack.fitness.database.mapper.ExerciseLogModel
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.database.mapper.WeightLogModel
import com.voidstack.fitness.domain.calc.ActivityIntensity
import com.voidstack.fitness.domain.calc.ExerciseCalculator
import com.voidstack.fitness.domain.calc.StrengthExercise
import com.voidstack.fitness.domain.calc.StrengthSession
import com.voidstack.fitness.domain.calc.StrengthSet
import com.voidstack.fitness.domain.model.UnitSystem
import com.voidstack.fitness.tracking.TrackingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import javax.inject.Inject
import kotlin.math.roundToInt

/** Cardio vs strength, the two ways a workout is recorded. */
enum class ExerciseTab { CARDIO, STRENGTH }

/** One set being drafted in the strength logger. */
data class SetDraft(
    val reps: Int,
    val weightKg: Double,
    val isWarmup: Boolean = false,
)

/** One exercise being built in the strength logger. */
data class ExerciseDraft(
    val name: String,
    val sets: List<SetDraft>,
) {
    val volumeKg: Double get() = sets.filterNot { it.isWarmup }.sumOf { it.reps * it.weightKg }
}

/** Everything the exercise screen renders. */
data class ExerciseState(
    val date: LocalDate,
    val tab: ExerciseTab = ExerciseTab.CARDIO,
    val logs: List<ExerciseLogModel> = emptyList(),
    val steps: Long = 0,
    val stepsKcal: Double = 0.0,
    val stepsInput: String = "",
    val latestWeightKg: Double? = null,
    val profileWeightKg: Double = 70.0,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    // cardio
    val cardioIntensity: ActivityIntensity = ActivityIntensity.WALKING_MODERATE,
    val cardioMinutes: String = "30",
    val cardioManualCalories: String = "",
    val cardioNotes: String = "",
    // strength
    val strengthName: String = "",
    val strengthReps: String = "8",
    val strengthWeight: String = "",
    val strengthWarmup: Boolean = false,
    val currentSets: List<SetDraft> = emptyList(),
    val exercises: List<ExerciseDraft> = emptyList(),
    val strengthMinutes: String = "45",
    val strengthNotes: String = "",
    val saving: Boolean = false,
    val message: String? = null,
) {
    /** Latest measured weight wins; the profile weight is the fallback. */
    val effectiveWeightKg: Double get() = latestWeightKg ?: profileWeightKg
    val usingProfileWeight: Boolean get() = latestWeightKg == null

    val cardioMinutesValue: Double get() = cardioMinutes.toDoubleOrNull() ?: 0.0
    val cardioManualValue: Double? get() = cardioManualCalories.toDoubleOrNull()?.takeIf { it > 0.0 }

    val cardioPreviewKcal: Double
        get() = if (cardioMinutesValue <= 0.0) 0.0 else ExerciseCalculator.cardioBurn(
            session = com.voidstack.fitness.domain.calc.CardioSession(
                intensity = cardioIntensity,
                minutes = cardioMinutesValue,
                caloriesOverrideKcal = cardioManualValue,
            ),
            weightKg = effectiveWeightKg,
        ).caloriesKcal

    val strengthSetWeightKg: Double?
        get() = strengthWeight.toDoubleOrNull()?.let {
            if (unitSystem == UnitSystem.IMPERIAL) it * 0.45359237 else it
        }

    val strengthMinutesValue: Double get() = strengthMinutes.toDoubleOrNull() ?: 0.0

    val strengthVolumeKg: Double
        get() = exercises.sumOf { it.volumeKg } + currentSets.filterNot { it.isWarmup }
            .sumOf { it.reps * it.weightKg }

    val strengthPreviewKcal: Double
        get() {
            val session = strengthSession() ?: return 0.0
            return ExerciseCalculator.strengthBurn(session, effectiveWeightKg).caloriesKcal
        }

    val canLogCardio: Boolean
        get() = cardioMinutesValue in 0.1..1_440.0 && cardioMinutesError == null &&
            cardioManualCaloriesError == null

    val cardioMinutesError: String? get() = rangeError(cardioMinutes, 0.1..1_440.0, "Enter 1–1440 min")

    val cardioManualCaloriesError: String?
        get() {
            if (cardioManualCalories.isBlank()) return null
            val v = cardioManualCalories.toDoubleOrNull() ?: return "Enter a number"
            return if (v in 1.0..20_000.0) null else "Enter positive kcal"
        }

    val strengthRepsError: String?
        get() {
            if (strengthReps.isBlank()) return null
            val v = strengthReps.toIntOrNull() ?: return "Enter a number"
            return if (v in 1..100) null else "Enter 1–100 reps"
        }

    val strengthWeightError: String?
        get() {
            if (strengthWeight.isBlank()) return null
            val v = strengthWeight.toDoubleOrNull() ?: return "Enter a number"
            val kg = if (unitSystem == UnitSystem.IMPERIAL) v * 0.45359237 else v
            return if (kg in 0.0..1_000.0) null else "Too heavy"
        }

    val strengthMinutesError: String?
        get() = rangeError(strengthMinutes, 0.1..600.0, "Enter 1–600 min")

    private fun rangeError(
        raw: String,
        range: ClosedFloatingPointRange<Double>,
        message: String,
    ): String? {
        if (raw.isBlank()) return null
        val v = raw.toDoubleOrNull() ?: return "Enter a number"
        return if (v in range) null else message
    }

    val canAddSet: Boolean
        get() = (strengthReps.toIntOrNull() ?: 0) in 1..100 &&
            (strengthSetWeightKg ?: -1.0) >= 0.0

    val canFinishExercise: Boolean
        get() = currentSets.isNotEmpty()

    val canLogStrength: Boolean
        get() = (exercises.isNotEmpty() || currentSets.isNotEmpty()) &&
            strengthRepsError == null &&
            strengthWeightError == null &&
            strengthMinutesError == null &&
            strengthMinutesValue in 0.1..600.0

    fun strengthSession(): StrengthSession? {
        val all = buildList {
            addAll(exercises)
            if (currentSets.isNotEmpty() && strengthName.isNotBlank()) {
                add(ExerciseDraft(strengthName.trim(), currentSets))
            }
        }.filter { it.name.isNotBlank() && it.sets.isNotEmpty() }
        if (all.isEmpty()) return null
        return StrengthSession(
            exercises = all.map { draft ->
                StrengthExercise(
                    name = draft.name,
                    sets = draft.sets.map { StrengthSet(it.reps, it.weightKg, it.isWarmup) },
                )
            },
            minutes = strengthMinutesValue,
        )
    }

    /** Display helper for a weight entered in the user's unit. */
    fun weightLabel(kg: Double): String = if (unitSystem == UnitSystem.IMPERIAL) {
        "${"%.1f".format(kg / 0.45359237)} lb"
    } else {
        "${"%.1f".format(kg)} kg"
    }

    val cardioKcalLabel: String get() = "${cardioPreviewKcal.roundToInt()} kcal"
}

/**
 * Cardio and strength logging.
 *
 * Burn numbers are recomputed from the domain calculator on every keystroke so
 * the preview and the saved row cannot disagree. The latest weigh-in is used
 * when one exists; otherwise the profile weight is used and the UI says so.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ExerciseViewModel @Inject constructor(
    private val exerciseRepository: ExerciseRepository,
    private val trackingRepository: TrackingRepository,
    private val settingsRepository: UserSettingsRepository,
    private val clock: AppClock,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val dateArg: String = savedStateHandle["date"] ?: clock.today().toString()
    private val selectedDate = MutableStateFlow(
        runCatching { LocalDate.parse(dateArg) }.getOrDefault(clock.today()),
    )

    private val _state = MutableStateFlow(ExerciseState(date = selectedDate.value))
    val state: StateFlow<ExerciseState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val settings: UserSettings = settingsRepository.current()
            _state.update {
                it.copy(
                    profileWeightKg = settings.profile.weightKg,
                    unitSystem = settings.profile.unitSystem,
                )
            }
        }
        viewModelScope.launch {
            combine(
                selectedDate.flatMapLatest { exerciseRepository.observeDay(it) },
                selectedDate.flatMapLatest { exerciseRepository.observeSteps(it) },
                trackingRepository.observeAllWeights(),
            ) { logs, steps, weights ->
                val latest: WeightLogModel? = weights.maxByOrNull { it.date }
                Triple(logs, steps, latest)
            }.collect { (logs, steps, latest) ->
                _state.update {
                    it.copy(
                        logs = logs,
                        steps = steps?.stepCount ?: 0L,
                        stepsKcal = steps?.caloriesKcal ?: 0.0,
                        latestWeightKg = latest?.weightKg,
                    )
                }
            }
        }
    }

    fun setTab(tab: ExerciseTab) = _state.update { it.copy(tab = tab) }

    // ------------------------------------------------------------- cardio

    fun setCardioIntensity(intensity: ActivityIntensity) =
        _state.update { it.copy(cardioIntensity = intensity, message = null) }

    fun setCardioMinutes(value: String) =
        _state.update { it.copy(cardioMinutes = decimal(value), message = null) }

    fun setCardioManualCalories(value: String) =
        _state.update { it.copy(cardioManualCalories = decimal(value), message = null) }

    fun setCardioNotes(value: String) =
        _state.update { it.copy(cardioNotes = value.take(280)) }

    // ----------------------------------------------------------- strength

    fun setStrengthName(value: String) =
        _state.update { it.copy(strengthName = value.take(80), message = null) }

    fun setStrengthReps(value: String) =
        _state.update { it.copy(strengthReps = digits(value).take(3), message = null) }

    fun setStrengthWeight(value: String) =
        _state.update { it.copy(strengthWeight = decimal(value), message = null) }

    fun setStrengthWarmup(warmup: Boolean) =
        _state.update { it.copy(strengthWarmup = warmup) }

    fun setStrengthMinutes(value: String) =
        _state.update { it.copy(strengthMinutes = decimal(value), message = null) }

    fun setStrengthNotes(value: String) =
        _state.update { it.copy(strengthNotes = value.take(280)) }

    /** Adds the current reps × weight as a set of the in-progress exercise. */
    fun addSet() {
        val current = _state.value
        val reps = current.strengthReps.toIntOrNull() ?: return
        val weightKg = current.strengthSetWeightKg ?: return
        if (reps !in 1..100 || weightKg < 0.0 || reps * weightKg > 2_000.0) {
            _state.update { it.copy(message = "Enter reps and a plausible weight") }
            return
        }
        _state.update {
            it.copy(
                currentSets = it.currentSets + SetDraft(reps, weightKg, it.strengthWarmup),
                strengthWarmup = false,
                message = null,
            )
        }
    }

    /** Commits the in-progress exercise and its sets into the session. */
    fun finishExercise() {
        val current = _state.value
        if (current.currentSets.isEmpty()) return
        val name = current.strengthName.trim().ifBlank { "Exercise ${current.exercises.size + 1}" }
        _state.update {
            it.copy(
                exercises = it.exercises + ExerciseDraft(name, it.currentSets),
                currentSets = emptyList(),
                strengthName = "",
                strengthReps = "8",
                strengthWeight = "",
                message = null,
            )
        }
    }

    fun removeExercise(index: Int) {
        _state.update {
            if (index !in it.exercises.indices) it
            else it.copy(exercises = it.exercises.filterIndexed { i, _ -> i != index })
        }
    }

    fun removeLastSet() {
        _state.update {
            it.copy(currentSets = it.currentSets.dropLast(1))
        }
    }

    // --------------------------------------------------------------- save

    fun logCardio() {
        val current = _state.value
        if (!current.canLogCardio || current.saving) {
            _state.update { it.copy(message = "Enter a duration between 1 minute and 24 hours") }
            return
        }
        _state.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            runCatching {
                exerciseRepository.logCardio(
                    date = current.date,
                    intensity = current.cardioIntensity,
                    minutes = current.cardioMinutesValue,
                    weightKg = current.effectiveWeightKg,
                    manualCalories = current.cardioManualValue,
                    notes = current.cardioNotes,
                    now = exerciseRepository.timestampFor(current.date, clock.nowMillis()),
                )
            }.onSuccess { log ->
                _state.update {
                    it.copy(
                        saving = false,
                        message = if (log != null) {
                            "Logged ${log.name} · ${log.caloriesKcal.roundToInt()} kcal"
                        } else {
                            "Could not log that session"
                        },
                        cardioNotes = "",
                        cardioManualCalories = "",
                    )
                }
            }.onFailure { error ->
                _state.update { it.copy(saving = false, message = error.message ?: "Could not log") }
            }
        }
    }

    fun logStrength() {
        val current = _state.value
        if (current.saving) return
        if (!current.canLogStrength) {
            _state.update { it.copy(message = "Add at least one working set") }
            return
        }
        // Build the session from both committed exercises and the open draft.
        val session = current.strengthSession() ?: run {
            _state.update { it.copy(message = "Add at least one set") }
            return
        }
        _state.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            runCatching {
                exerciseRepository.logStrength(
                    date = current.date,
                    session = session,
                    weightKg = current.effectiveWeightKg,
                    notes = current.strengthNotes,
                    now = exerciseRepository.timestampFor(current.date, clock.nowMillis()),
                )
            }.onSuccess { log ->
                _state.update {
                    it.copy(
                        saving = false,
                        message = if (log != null) {
                            "Logged ${log.name} · ${"%.0f".format(log.totalVolumeKg ?: 0.0)} kg volume"
                        } else {
                            "Could not log that workout"
                        },
                        exercises = emptyList(),
                        currentSets = emptyList(),
                        strengthName = "",
                        strengthWeight = "",
                        strengthNotes = "",
                    )
                }
            }.onFailure { error ->
                _state.update { it.copy(saving = false, message = error.message ?: "Could not log") }
            }
        }
    }

    fun saveSteps() {
        val current = _state.value
        val steps = current.stepsInput.filter { it.isDigit() }.toLongOrNull() ?: return
        if (current.saving) return
        _state.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            val ok = exerciseRepository.setSteps(
                date = current.date,
                steps = steps,
                weightKg = current.effectiveWeightKg,
                now = clock.nowMillis(),
            )
            _state.update {
                it.copy(
                    saving = false,
                    stepsInput = "",
                    message = if (ok) "Steps updated" else "Enter a step count between 0 and 200,000",
                )
            }
        }
    }

    fun setStepsInput(value: String) =
        _state.update { it.copy(stepsInput = value.filter { c -> c.isDigit() }.take(6)) }

    fun deleteLog(id: String) {
        viewModelScope.launch { exerciseRepository.delete(id) }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    private fun digits(value: String): String = value.filter { it.isDigit() }

    private fun decimal(value: String): String {
        val filtered = value.filter { it.isDigit() || it == '.' }
        return if (filtered.count { it == '.' } > 1) filtered.dropLast(1) else filtered
    }
}
