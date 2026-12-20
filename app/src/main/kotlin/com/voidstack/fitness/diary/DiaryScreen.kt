package com.voidstack.fitness.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.database.mapper.DiaryEntryModel
import com.voidstack.fitness.diary.model.DiaryMealSection
import com.voidstack.fitness.goals.DEFAULT_MEALS
import com.voidstack.fitness.onboarding.toUtcLocalDate
import com.voidstack.fitness.ui.components.NumericTextField
import com.voidstack.fitness.ui.components.formatKcal
import com.voidstack.fitness.ui.components.formatNumber
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.Instant

/**
 * The food diary.
 *
 * Layout mirrors the mental model users already have: a date bar, then one
 * collapsible card per meal, each with its own calorie progress. Tapping an
 * entry opens its actions rather than navigating away, because the most common
 * diary operations (fix a time, move a meal, delete a mistake) are all one-tap
 * corrections, not a new destination.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiaryScreen(
    onAddFood: (meal: String, date: String) -> Unit,
    onQuickAdd: (meal: String, date: String) -> Unit,
    onScanBarcode: (meal: String, date: String) -> Unit,
    onOpenDayGoals: (date: String) -> Unit,
    onCopyDay: () -> Unit,
    onOpenExercise: (date: String) -> Unit = {},
    viewModel: DiaryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showDatePicker by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        state.message?.let { msg ->
            snackbar.showSnackbar(msg.text)
            viewModel.consumeMessage()
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            DateBar(
                date = state.date,
                isToday = state.isToday,
                onPrevious = viewModel::previousDay,
                onNext = viewModel::nextDay,
                onToday = viewModel::today,
                onPickDate = { showDatePicker = true },
            )

            state.day?.let { day ->
                DaySummaryStrip(day.consumedKcal, day.remainingKcal, state.date) {
                    onOpenDayGoals(state.date.toString())
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                androidx.compose.material3.OutlinedButton(
                    onClick = onCopyDay,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Filled.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Copy day")
                }
                androidx.compose.material3.OutlinedButton(
                    onClick = { viewModel.copyDayToTomorrow() },
                    modifier = Modifier.weight(1f),
                ) { Text("→ Tomorrow") }
                androidx.compose.material3.OutlinedButton(
                    onClick = { onOpenExercise(state.date.toString()) },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Filled.DirectionsRun,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Exercise")
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val meals = state.day?.meals ?: DEFAULT_MEALS.map { name ->
                    DiaryMealSection(
                        name = name,
                        entries = emptyList(),
                        summary = com.voidstack.fitness.domain.calc.MealSummary(
                            mealName = name,
                            nutrients = com.voidstack.fitness.domain.model.Nutrients.EMPTY,
                            target = null,
                            entryCount = 0,
                        ),
                        caloriesTarget = 0.0,
                    )
                }
                items(meals, key = { it.name }) { section ->
                    MealCard(
                        section = section,
                        onAddFood = { onAddFood(section.name, state.date.toString()) },
                        onQuickAdd = { onQuickAdd(section.name, state.date.toString()) },
                        onScan = { onScanBarcode(section.name, state.date.toString()) },
                        onDeleteEntry = viewModel::deleteEntry,
                        onRetime = viewModel::retimeEntry,
                        onMove = viewModel::moveEntry,
                        onClearMeal = { viewModel.clearMeal(section.name) },
                    )
                }
                item { Spacer(Modifier.height(80.dp)) }
            }
        }
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = state.date.toEpochDays() * 86_400_000L,
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { viewModel.setDate(it.toUtcLocalDate()) }
                    showDatePicker = false
                }) { Text("Go") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Cancel") } },
        ) { DatePicker(state = pickerState) }
    }
}

@Composable
private fun DateBar(
    date: LocalDate,
    isToday: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    onPickDate: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onPrevious) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Previous day")
        }
        Column(
            modifier = Modifier.weight(1f).clickable(onClick = onPickDate),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = if (isToday) "Today" else dayLabel(date),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                date.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onNext) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Next day")
        }
        IconButton(onClick = onPickDate) {
            Icon(Icons.Filled.CalendarMonth, contentDescription = "Pick a date")
        }
        if (!isToday) {
            TextButton(onClick = onToday) { Text("Today") }
        }
    }
}

private fun dayLabel(date: LocalDate): String = date.dayOfWeek.name.lowercase()
    .replaceFirstChar { it.uppercase() }

@Composable
private fun DaySummaryStrip(consumed: Int, remaining: Int, date: LocalDate, onGoal: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text("Eaten", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(formatKcal(consumed.toDouble()), style = MaterialTheme.typography.titleMedium)
        }
        Column(Modifier.weight(1f)) {
            Text("Remaining", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                formatKcal(remaining.toDouble()),
                style = MaterialTheme.typography.titleMedium,
                color = if (remaining < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
        }
        TextButton(onClick = onGoal) { Text("Goals") }
    }
}

@Composable
private fun MealCard(
    section: DiaryMealSection,
    onAddFood: () -> Unit,
    onQuickAdd: () -> Unit,
    onScan: () -> Unit,
    onDeleteEntry: (DiaryEntryModel) -> Unit,
    onRetime: (DiaryEntryModel, Int, Int) -> Unit,
    onMove: (DiaryEntryModel, String) -> Unit,
    onClearMeal: () -> Unit,
) {
    var expanded by rememberSaveable(section.name) { mutableStateOf(true) }
    var menuOpen by remember { mutableStateOf(false) }

    Card {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(section.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${formatKcal(section.summary.nutrients.caloriesKcal)} kcal" +
                            if (section.caloriesTarget > 0) " of ${formatKcal(section.caloriesTarget)}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (section.overTarget) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Meal actions")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Clear meal") },
                        onClick = { menuOpen = false; onClearMeal() },
                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                    )
                    DropdownMenuItem(
                        text = { Text("Scan barcode") },
                        onClick = { menuOpen = false; onScan() },
                    )
                    DropdownMenuItem(
                        text = { Text("Quick add calories") },
                        onClick = { menuOpen = false; onQuickAdd() },
                    )
                }
            }

            if (section.caloriesTarget > 0) {
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { section.progress.toFloat() },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    color = if (section.overTarget) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(Modifier.padding(vertical = 4.dp)) {
                    if (section.entries.isEmpty()) {
                        Text(
                            "Nothing logged",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    } else {
                        section.entries.forEach { entry ->
                            EntryRow(
                                entry = entry,
                                onDelete = { onDeleteEntry(entry) },
                                onRetime = { h, m -> onRetime(entry, h, m) },
                                onMove = { meal -> onMove(entry, meal) },
                            )
                        }
                    }
                    Row(Modifier.padding(horizontal = 8.dp)) {
                        TextButton(onClick = onAddFood) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add food")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EntryRow(
    entry: DiaryEntryModel,
    onDelete: () -> Unit,
    onRetime: (Int, Int) -> Unit,
    onMove: (String) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var timeDialog by remember { mutableStateOf(false) }
    var moveDialog by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = entry.foodName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                buildString {
                    append(timeLabel(entry.timestamp))
                    if (entry.quantity > 0) {
                        append(" · ")
                        append(formatNumber(entry.quantity, 1))
                        append(' ')
                        append(entry.unit)
                    }
                    if (entry.isQuickAdd) append(" · quick add")
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                formatKcal(entry.nutrients.caloriesKcal),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                "P ${formatNumber(entry.nutrients.proteinG)} · C ${formatNumber(entry.nutrients.carbsG)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = { menuOpen = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = "Entry actions")
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text("Edit time") },
                onClick = { menuOpen = false; timeDialog = true },
                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
            )
            DropdownMenuItem(
                text = { Text("Move to meal") },
                onClick = { menuOpen = false; moveDialog = true },
                leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
            )
            DropdownMenuItem(
                text = { Text("Delete") },
                onClick = { menuOpen = false; onDelete() },
                leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
            )
        }
    }

    if (timeDialog) {
        TimeDialog(
            current = entry.timestamp,
            onDismiss = { timeDialog = false },
            onConfirm = { h, m -> onRetime(h, m); timeDialog = false },
        )
    }

    if (moveDialog) {
        AlertDialog(
            onDismissRequest = { moveDialog = false },
            title = { Text("Move to") },
            text = {
                Column {
                    DEFAULT_MEALS.forEach { meal ->
                        TextButton(
                            onClick = { onMove(meal); moveDialog = false },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(meal, modifier = Modifier.fillMaxWidth()) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { moveDialog = false }) { Text("Cancel") } },
        )
    }
}

private fun timeLabel(timestamp: Long): String {
    if (timestamp <= 0L) return "no time"
    val local = Instant.fromEpochMilliseconds(timestamp)
        .toLocalDateTime(TimeZone.currentSystemDefault())
    return "%02d:%02d".format(local.hour, local.minute)
}

@Composable
private fun TimeDialog(
    current: Long,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit,
) {
    val local = Instant.fromEpochMilliseconds(if (current > 0) current else System.currentTimeMillis())
        .toLocalDateTime(TimeZone.currentSystemDefault())
    var hour by remember { mutableStateOf(local.hour.toString()) }
    var minute by remember { mutableStateOf(local.minute.toString()) }
    val hourError = when {
        hour.isBlank() -> "Required"
        hour.toIntOrNull() !in 0..23 -> "0–23"
        else -> null
    }
    val minuteError = when {
        minute.isBlank() -> "Required"
        minute.toIntOrNull() !in 0..59 -> "0–59"
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Time eaten") },
        text = {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NumericTextField(
                    value = hour,
                    onValueChange = { hour = it.filter(Char::isDigit).take(2) },
                    label = "Hour",
                    keyboardType = KeyboardType.Number,
                    isError = hourError != null,
                    supportingText = hourError,
                    modifier = Modifier.weight(1f),
                )
                NumericTextField(
                    value = minute,
                    onValueChange = { minute = it.filter(Char::isDigit).take(2) },
                    label = "Minute",
                    keyboardType = KeyboardType.Number,
                    isError = minuteError != null,
                    supportingText = minuteError,
                    modifier = Modifier.weight(1f),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val h = hour.toIntOrNull()
                    val m = minute.toIntOrNull()
                    if (h != null && m != null && hourError == null && minuteError == null) {
                        onConfirm(h, m)
                    }
                },
                enabled = hourError == null && minuteError == null,
            ) { Text("Set") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
