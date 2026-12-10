package com.voidstack.fitness.plans

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.database.mapper.RecipeModel
import com.voidstack.fitness.database.mapper.SavedMealModel
import com.voidstack.fitness.domain.plan.MealPlan
import com.voidstack.fitness.domain.plan.MealSlot
import com.voidstack.fitness.domain.plan.PlanDay
import com.voidstack.fitness.domain.plan.PlannedMeal
import com.voidstack.fitness.ui.components.EmptyState
import com.voidstack.fitness.ui.components.formatKcal
import com.voidstack.fitness.ui.components.formatNumber
import kotlinx.datetime.LocalDate

/**
 * Plans hub.
 *
 * Four pages share one scaffold: the week planner, the shopping list derived
 * from it, and the two libraries the plan is built from. Everything the planner
 * decides is visible — solver warnings are not swallowed, and a slot's logged
 * state is read back from the diary rather than inferred from a local flag.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlansScreen(
    onOpenSavedMeals: () -> Unit,
    onOpenRecipes: () -> Unit,
    viewModel: PlansViewModel = hiltViewModel(),
    groceryViewModel: GroceryListViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val grocery by groceryViewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var showPreferences by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }
    LaunchedEffect(grocery.message) {
        grocery.message?.let {
            snackbar.showSnackbar(it)
            groceryViewModel.consumeMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Plans") },
                actions = {
                    IconButton(onClick = { showPreferences = true }) {
                        Icon(Icons.Filled.Tune, contentDescription = "Plan preferences")
                    }
                    IconButton(
                        onClick = viewModel::generateWeek,
                        enabled = !state.generating,
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Generate weekly plan")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = PlansTab.entries.indexOf(state.tab)) {
                PlansTab.entries.forEach { tab ->
                    Tab(
                        selected = state.tab == tab,
                        onClick = { viewModel.setTab(tab) },
                        text = {
                            Text(
                                when (tab) {
                                    PlansTab.MEAL_PLAN -> "Meal Plan"
                                    PlansTab.GROCERY -> "Grocery"
                                    PlansTab.RECIPES -> "Recipes"
                                    PlansTab.SAVED_MEALS -> "Saved Meals"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }

            when (state.tab) {
                PlansTab.MEAL_PLAN -> MealPlanTab(
                    state = state,
                    onGenerate = viewModel::generateWeek,
                    onPreviousWeek = viewModel::previousWeek,
                    onNextWeek = viewModel::nextWeek,
                    onThisWeek = viewModel::thisWeek,
                    onSelectDay = viewModel::selectDay,
                    onRegenerateDay = viewModel::regenerateDay,
                    onLogDay = viewModel::logDay,
                    onLogSlot = viewModel::requestLogSlot,
                    onOpenSlot = viewModel::openSlotEditor,
                    onRemoveSlot = viewModel::removeSlot,
                    onServings = viewModel::changeServings,
                    onPreferences = { showPreferences = true },
                    onLoadStarterRecipes = viewModel::loadStarterRecipes,
                )

                PlansTab.GROCERY -> GroceryTab(
                    state = grocery,
                    onToggle = groceryViewModel::toggle,
                    onClearChecked = groceryViewModel::clearChecked,
                    onAdd = groceryViewModel::addManual,
                    onBeginEdit = groceryViewModel::beginEdit,
                    onSaveEdit = groceryViewModel::saveEdit,
                    onDelete = groceryViewModel::delete,
                    onCancelEdit = groceryViewModel::cancelEdit,
                    onRequestRebuild = groceryViewModel::requestRebuild,
                )

                PlansTab.RECIPES -> RecipesTab(
                    recipes = state.recipes,
                    seeding = state.seeding,
                    onOpenRecipes = onOpenRecipes,
                    onLoadStarterRecipes = viewModel::loadStarterRecipes,
                )

                PlansTab.SAVED_MEALS -> SavedMealsTab(
                    meals = state.savedMeals,
                    onOpenSavedMeals = onOpenSavedMeals,
                )
            }
        }
    }

    if (showPreferences) {
        PreferencesSheet(
            preferences = state.preferences,
            onDismiss = { showPreferences = false },
            onStyle = viewModel::applyStyle,
            onToggleAllergen = viewModel::toggleAllergen,
            onMaxPrep = viewModel::setMaxPrepMinutes,
            onToggleSlot = viewModel::toggleSlot,
            onMealPrep = viewModel::setMealPrep,
            onBatchDays = viewModel::setBatchDays,
        )
    }

    state.slotEditor?.let { editor ->
        SlotEditorSheet(
            state = editor,
            onDismiss = viewModel::dismissSlotEditor,
            onAssign = viewModel::assignRecipe,
            onServings = { delta ->
                viewModel.changeServings(editor.dayIndex, editor.slot, delta)
            },
            onRemove = { viewModel.removeSlot(editor.dayIndex, editor.slot) },
        )
    }

    state.pendingRelog?.let { target ->
        AlertDialog(
            onDismissRequest = viewModel::dismissRelog,
            title = { Text("Already logged") },
            text = {
                Text(
                    "${target.recipeName} was already logged for ${target.slot.label.lowercase()} " +
                        "on day ${target.dayIndex + 1}. Add it again?",
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmRelog) { Text("Log again") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissRelog) { Text("Cancel") }
            },
        )
    }

    if (grocery.confirmingRebuild) {
        AlertDialog(
            onDismissRequest = groceryViewModel::dismissRebuild,
            title = { Text("Rebuild grocery list") },
            text = {
                Text(
                    "Generated items will match the current plan. Keep the " +
                        "${grocery.manualCount} item(s) you added by hand?",
                )
            },
            confirmButton = {
                TextButton(onClick = groceryViewModel::rebuildKeepingManual) {
                    Text("Keep manual items")
                }
            },
            dismissButton = {
                Column {
                    TextButton(onClick = groceryViewModel::rebuildClearingManual) {
                        Text("Clear all")
                    }
                    TextButton(onClick = groceryViewModel::dismissRebuild) { Text("Cancel") }
                }
            },
        )
    }
}

// ---------------------------------------------------------------- meal plan

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MealPlanTab(
    state: PlansUiState,
    onGenerate: () -> Unit,
    onPreviousWeek: () -> Unit,
    onNextWeek: () -> Unit,
    onThisWeek: () -> Unit,
    onSelectDay: (Int) -> Unit,
    onRegenerateDay: () -> Unit,
    onLogDay: () -> Unit,
    onLogSlot: (Int, MealSlot) -> Unit,
    onOpenSlot: (Int, MealSlot) -> Unit,
    onRemoveSlot: (Int, MealSlot) -> Unit,
    onServings: (Int, MealSlot, Double) -> Unit,
    onPreferences: () -> Unit,
    onLoadStarterRecipes: () -> Unit,
) {
    val plan = state.plan
    val day = plan?.days?.getOrNull(state.selectedDayIndex)
    val dates = weekDates(state.weekStart)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            WeekHeader(
                weekStart = state.weekStart,
                selectedDate = dates.getOrNull(state.selectedDayIndex),
                onPrevious = onPreviousWeek,
                onNext = onNextWeek,
                onThisWeek = onThisWeek,
            )
        }

        if (plan == null) {
            item {
                EmptyState(
                    title = "No plan for this week",
                    message = "Generate a week from your recipe library and per-day goals, " +
                        "then swap, scale or log any meal.",
                    icon = { Icon(Icons.Filled.LocalFireDepartment, contentDescription = null) },
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onGenerate, enabled = !state.generating) {
                        Text(if (state.generating) "Generating…" else "Generate weekly plan")
                    }
                    OutlinedButton(onClick = onPreferences) { Text("Preferences") }
                }
            }
            if (state.recipes.isEmpty()) {
                item {
                    OutlinedButton(onClick = onLoadStarterRecipes, enabled = !state.seeding) {
                        Text(if (state.seeding) "Loading…" else "Load starter recipes")
                    }
                }
            }
            return@LazyColumn
        }

        item {
            WeeklySummaryCard(plan = plan)
        }

        if (plan.hasWarnings) {
            item { SolverNotice(plan) }
        }

        item {
            DayStrip(
                dates = dates,
                plan = plan,
                selected = state.selectedDayIndex,
                onSelect = onSelectDay,
            )
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onGenerate, enabled = !state.generating) {
                    Text(if (state.generating) "Working…" else "Regenerate week")
                }
                OutlinedButton(onClick = onRegenerateDay, enabled = !state.generating) {
                    Text("Re-roll day")
                }
                OutlinedButton(onClick = onLogDay) { Text("Log day") }
            }
        }

        if (day != null) {
            item { DayTargetsCard(day) }

            item {
                Text(
                    "Day ${state.selectedDayIndex + 1} · ${day.meals.size} meal(s)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            val slots = state.preferences.orderedSlots.ifEmpty { MealSlot.entries.toList() }
            slots.forEach { slot ->
                item(key = "slot-${slot.name}") {
                    val meal = day.meals.firstOrNull { it.slot == slot }
                    SlotCard(
                        slot = slot,
                        meal = meal,
                        logged = meal != null && loggedSlotKey(
                            plan.weekStart,
                            state.selectedDayIndex,
                            slot,
                            meal.recipeId,
                        ) in state.loggedKeys,
                        onOpen = { onOpenSlot(state.selectedDayIndex, slot) },
                        onRemove = { onRemoveSlot(state.selectedDayIndex, slot) },
                        onLog = { onLogSlot(state.selectedDayIndex, slot) },
                        onServings = { delta ->
                            onServings(state.selectedDayIndex, slot, delta)
                        },
                    )
                }
            }

            if (state.preferences.mealPrep && state.prepBatches.isNotEmpty()) {
                item { MealPrepCard(state.prepBatches) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WeekHeader(
    weekStart: LocalDate,
    selectedDate: LocalDate?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onThisWeek: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onPrevious) {
            Icon(Icons.Filled.Remove, contentDescription = "Previous week")
        }
        Column(Modifier.weight(1f)) {
            Text(
                "${weekStart.shortLabel()} – ${weekStart.plusDays(6).shortLabel()}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                selectedDate?.let { "Selected ${it.shortLabel()}" } ?: "Week plan",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onThisWeek) { Text("This week") }
        IconButton(onClick = onNext) {
            Icon(Icons.Filled.Add, contentDescription = "Next week")
        }
    }
}

@Composable
private fun WeeklySummaryCard(plan: PlannerWeek) {
    val days = plan.days
    val avgPlanned = if (days.isEmpty()) 0.0 else days.sumOf { it.totals.caloriesKcal } / days.size
    val avgTarget = if (days.isEmpty()) 0.0 else days.sumOf { it.calorieTarget } / days.size
    val protein = days.sumOf { it.totals.proteinG }
    val carbs = days.sumOf { it.totals.carbsG }
    val fat = days.sumOf { it.totals.fatG }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Weekly plan",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                FeasibilityChip(plan.feasibility)
            }
            Text(
                "${formatKcal(avgPlanned)} / ${formatKcal(avgTarget)} kcal average per day",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Week totals · P ${formatKcal(protein)} g · C ${formatKcal(carbs)} g · " +
                    "F ${formatKcal(fat)} g",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FeasibilityChip(feasibility: MealPlan.Feasibility) {
    val label = when (feasibility) {
        MealPlan.Feasibility.OPTIMAL -> "Optimal"
        MealPlan.Feasibility.GOOD -> "Good"
        MealPlan.Feasibility.ACCEPTABLE -> "Acceptable"
        MealPlan.Feasibility.PARTIAL -> "Partial"
    }
    Surface(
        shape = CircleShape,
        color = if (feasibility == MealPlan.Feasibility.PARTIAL) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun SolverNotice(plan: PlannerWeek) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(
                Icons.Filled.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (plan.isPartial) {
                        "Partial plan — some targets were not fully met."
                    } else {
                        "Solver note"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                plan.notes.forEach { note ->
                    Text(
                        "• $note",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun DayStrip(
    dates: List<LocalDate>,
    plan: PlannerWeek,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        dates.forEachIndexed { index, date ->
            val day = plan.days.getOrNull(index)
            val active = index == selected
            Card(
                onClick = { onSelect(index) },
                colors = CardDefaults.cardColors(
                    containerColor = if (active) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        date.dayOfWeek.name.take(3),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (active) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Text(
                        date.dayOfMonth.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (active) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                    Text(
                        day?.let { formatKcal(it.totals.caloriesKcal) } ?: "—",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (active) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun DayTargetsCard(day: PlanDay) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Planned vs target",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            MacroProgress(
                label = "Calories",
                displayed = "${formatKcal(day.totals.caloriesKcal)} / " +
                    "${formatKcal(day.calorieTarget)} kcal",
                fraction = fraction(day.totals.caloriesKcal, day.calorieTarget),
            )
            MacroProgress(
                label = "Protein",
                displayed = "${formatNumber(day.totals.proteinG)} / " +
                    "${formatNumber(day.proteinTarget)} g",
                fraction = fraction(day.totals.proteinG, day.proteinTarget),
            )
            MacroProgress(
                label = "Carbs",
                displayed = "${formatNumber(day.totals.carbsG)} / " +
                    "${formatNumber(day.carbTarget)} g",
                fraction = fraction(day.totals.carbsG, day.carbTarget),
            )
            MacroProgress(
                label = "Fat",
                displayed = "${formatNumber(day.totals.fatG)} / " +
                    "${formatNumber(day.fatTarget)} g",
                fraction = fraction(day.totals.fatG, day.fatTarget),
            )
        }
    }
}

@Composable
private fun MacroProgress(label: String, displayed: String, fraction: Float) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row {
            Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            Text(displayed, style = MaterialTheme.typography.labelMedium)
        }
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun fraction(value: Double, target: Double): Float =
    if (target <= 0.0) 0f else (value / target).coerceIn(0.0, 1.0).toFloat()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SlotCard(
    slot: MealSlot,
    meal: PlannedMeal?,
    logged: Boolean,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    onLog: () -> Unit,
    onServings: (Double) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    slot.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                if (logged) {
                    AssistChip(
                        onClick = onLog,
                        label = { Text("Logged") },
                        leadingIcon = {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }
            }

            if (meal == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "No meal planned",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onOpen) { Text("Add recipe") }
                }
            } else {
                Text(
                    meal.recipeName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "${formatNumber(meal.servings, 2)}× serving",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(onClick = { onServings(-0.25) }) {
                        Icon(Icons.Filled.Remove, contentDescription = "Decrease servings")
                    }
                    Text(
                        formatNumber(meal.servings, 2),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    IconButton(onClick = { onServings(0.25) }) {
                        Icon(Icons.Filled.Add, contentDescription = "Increase servings")
                    }
                    Box(Modifier.weight(1f))
                    IconButton(onClick = onOpen) {
                        Icon(Icons.Filled.SwapHoriz, contentDescription = "Swap recipe")
                    }
                    IconButton(onClick = onLog) {
                        Icon(Icons.Filled.Check, contentDescription = "Log to diary")
                    }
                    IconButton(onClick = onRemove) {
                        Icon(Icons.Filled.Delete, contentDescription = "Remove from plan")
                    }
                }
            }
        }
    }
}

@Composable
private fun MealPrepCard(batches: List<PrepBatch>) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "Meal prep",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            batches.groupBy { it.prepOn }.forEach { (prepOn, rows) ->
                Text(
                    "Prep on ${prepOn.shortLabel()} (${rows.first().windowLabel})",
                    style = MaterialTheme.typography.labelMedium,
                )
                rows.forEach { batch ->
                    Text(
                        "Prep ${formatServings(batch.servings)} servings of " +
                            "${batch.recipeName} on ${prepOn.dayOfWeek.name.take(3)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

// ----------------------------------------------------------------- grocery

@Composable
private fun GroceryTab(
    state: GroceryUiState,
    onToggle: (String, Boolean) -> Unit,
    onClearChecked: () -> Unit,
    onAdd: (String, String) -> Unit,
    onBeginEdit: (GroceryEntry) -> Unit,
    onSaveEdit: (String, String, String) -> Unit,
    onDelete: (GroceryEntry) -> Unit,
    onCancelEdit: () -> Unit,
    onRequestRebuild: () -> Unit,
) {
    var adding by remember { mutableStateOf(false) }

    if (adding) {
        GroceryItemDialog(
            title = "Add item",
            initialName = "",
            initialQuantity = "",
            onDismiss = { adding = false },
            onConfirm = { name, quantity ->
                onAdd(name, quantity)
                adding = false
            },
        )
    }
    state.editing?.let { item ->
        GroceryItemDialog(
            title = "Edit item",
            initialName = item.name,
            initialQuantity = item.display,
            onDismiss = onCancelEdit,
            onConfirm = { name, quantity ->
                onSaveEdit(item.id, name, quantity)
            },
            onDelete = { onDelete(item) },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.ShoppingCart, contentDescription = null)
                        Text(
                            " Shopping list",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Box(Modifier.weight(1f))
                        Text(
                            "${state.checkedCount}/${state.items.size}",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { adding = true }, enabled = !state.busy) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Text(" Add item", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onRequestRebuild,
                            enabled = !state.busy,
                        ) {
                            Text(if (state.busy) "Building…" else "Rebuild")
                        }
                        if (state.hasChecked) {
                            TextButton(onClick = onClearChecked) { Text("Clear checked") }
                        }
                    }
                }
            }
        }

        if (state.items.isEmpty()) {
            item {
                EmptyState(
                    title = "Nothing on the list",
                    message = "Generate a weekly plan, then rebuild the grocery list from it. " +
                        "Manual items you add are preserved.",
                )
            }
        }

        state.grouped.forEach { (aisle, rows) ->
            item(key = "aisle-$aisle") {
                Text(
                    aisle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            items(rows, key = { it.id }) { item ->
                GroceryRow(
                    item = item,
                    onToggle = { onToggle(item.id, !item.checked) },
                    onEdit = { onBeginEdit(item) },
                    onDelete = { onDelete(item) },
                )
            }
        }
    }
}

@Composable
private fun GroceryRow(
    item: GroceryEntry,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onToggle) {
                Icon(
                    if (item.checked) Icons.Filled.CheckCircle else Icons.Filled.Add,
                    contentDescription = if (item.checked) "Uncheck" else "Check",
                    tint = if (item.checked) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (item.checked) TextDecoration.LineThrough else null,
                )
                Text(
                    buildString {
                        append(item.display)
                        if (item.manual) append(" · added by you")
                        if (item.unresolved) append(" · check quantity")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (item.sourceRecipes.isNotEmpty()) {
                    Text(
                        item.sourceRecipes.joinToString(", "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Filled.Edit, contentDescription = "Edit ${item.name}")
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete ${item.name}")
            }
        }
    }
}

@Composable
private fun GroceryItemDialog(
    title: String,
    initialName: String,
    initialQuantity: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    var name by remember(initialName, initialQuantity) { mutableStateOf(initialName) }
    var quantity by remember(initialName, initialQuantity) { mutableStateOf(initialQuantity) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Item") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = quantity,
                    onValueChange = { quantity = it },
                    label = { Text("Quantity (e.g. 2 lb, 1 pack)") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name, quantity) }, enabled = name.isNotBlank()) {
                Text("Save")
            }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) { Text("Delete") }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

// ---------------------------------------------------------------- libraries

@Composable
private fun RecipesTab(
    recipes: List<RecipeModel>,
    seeding: Boolean,
    onOpenRecipes: () -> Unit,
    onLoadStarterRecipes: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Recipe library",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "${recipes.size} recipe(s) available to the planner. Author new ones " +
                            "or edit any that you own.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(onClick = onOpenRecipes) {
                        Icon(Icons.Filled.MenuBook, contentDescription = null)
                        Text(" Open recipes")
                    }
                }
            }
        }
        if (recipes.isEmpty()) {
            item {
                EmptyState(
                    title = "No recipes yet",
                    message = "Load the starter library or build your own from the food catalogue.",
                )
            }
            item {
                OutlinedButton(onClick = onLoadStarterRecipes, enabled = !seeding) {
                    Text(if (seeding) "Loading…" else "Load starter recipes")
                }
            }
        } else {
            items(recipes, key = { it.id }) { recipe ->
                Card(onClick = onOpenRecipes, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                recipe.name,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            if (!recipe.isUserCreated) {
                                Text(
                                    "starter",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        Text(
                            "${formatKcal(recipe.perServing.caloriesKcal)} kcal · " +
                                "${formatNumber(recipe.perServing.proteinG)} g protein · " +
                                "${recipe.prepMinutes} min",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            recipe.mealSlots.joinToString(", ") { it.label } +
                                if (recipe.planTags.isNotEmpty()) {
                                    " · " + recipe.planTags.joinToString(", ") {
                                        it.name.replace('_', '-').lowercase()
                                    }
                                } else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedMealsTab(
    meals: List<SavedMealModel>,
    onOpenSavedMeals: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Saved meals",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "Templates you logged before, ready to log again with a multiplier.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(onClick = onOpenSavedMeals) {
                        Icon(Icons.Filled.Restaurant, contentDescription = null)
                        Text(" Open saved meals")
                    }
                }
            }
        }
        if (meals.isEmpty()) {
            item {
                EmptyState(
                    title = "Nothing saved yet",
                    message = "Open the diary, tap a meal's menu and save it as a template.",
                )
            }
        } else {
            items(meals, key = { it.id }) { meal ->
                Card(onClick = onOpenSavedMeals, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(meal.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${formatKcal(meal.nutrients.caloriesKcal)} kcal · " +
                                    "${meal.itemCount} item(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(Icons.Filled.Restaurant, contentDescription = null)
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------- preferences

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreferencesSheet(
    preferences: PlannerPreferences,
    onDismiss: () -> Unit,
    onStyle: (String) -> Unit,
    onToggleAllergen: (String) -> Unit,
    onMaxPrep: (Int?) -> Unit,
    onToggleSlot: (MealSlot) -> Unit,
    onMealPrep: (Boolean) -> Unit,
    onBatchDays: (Int) -> Unit,
) {
    val selectedStyle = when {
        com.voidstack.fitness.domain.plan.PlanTag.HIGH_PROTEIN in preferences.requiredTags ->
            "High-Protein"
        com.voidstack.fitness.domain.plan.PlanTag.LOW_CARB in preferences.requiredTags ->
            "Low-Carb"
        preferences.diet == com.voidstack.fitness.domain.plan.DietPreference.VEGETARIAN ->
            "Vegetarian"
        preferences.diet == com.voidstack.fitness.domain.plan.DietPreference.EGGITARIAN ->
            "Eggitarian"
        preferences.diet == com.voidstack.fitness.domain.plan.DietPreference.VEGAN -> "Vegan"
        else -> "Omnivore"
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "Plan preferences",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            item {
                Text("Diet style", style = MaterialTheme.typography.titleSmall)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PlannerPreferences.STYLES.forEach { style ->
                        FilterChip(
                            selected = selectedStyle == style,
                            onClick = { onStyle(style) },
                            label = { Text(style) },
                        )
                    }
                }
            }
            item {
                Text("Exclude allergens", style = MaterialTheme.typography.titleSmall)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PlannerPreferences.ALLERGENS.forEach { allergen ->
                        FilterChip(
                            selected = allergen in preferences.excludedAllergens,
                            onClick = { onToggleAllergen(allergen) },
                            label = { Text(allergen.replaceFirstChar { it.uppercase() }) },
                        )
                    }
                }
            }
            item {
                Text("Maximum prep time", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(null, 10, 15, 20, 30).forEach { minutes ->
                        FilterChip(
                            selected = preferences.maxPrepMinutes == minutes,
                            onClick = { onMaxPrep(minutes) },
                            label = { Text(minutes?.let { "≤ $it min" } ?: "Any") },
                        )
                    }
                }
            }
            item {
                Text("Meals per day", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MealSlot.entries.forEach { slot ->
                        FilterChip(
                            selected = slot in preferences.slots,
                            onClick = { onToggleSlot(slot) },
                            label = { Text(slot.label) },
                        )
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Meal prep mode", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Cook once, eat across a batch window. Servings totals appear on " +
                                "the plan.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = preferences.mealPrep, onCheckedChange = onMealPrep)
                }
            }
            if (preferences.mealPrep) {
                item {
                    Text("Batch length", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(2, 3, 4, 5, 7).forEach { days ->
                            FilterChip(
                                selected = preferences.batchDays == days,
                                onClick = { onBatchDays(days) },
                                label = { Text("$days days") },
                            )
                        }
                    }
                }
            }
            item {
                HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Button(onClick = onDismiss) { Text("Done") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SlotEditorSheet(
    state: SlotEditorState,
    onDismiss: () -> Unit,
    onAssign: (String) -> Unit,
    onServings: (Double) -> Unit,
    onRemove: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "${state.slot.label} · day ${state.dayIndex + 1}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            if (state.currentRecipeId != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Current servings",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { onServings(-0.25) }) {
                        Icon(Icons.Filled.Remove, contentDescription = "Decrease")
                    }
                    Text(
                        formatNumber(state.currentServings, 2),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    IconButton(onClick = { onServings(0.25) }) {
                        Icon(Icons.Filled.Add, contentDescription = "Increase")
                    }
                }
                OutlinedButton(onClick = onRemove, modifier = Modifier.fillMaxWidth()) {
                    Text("Remove from this slot")
                }
                HorizontalDivider()
            }
            Text(
                if (state.currentRecipeId == null) "Choose a recipe" else "Swap with",
                style = MaterialTheme.typography.titleSmall,
            )
            if (state.loading) {
                Row(
                    Modifier.fillMaxWidth().padding(24.dp),
                    horizontalArrangement = Arrangement.Center,
                ) { CircularProgressIndicator() }
            } else if (state.candidates.isEmpty()) {
                Text(
                    "No recipes match the current filters. Loosen diet or allergens in Preferences.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(state.candidates, key = { it.id }) { recipe ->
                        Card(
                            onClick = { onAssign(recipe.id) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = if (recipe.id == state.currentRecipeId) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                            ),
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(
                                    recipe.name,
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    "${formatKcal(recipe.perServing.caloriesKcal)} kcal · " +
                                        "P ${formatNumber(recipe.perServing.proteinG)} · " +
                                        "${recipe.prepMinutes} min",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            Box(Modifier.padding(bottom = 24.dp))
        }
    }
}

private fun LocalDate.plusDays(days: Int): LocalDate =
    kotlinx.datetime.LocalDate.fromEpochDays(toEpochDays() + days)

/** "4" for whole servings, "4.5" when a batch really is a half portion. */
private fun formatServings(servings: Double): String =
    if (servings == servings.toInt().toDouble()) {
        servings.toInt().toString()
    } else {
        "%.1f".format(servings)
    }
