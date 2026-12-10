package com.voidstack.fitness.plans

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.catalog.CatalogRepository
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.database.mapper.RecipeModel
import com.voidstack.fitness.database.mapper.SavedMealModel
import com.voidstack.fitness.domain.plan.DietPreference
import com.voidstack.fitness.domain.plan.MealPlan
import com.voidstack.fitness.domain.plan.MealSlot
import com.voidstack.fitness.domain.plan.PlanTag
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import javax.inject.Inject

/** Everything the Plans hub renders. */
data class PlansUiState(
    val loading: Boolean = true,
    val tab: PlansTab = PlansTab.MEAL_PLAN,
    val weekStart: LocalDate,
    val selectedDayIndex: Int = 0,
    val plan: PlannerWeek? = null,
    val loggedKeys: Set<String> = emptySet(),
    val recipes: List<RecipeModel> = emptyList(),
    val savedMeals: List<SavedMealModel> = emptyList(),
    val preferences: PlannerPreferences = PlannerPreferences(),
    val generating: Boolean = false,
    val seeding: Boolean = false,
    val prepBatches: List<PrepBatch> = emptyList(),
    val message: String? = null,
    val pendingRelog: LogTarget? = null,
    val slotEditor: SlotEditorState? = null,
) {
    val solverNotes: List<String> get() = plan?.notes.orEmpty()
    val feasibility: MealPlan.Feasibility? get() = plan?.feasibility
    val hasRecipes: Boolean get() = recipes.isNotEmpty()
}

/**
 * The planner's single state machine.
 *
 * Generation, slot editing and diary logging all go through
 * [MealPlanRepository]; this class only decides what the screen shows and never
 * hides a solver note. If the solver had to relax the repeat cap or returned a
 * PARTIAL week, the note is part of the persisted plan and survives a restart.
 */
