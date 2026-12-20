package com.voidstack.fitness.fasting

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.domain.calc.FastingCalculator
import com.voidstack.fitness.domain.calc.FastingProtocol
import com.voidstack.fitness.domain.calc.FastingSession
import com.voidstack.fitness.domain.calc.FastingState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import javax.inject.Inject
import kotlin.math.roundToInt

data class FastingUiState(
    val nowMillis: Long,
    val active: FastingSession? = null,
    val live: FastingState? = null,
    val history: List<FastingSession> = emptyList(),
    val streakDays: Int = 0,
    val compliancePct: Double = 0.0,
    val longestMinutes: Long = 0,
    val selected: FastingProtocol = FastingProtocol.DEFAULT,
    val customHours: String = "16",
    val message: String? = null,
) {
    val isFasting: Boolean get() = active != null

    /** Null while blank; then whether the typed custom fast is a usable length. */
    val customHoursError: String?
        get() {
            if (customHours.isBlank()) return null
            val hours = customHours.toDoubleOrNull() ?: return "Enter a number"
            if (hours !in 1.0..23.0) return "Enter 1–23 hours"
            return null
        }

    val today: LocalDate
        get() = Instant.fromEpochMilliseconds(nowMillis)
            .toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault()).date
}

/**
 * Fasting state with a one-second heartbeat.
 *
 * The ticker runs only while the ViewModel is alive and updates a single Long;
 * the ring and countdown derive from `FastingCalculator.currentState`, so the
 * displayed stage can never disagree with the elapsed time used to compute it.
 */
@HiltViewModel
class FastingViewModel @Inject constructor(
    private val repository: FastingRepository,
    private val clock: AppClock,
) : ViewModel() {

    private val tick = MutableStateFlow(clock.nowMillis())
    private val selection = MutableStateFlow(FastingProtocol.DEFAULT)
    private val customHours = MutableStateFlow("16")
    private val messages = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            while (isActive) {
                tick.value = clock.nowMillis()
                delay(1_000)
            }
        }
    }

    private val selectionInputs = combine(selection, customHours) { selected, custom ->
        selected to custom
    }

    val state: StateFlow<FastingUiState> = combine(
        repository.active,
        repository.history,
        tick,
        selectionInputs,
        messages,
    ) { active, history, now, selectionValue, message ->
        val (selected, custom) = selectionValue
        val instant = Instant.fromEpochMilliseconds(now)
        val live = active?.let { FastingCalculator.currentState(it, instant) }
        val days = history.filter { it.endTime != null }.map {
            it.startTime.toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault())
                .date.toEpochDays().toLong()
        }
        FastingUiState(
            nowMillis = now,
            active = active,
            live = live,
            history = history,
            streakDays = FastingCalculator.streakDays(days),
            compliancePct = FastingCalculator.complianceRate(history) * 100.0,
            longestMinutes = FastingCalculator.longestFastMinutes(history),
            selected = selected,
            customHours = custom,
            message = message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = FastingUiState(nowMillis = clock.nowMillis()),
    )

    fun selectPreset(protocol: FastingProtocol) {
        selection.value = protocol
        customHours.value = protocol.fastingHours.let {
            if (it == it.toInt().toDouble()) it.toInt().toString() else it.toString()
        }
    }

    fun setCustomHours(value: String) {
        customHours.value = com.voidstack.fitness.ui.components.NumericInput.filterDecimal(
            value,
            maxIntegerDigits = 2,
            maxDecimals = 1,
        )
        val hours = customHours.value.toDoubleOrNull()
        if (hours != null && hours in 1.0..23.0) {
            selection.value = FastingProtocol.custom(hours)
        }
    }

    fun start() {
        val protocol = selection.value
        viewModelScope.launch {
            runCatching { repository.start(protocol, clock.nowMillis()) }
                .onFailure { messages.value = it.message ?: "Could not start the fast" }
        }
    }

    fun complete() {
        viewModelScope.launch {
            val ok = repository.complete(clock.nowMillis())
            messages.value = if (ok) "Fast completed" else "No active fast"
        }
    }

    fun cancel() {
        viewModelScope.launch {
            val ok = repository.cancel()
            messages.value = if (ok) "Fast discarded" else "No active fast"
        }
    }

    fun updateStart(dateMillis: Long) {
        val active = state.value.active ?: return
        viewModelScope.launch {
            val ok = repository.updateStart(active.id, dateMillis)
            messages.value = if (ok) "Start time updated" else "Start must be before the end"
        }
    }

    fun updateEnd(dateMillis: Long) {
        val active = state.value.active ?: return
        viewModelScope.launch {
            val ok = repository.updateEnd(active.id, dateMillis)
            messages.value = if (ok) "End time updated" else "End must be after the start"
        }
    }

    fun deleteHistory(id: String) {
        viewModelScope.launch { repository.deleteHistory(id) }
    }

    fun consumeMessage() = messages.update { null }

    /** Hours are rendered as "16 h" / "16.5 h" without trailing noise. */
    fun hoursLabel(hours: Double): String =
        if (hours == hours.roundToInt().toDouble()) "${hours.roundToInt()} h"
        else "${"%.1f".format(hours)} h"
}
