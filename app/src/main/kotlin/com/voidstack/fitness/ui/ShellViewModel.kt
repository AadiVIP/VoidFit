package com.voidstack.fitness.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.goals.DEFAULT_MEALS
import com.voidstack.fitness.tracking.TrackingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import javax.inject.Inject

/** Feedback the shell shows after a global action. */
data class ShellMessage(val text: String)

/** Shell-level state: the quick-add sheet and its water shortcut. */
data class ShellState(
    val sheetOpen: Boolean = false,
    val waterAdding: Boolean = false,
    val message: ShellMessage? = null,
)

/**
 * State for the app shell (the FAB and its sheet).
 *
 * The sheet's "Add water" action is the only thing that writes from the shell
 * itself; everything else navigates to a screen that owns its own form. Water is
 * a single tap by design — making someone open a whole screen to drink a glass is
 * exactly the kind of friction that kills tracking.
 */
@HiltViewModel
class ShellViewModel @Inject constructor(
    private val trackingRepository: TrackingRepository,
    private val clock: AppClock,
    private val aiSettings: com.voidstack.fitness.ai.AiSettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ShellState())
    val state: StateFlow<ShellState> = _state.asStateFlow()

    /**
     * True when the meal-photo entry point should exist at all.
     *
     * Observed rather than read once so toggling AI in Settings updates the sheet
     * without a restart. The row is *hidden*, never disabled-and-teasing: an
     * unconfigured feature that shows up greyed out is just an advert.
     */
    val visionReady: StateFlow<Boolean> =
        aiSettings.config
            .map { it.visionReady }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = false,
            )

    fun today(): LocalDate = clock.today()

    /** The meal it most likely is right now, so quick-add lands where expected. */
    fun defaultMeal(): String {
        val hour = kotlinx.datetime.Instant.fromEpochMilliseconds(clock.nowMillis())
            .toLocalDateTime(clock.zone()).hour
        return when (hour) {
            in 4..10 -> DEFAULT_MEALS[0]
            in 11..14 -> DEFAULT_MEALS[1]
            in 17..21 -> DEFAULT_MEALS[2]
            else -> DEFAULT_MEALS[3]
        }
    }

    fun openSheet() = _state.update { it.copy(sheetOpen = true) }

    fun closeSheet() = _state.update { it.copy(sheetOpen = false) }

    fun addWater(amountMl: Int = 250) {
        if (_state.value.waterAdding) return
        _state.update { it.copy(waterAdding = true) }
        viewModelScope.launch {
            val ok = runCatching {
                trackingRepository.addWater(clock.today(), amountMl, clock.nowMillis())
            }.getOrDefault(false)
            _state.update {
                it.copy(
                    waterAdding = false,
                    message = if (ok) ShellMessage("Added $amountMl ml of water")
                    else ShellMessage("Could not add water"),
                )
            }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }
}