@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class PlansViewModel @Inject constructor(
    private val repository: MealPlanRepository,
    private val groceryRepository: GroceryListRepository,
    private val seeder: StarterRecipeSeeder,
    catalogRepository: CatalogRepository,
    private val clock: AppClock,
) : ViewModel() {

    private val initialWeek = weekStartOf(clock.today())
    private val weekStart = MutableStateFlow(initialWeek)
    private val preferences = MutableStateFlow(PlannerPreferences())

    private val _state = MutableStateFlow(
        PlansUiState(weekStart = initialWeek),
    )
    val state: StateFlow<PlansUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            catalogRepository.observeRecipes().collect { recipes ->
                _state.update { it.copy(recipes = recipes, loading = false) }
            }
        }
        viewModelScope.launch {
            catalogRepository.observeSavedMeals().collect { meals ->
                _state.update { it.copy(savedMeals = meals, loading = false) }
            }
        }
        viewModelScope.launch {
            weekStart.flatMapLatest { repository.observeWeek(it) }.collect { week ->
                _state.update {
                    it.copy(
                        plan = week,
                        loading = false,
                        prepBatches = week?.let { w ->
                            MealPlanRepository.prepBatches(
                                w.days,
                                preferences.value.batchDays,
                                w.weekStart,
                            )
                        }.orEmpty(),
                    )
                }
            }
        }
        viewModelScope.launch {
            weekStart.flatMapLatest { repository.observeLoggedKeys(it) }.collect { keys ->
                _state.update { it.copy(loggedKeys = keys) }
            }
        }
    }

    // ------------------------------------------------------------ navigation

    fun setTab(tab: PlansTab) = _state.update { it.copy(tab = tab) }

    fun previousWeek() = shiftWeek(-7)

    fun nextWeek() = shiftWeek(7)

    fun thisWeek() {
        val week = weekStartOf(clock.today())
        weekStart.value = week
        _state.update { it.copy(selectedDayIndex = 0, weekStart = week) }
    }

    private fun shiftWeek(days: Int) {
        val week = weekStart.value.plus(days, DateTimeUnit.DAY)
        weekStart.value = week
        _state.update { it.copy(selectedDayIndex = 0, weekStart = week) }
    }

    fun selectDay(index: Int) {
        if (index in 0..6) _state.update { it.copy(selectedDayIndex = index) }
    }

    // ----------------------------------------------------------- preferences

    fun applyStyle(style: String) {
        val diet = when (style) {
            "Vegetarian" -> DietPreference.VEGETARIAN
            "Eggitarian" -> DietPreference.EGGITARIAN
            "Vegan" -> DietPreference.VEGAN
            else -> DietPreference.OMNIVORE
        }
        val tags = when (style) {
            "High-Protein" -> setOf(PlanTag.HIGH_PROTEIN)
            "Low-Carb" -> setOf(PlanTag.LOW_CARB)
            else -> emptySet()
        }
        updatePreferences { it.copy(diet = diet, requiredTags = tags) }
    }

    fun toggleAllergen(allergen: String) {
        updatePreferences {
            val next = it.excludedAllergens.toMutableSet()
            if (!next.add(allergen)) next.remove(allergen)
            it.copy(excludedAllergens = next)
        }
    }

    fun setMaxPrepMinutes(minutes: Int?) {
        updatePreferences { it.copy(maxPrepMinutes = minutes) }
    }

    fun toggleSlot(slot: MealSlot) {
        updatePreferences {
            val next = it.slots.toMutableSet()
            if (!next.remove(slot)) next.add(slot)
            // A day with no slots is not a plan; refuse the last removal.
            if (next.isEmpty()) it else it.copy(slots = next)
        }
    }

    fun setMealPrep(enabled: Boolean) {
        updatePreferences { it.copy(mealPrep = enabled) }
    }

    fun setBatchDays(days: Int) {
        updatePreferences { it.copy(batchDays = days.coerceIn(2, 7)) }
    }

    private fun updatePreferences(transform: (PlannerPreferences) -> PlannerPreferences) {
        val updated = transform(preferences.value)
        preferences.value = updated
        _state.update { current ->
            current.copy(
                preferences = updated,
                prepBatches = current.plan?.let { week ->
                    MealPlanRepository.prepBatches(week.days, updated.batchDays, week.weekStart)
                }.orEmpty(),
            )
        }
    }

    // -------------------------------------------------------------- generate

    fun generateWeek() {
        if (_state.value.generating) return
        val prefs = preferences.value
        val week = weekStart.value
        viewModelScope.launch {
            _state.update { it.copy(generating = true, message = null) }
            runCatching { repository.generateWeek(week, prefs) }
                .onSuccess { generated ->
                    // A new plan invalidates the old shopping quantities; keep
                    // manual rows, rebuild everything derived from the plan.
                    val grocery = runCatching {
                        groceryRepository.rebuildFromLatestPlan(keepManual = true)
                    }.getOrNull()
                    _state.update {
                        it.copy(
                            generating = false,
                            plan = generated,
                            prepBatches = MealPlanRepository.prepBatches(
                                generated.days,
                                prefs.batchDays,
                                generated.weekStart,
                            ),
                            message = generationMessage(generated, grocery),
                        )
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            generating = false,
                            message = "Could not generate the plan: ${error.message ?: "unknown error"}",
                        )
                    }
                }
        }
    }

    fun regenerateDay() {
        val day = _state.value.selectedDayIndex
        val week = weekStart.value
        val prefs = preferences.value
        if (_state.value.generating) return
        viewModelScope.launch {
            _state.update { it.copy(generating = true, message = null) }
            runCatching { repository.regenerateDay(week, day, prefs) }
                .onSuccess { updated ->
                    _state.update {
                        it.copy(
                            generating = false,
                            plan = updated,
                            prepBatches = updated?.let { plan ->
                                MealPlanRepository.prepBatches(plan.days, prefs.batchDays, plan.weekStart)
                            }.orEmpty(),
                            message = updated?.let { "Regenerated day ${day + 1}." }
                                ?: "Generate a plan first.",
                        )
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(generating = false, message = "Could not regenerate: ${error.message}")
                    }
                }
        }
    }

    private fun generationMessage(
        generated: PlannerWeek,
        grocery: GroceryRebuildResult?,
    ): String = buildString {
        append("Generated a 7-day ${generated.feasibility.name.lowercase()} plan.")
        if (generated.notes.isNotEmpty()) append(" Read the banner for solver notes.")
        if (grocery is GroceryRebuildResult.Rebuilt) {
            append(" Grocery list: ${grocery.items} item(s).")
        }
    }

    // ------------------------------------------------------------ slot edits

    fun openSlotEditor(dayIndex: Int, slot: MealSlot) {
        val day = _state.value.plan?.days?.getOrNull(dayIndex)
        val current = day?.meals?.firstOrNull { it.slot == slot }
        _state.update {
            it.copy(
                slotEditor = SlotEditorState(
                    dayIndex = dayIndex,
                    slot = slot,
                    currentRecipeId = current?.recipeId,
                    currentServings = current?.servings ?: 1.0,
                    loading = true,
                ),
            )
        }
        val prefs = preferences.value
        viewModelScope.launch {
            val candidates = runCatching { repository.candidateRecipes(prefs, slot) }
                .getOrDefault(emptyList())
            _state.update { state ->
                val editor = state.slotEditor
                if (editor == null || editor.dayIndex != dayIndex || editor.slot != slot) {
                    state
                } else {
                    state.copy(slotEditor = editor.copy(candidates = candidates, loading = false))
                }
            }
        }
    }

    fun dismissSlotEditor() = _state.update { it.copy(slotEditor = null) }

    fun assignRecipe(recipeId: String) {
        val editor = _state.value.slotEditor ?: return
        val week = weekStart.value
        viewModelScope.launch {
            val updated = runCatching {
                repository.assignSlot(week, editor.dayIndex, editor.slot, recipeId)
            }.getOrNull()
            _state.update {
                it.copy(
                    slotEditor = null,
                    plan = updated ?: it.plan,
                    prepBatches = updated?.let { plan ->
                        MealPlanRepository.prepBatches(
                            plan.days,
                            preferences.value.batchDays,
                            plan.weekStart,
                        )
                    }.orEmpty(),
                    message = updated?.let { "Slot updated." } ?: it.message,
                )
            }
        }
    }

    fun changeServings(dayIndex: Int, slot: MealSlot, delta: Double) {
        val day = _state.value.plan?.days?.getOrNull(dayIndex) ?: return
        val meal = day.meals.firstOrNull { it.slot == slot } ?: return
        val week = weekStart.value
        val target = (meal.servings + delta).coerceIn(0.25, 4.0)
        viewModelScope.launch {
            val updated = runCatching {
                repository.setServings(week, dayIndex, slot, target)
            }.getOrNull() ?: return@launch
            _state.update { current ->
                val editor = current.slotEditor
                current.copy(
                    plan = updated,
                    prepBatches = MealPlanRepository.prepBatches(
                        updated.days,
                        preferences.value.batchDays,
                        updated.weekStart,
                    ),
                    slotEditor = if (
                        editor != null && editor.dayIndex == dayIndex && editor.slot == slot
                    ) {
                        editor.copy(currentServings = target)
                    } else {
                        editor
                    },
                )
            }
        }
    }

    fun removeSlot(dayIndex: Int, slot: MealSlot) {
        val week = weekStart.value
        viewModelScope.launch {
            val updated = runCatching { repository.removeSlot(week, dayIndex, slot) }.getOrNull()
                ?: return@launch
            _state.update {
                it.copy(
                    slotEditor = null,
                    plan = updated,
                    prepBatches = MealPlanRepository.prepBatches(
                        updated.days,
                        preferences.value.batchDays,
                        updated.weekStart,
                    ),
                    message = "Removed ${slot.label.lowercase()} from day ${dayIndex + 1}.",
                )
            }
        }
    }

    // -------------------------------------------------------------- logging

    fun requestLogSlot(dayIndex: Int, slot: MealSlot) {
        val plan = _state.value.plan ?: return
        val meal = plan.days.getOrNull(dayIndex)?.meals?.firstOrNull { it.slot == slot }
            ?: return
        val key = loggedSlotKey(plan.weekStart, dayIndex, slot, meal.recipeId)
        if (key in _state.value.loggedKeys) {
            _state.update {
                it.copy(pendingRelog = LogTarget(dayIndex, slot, meal.recipeName))
            }
        } else {
            performLog(dayIndex, slot, allowDuplicate = false)
        }
    }

    fun confirmRelog() {
        val target = _state.value.pendingRelog ?: return
        _state.update { it.copy(pendingRelog = null) }
        performLog(target.dayIndex, target.slot, allowDuplicate = true)
    }

    fun dismissRelog() = _state.update { it.copy(pendingRelog = null) }

    fun logDay() {
        val week = weekStart.value
        val dayIndex = _state.value.selectedDayIndex
        viewModelScope.launch {
            val result = runCatching { repository.logDay(week, dayIndex) }
                .getOrElse { PlanLogResult.NoPlan }
            _state.update { it.copy(message = logMessage(result)) }
        }
    }

    private fun performLog(dayIndex: Int, slot: MealSlot, allowDuplicate: Boolean) {
        val week = weekStart.value
        val recipeName = _state.value.plan?.days?.getOrNull(dayIndex)
            ?.meals?.firstOrNull { it.slot == slot }?.recipeName
            ?: return
        viewModelScope.launch {
            val result = runCatching {
                repository.logSlot(week, dayIndex, slot, allowDuplicate)
            }.getOrElse { PlanLogResult.NoPlan }
            _state.update { state ->
                state.copy(
                    message = logMessage(result),
                    pendingRelog = if (result is PlanLogResult.AlreadyLogged && !allowDuplicate) {
                        LogTarget(dayIndex, slot, recipeName)
                    } else {
                        state.pendingRelog
                    },
                )
            }
        }
    }

    private fun logMessage(result: PlanLogResult): String = when (result) {
        is PlanLogResult.Logged -> if (result.slots == 1) {
            "Logged to the diary." + if (result.skipped > 0) " (Re-logged.)" else ""
        } else {
            "Logged ${result.slots} meal(s)" +
                (if (result.skipped > 0) ", skipped ${result.skipped} already logged." else ".")
        }
        is PlanLogResult.AlreadyLogged -> "This meal is already logged. Confirm to add it again."
        PlanLogResult.NoPlan -> "Generate a plan first."
        PlanLogResult.NoMeal -> "That slot is empty."
    }

    // --------------------------------------------------------------- library

    fun loadStarterRecipes() {
        if (_state.value.seeding) return
        viewModelScope.launch {
            _state.update { it.copy(seeding = true, message = null) }
            val result = runCatching { seeder.seedIfNeeded(force = true) }
                .getOrNull()
            _state.update {
                it.copy(
                    seeding = false,
                    message = when {
                        result == null -> "Could not load starter recipes."
                        result.missingFoodIds.isNotEmpty() ->
                            "Starter recipes need ${result.missingFoodIds.size} food row(s) that are missing."
                        result.inserted > 0 -> "Loaded ${result.inserted} starter recipes."
                        result.skipped > 0 -> "Starter recipes are already in your library."
                        else -> "Nothing to load."
                    },
                )
            }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    fun dismissEditorAndDialogs() = _state.update {
        it.copy(slotEditor = null, pendingRelog = null)
    }
}
