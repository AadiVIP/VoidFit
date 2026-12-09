package com.voidstack.fitness.diary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.database.mapper.DiaryEntryModel
import com.voidstack.fitness.diary.model.DiaryDay
import com.voidstack.fitness.goals.GoalsProvider
import com.voidstack.fitness.tracking.TrackingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import javax.inject.Inject

/** A transient confirmation shown as a snackbar. */
data class DiaryMessage(val text: String, val undo: (() -> Unit)? = null)

/** Diary screen state. */
data class DiaryState(
    val loaded: Boolean = false,
    val date: LocalDate,
    val day: DiaryDay? = null,
    val isToday: Boolean = true,
    val message: DiaryMessage? = null,
)

/**
 * The diary's state and operations.
 *
 * Date navigation is a [MutableStateFlow] of the selected day, and the day's
 * contents are a `flatMapLatest` over it, so switching dates cancels the old
 * subscription instead of leaking one observer per visited day.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DiaryViewModel @Inject constructor(
    private val diaryRepository: DiaryRepository,
    private val trackingRepository: TrackingRepository,
    private val goalsProvider: GoalsProvider,
    private val clock: AppClock,
) : ViewModel() {

    private val selectedDate = MutableStateFlow(clock.today())
    private val _message = MutableStateFlow<DiaryMessage?>(null)

    val date: StateFlow<LocalDate> = selectedDate.asStateFlow()

    val state: StateFlow<DiaryState> = selectedDate.flatMapLatest { date ->
        combine(
            diaryRepository.observeDay(
                date = date,
                targets = goalsProvider.targets(date),
                exerciseKcal = trackingRepository.observeExercise(date),
                waterMl = trackingRepository.observeWater(date),
            ),
            _message,
        ) { day, message ->
            DiaryState(
                loaded = true,
                date = date,
                day = day,
                isToday = date == clock.today(),
                message = message,
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DiaryState(date = clock.today()),
    )

    // ---------------------------------------------------------- navigation

    fun setDate(date: LocalDate) = selectedDate.update { date }

    fun previousDay() = selectedDate.update { it.minus(1, DateTimeUnit.DAY) }

    fun nextDay() = selectedDate.update { it.plus(1, DateTimeUnit.DAY) }

    fun today() = selectedDate.update { clock.today() }

    fun consumeMessage() = _message.update { null }

    // --------------------------------------------------------------- edits

    fun deleteEntry(entry: DiaryEntryModel) {
        viewModelScope.launch {
            diaryRepository.deleteEntry(entry.id)
            _message.value = DiaryMessage("Removed ${entry.foodName}")
        }
    }

    /**
     * Retimes an entry, keeping it on the same calendar day.
     *
     * A time that rolls past midnight would silently move the entry to a day the
     * user is not looking at, so the hour is clamped to the same date.
     */
    fun retimeEntry(entry: DiaryEntryModel, hour: Int, minute: Int) {
        viewModelScope.launch {
            val start = trackingRepository.startOfDay(entry.date)
            val safeHour = hour.coerceIn(0, 23)
            val safeMinute = minute.coerceIn(0, 59)
            val ts = start + (safeHour * 60 + safeMinute) * 60_000L
            diaryRepository.retimeEntry(entry.id, ts)
            _message.value = DiaryMessage("Time updated")
        }
    }

    fun moveEntry(entry: DiaryEntryModel, meal: String) {
        viewModelScope.launch {
            diaryRepository.moveEntry(entry.id, meal)
            _message.value = DiaryMessage("Moved to $meal")
        }
    }

    fun clearMeal(meal: String) {
        val current = state.value
        val entries = current.day?.meal(meal)?.entries ?: return
        if (entries.isEmpty()) return
        viewModelScope.launch {
            diaryRepository.clearMeal(current.date, meal)
            _message.value = DiaryMessage(
                "Cleared $meal",
                undo = {
                    viewModelScope.launch {
                        diaryRepository.restoreEntries(entries)
                    }
                },
            )
        }
    }

    // ----------------------------------------------------------------- copy

    /** Copies the whole day to tomorrow and jumps there. */
    fun copyDayToTomorrow(): Int {
        val from = selectedDate.value
        val to = from.plus(1, DateTimeUnit.DAY)
        viewModelScope.launch {
            val copied = diaryRepository.copyDay(from, to)
            if (copied > 0) {
                selectedDate.value = to
                _message.value = DiaryMessage("Copied $copied item(s) to $to")
            } else {
                _message.value = DiaryMessage("Nothing to copy")
            }
        }
        return 0
    }

    fun copyDay(from: LocalDate, to: LocalDate, thenJump: Boolean = true) {
        if (from == to) {
            _message.value = DiaryMessage("Pick a different day")
            return
        }
        viewModelScope.launch {
            val copied = diaryRepository.copyDay(from, to)
            _message.value = if (copied > 0) {
                if (thenJump) selectedDate.value = to
                DiaryMessage("Copied $copied item(s)")
            } else {
                DiaryMessage("Nothing to copy from $from")
            }
        }
    }

    fun copyMeal(meal: String, to: LocalDate) {
        val from = selectedDate.value
        viewModelScope.launch {
            val copied = diaryRepository.copyMeal(from, to, meal)
            _message.value = if (copied > 0) {
                DiaryMessage("Copied $meal to $to")
            } else {
                DiaryMessage("$meal is empty")
            }
        }
    }

    /** Saves a meal's entries into a reusable saved meal. */
    fun saveMealAsTemplate(
        meal: String,
        name: String,
        catalog: com.voidstack.fitness.catalog.CatalogRepository,
    ) {
        val entries = state.value.day?.meal(meal)?.entries ?: return
        if (entries.isEmpty()) {
            _message.value = DiaryMessage("$meal is empty")
            return
        }
        viewModelScope.launch {
            catalog.saveMealFromEntries(name, entries)
            _message.value = DiaryMessage("Saved \"$name\"")
        }
    }
}
