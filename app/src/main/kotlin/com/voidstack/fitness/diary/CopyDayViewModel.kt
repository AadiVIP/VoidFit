package com.voidstack.fitness.diary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.catalog.CatalogRepository
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.database.mapper.DiaryEntryModel
import com.voidstack.fitness.database.mapper.SavedMealModel
import com.voidstack.fitness.goals.DEFAULT_MEALS
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import javax.inject.Inject

/** One selectable destination day in the copy flow. */
data class CopyTarget(
    val date: LocalDate,
    val selected: Boolean = false,
    val hasEntries: Boolean = false,
)

/** Copy-day / multi-day state. */
data class CopyDayState(
    val sourceDate: LocalDate,
    val sourceCount: Int = 0,
    val sourceMeals: Map<String, Int> = emptyMap(),
    val targets: List<CopyTarget> = emptyList(),
    val mode: CopyMode = CopyMode.WHOLE_DAY,
    val selectedMeal: String = DEFAULT_MEALS.first(),
    val includeWater: Boolean = false,
    val copying: Boolean = false,
    val done: Boolean = false,
    val message: String? = null,
) {
    val selectedTargets: List<LocalDate> get() = targets.filter { it.selected }.map { it.date }

    val canCopy: Boolean
        get() = sourceCount > 0 && selectedTargets.isNotEmpty() &&
            selectedTargets.none { it == sourceDate }
}

/** Whole day or a single meal. */
enum class CopyMode { WHOLE_DAY, MEAL }

/**
 * Copy a day, or one meal, onto several dates at once.
 *
 * Multi-day is the point: "I meal-prep Sunday and eat the same lunch Mon–Fri" is
 * a real workflow. The target list deliberately starts the day *after* the source
 * so the most common case needs one tap, and dates that already have entries are
 * flagged rather than silently overwritten-added.
 */
@HiltViewModel
class CopyDayViewModel @Inject constructor(
    private val diaryRepository: DiaryRepository,
    private val catalogRepository: CatalogRepository,
    private val clock: AppClock,
) : ViewModel() {

    private val _state = MutableStateFlow(
        CopyDayState(sourceDate = clock.today().minus(1, DateTimeUnit.DAY)),
    )
    val state: StateFlow<CopyDayState> = _state.asStateFlow()

    init {
        viewModelScope.launch { reload(clock.today().minus(1, DateTimeUnit.DAY)) }
    }

    /** Switches which day is being copied and rebuilds the target list. */
    fun setSource(date: LocalDate) {
        viewModelScope.launch { reload(date) }
    }

    private suspend fun reload(sourceDate: LocalDate) {
        val entries = diaryRepository.entries(sourceDate)
        val byMeal = entries.groupingBy { it.meal }.eachCount()
        val window = (1..14).map { offset -> sourceDate.plus(offset, DateTimeUnit.DAY) }
        val targets = window.map { date ->
            CopyTarget(
                date = date,
                selected = false,
                hasEntries = diaryRepository.entries(date).isNotEmpty(),
            )
        }
        _state.update {
            it.copy(
                sourceDate = sourceDate,
                sourceCount = entries.size,
                sourceMeals = byMeal,
                targets = targets,
                message = if (entries.isEmpty()) "That day is empty" else null,
            )
        }
    }

    fun toggleTarget(date: LocalDate) = _state.update { current ->
        current.copy(
            targets = current.targets.map {
                if (it.date == date) it.copy(selected = !it.selected) else it
            },
        )
    }

    fun selectAllEmpty() = _state.update { current ->
        current.copy(targets = current.targets.map { it.copy(selected = !it.hasEntries) })
    }

    fun clearSelection() = _state.update { current ->
        current.copy(targets = current.targets.map { it.copy(selected = false) })
    }

    fun setMode(mode: CopyMode) = _state.update { it.copy(mode = mode) }

    fun setMeal(meal: String) = _state.update { it.copy(selectedMeal = meal) }

    fun setIncludeWater(include: Boolean) = _state.update { it.copy(includeWater = include) }

    /**
     * Performs the copy for every selected date.
     *
     * Whole-day copies run through the DAO's transactional copy so the source and
     * destination stay consistent even if the process dies mid-loop; meal copies
     * use the meal-scoped variant.
     */
    fun copy() {
        val current = _state.value
        if (!current.canCopy || current.copying) return
        _state.update { it.copy(copying = true, message = null) }
        viewModelScope.launch {
            runCatching {
                var total = 0
                current.selectedTargets.forEach { target ->
                    total += when (current.mode) {
                        CopyMode.WHOLE_DAY -> diaryRepository.copyDay(current.sourceDate, target)
                        CopyMode.MEAL -> diaryRepository.copyMeal(
                            from = current.sourceDate,
                            to = target,
                            meal = current.selectedMeal,
                        )
                    }
                }
                total
            }.onSuccess { copied ->
                _state.update {
                    it.copy(
                        copying = false,
                        done = true,
                        message = "Copied $copied item(s) to ${current.selectedTargets.size} day(s)",
                    )
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(copying = false, message = error.message ?: "Copy failed")
                }
            }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    /** Kept for the saved-meal path so this class owns all bundle creation. */
    suspend fun saveMeal(name: String, entries: List<DiaryEntryModel>): SavedMealModel? =
        catalogRepository.saveMealFromEntries(name, entries, now = clock.nowMillis())

    companion object {
        /** Local midnight for a date, used when stamping copied entries. */
        fun startOf(date: LocalDate, zone: TimeZone = TimeZone.currentSystemDefault()): Long =
            date.atStartOfDayIn(zone).toEpochMilliseconds()
    }
}
