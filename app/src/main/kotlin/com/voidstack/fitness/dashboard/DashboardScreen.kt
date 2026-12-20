@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.voidstack.fitness.dashboard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.LocalDrink
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.ui.components.CalorieRing
import com.voidstack.fitness.ui.components.NumericTextField
import com.voidstack.fitness.ui.components.formatKcal
import com.voidstack.fitness.ui.components.formatNumber
import com.voidstack.fitness.ui.components.formatSigned
import kotlinx.datetime.LocalDate

/**
 * The Dashboard.
 *
 * One screen that answers "how am I doing today" in a single glance down the
 * page: the calorie ring, the macro/limit bars for the active preset, then the
 * small body widgets (water, weight, streak). Every number here comes from the
 * same [DashboardState] so nothing on screen can contradict anything else.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    onOpenDiary: (LocalDate) -> Unit,
    onAddWeight: () -> Unit,
    onOpenExercise: () -> Unit = {},
    onOpenFasting: () -> Unit = {},
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showWaterDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Today", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        state.date.toString(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.streakDays > 0) {
                    // A badge, not a control: an empty-click chip would look
                    // tappable and do nothing.
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Filled.Whatshot,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("${state.streakDays} day streak")
                        }
                    }
                }
            }
        }

        item {
            Card {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val summary = state.day?.summary
                    CalorieRing(
                        progress = (summary?.ringProgress ?: 0.0).toFloat(),
                        remainingLabel = formatKcal(state.remainingKcal.toDouble()),
                        caption = if (state.overBudget) {
                            "kcal over budget"
                        } else {
                            "kcal remaining"
                        },
                        overBudget = state.overBudget,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        RingMetric("Base goal", formatKcal(state.baseGoal.toDouble()))
                        RingMetric("Food", formatKcal(state.consumedKcal.toDouble()))
                        RingMetric(
                            "Exercise",
                            if (state.exerciseKcal > 0) formatKcal(state.exerciseKcal) else "0",
                        )
                    }
                    TextButton(onClick = { onOpenDiary(state.date) }) {
                        Text("Open diary")
                    }
                }
            }
        }

        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DashboardPresetUi.entries.forEach { preset ->
                    FilterChip(
                        selected = state.preset == preset,
                        onClick = { viewModel.setPreset(preset) },
                        label = { Text(preset.label) },
                    )
                }
            }
        }

        items(state.bars, key = { it.label }) { bar ->
            NutrientRow(bar)
        }

        item { WaterCard(state, onAdd = viewModel::addWater, onUndo = viewModel::undoWater, onOpen = { showWaterDialog = true }) }

        item { WeightCard(state, onAddWeight = onAddWeight) }

        item { ExerciseCard(state.exerciseKcal, onOpenExercise) }

        item { FastingCard(state.activeFast, onOpenFasting) }

        item { Spacer(Modifier.height(48.dp)) }
    }

    if (showWaterDialog) {
        WaterGoalDialog(
            current = state.waterGoalMl,
            onDismiss = { showWaterDialog = false },
            onConfirm = {
                viewModel.setWaterGoal(it)
                showWaterDialog = false
            },
        )
    }
}

@Composable
private fun RingMetric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NutrientRow(bar: DashboardBar) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(bar.label, style = MaterialTheme.typography.labelLarge)
            Text(
                "${formatNumber(bar.consumed)} / ${formatNumber(bar.target)} ${bar.unit}",
                style = MaterialTheme.typography.labelMedium,
                color = if (bar.over) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        androidx.compose.material3.LinearProgressIndicator(
            progress = { bar.progress.toFloat() },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            color = when {
                bar.over -> MaterialTheme.colorScheme.error
                bar.isLimit -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.primary
            },
        )
    }
}

@Composable
private fun WaterCard(
    state: DashboardState,
    onAdd: (Int) -> Unit,
    onUndo: () -> Unit,
    onOpen: () -> Unit,
) {
    val progress = if (state.waterGoalMl <= 0) 0f
    else (state.waterMl.toFloat() / state.waterGoalMl).coerceIn(0f, 1f)
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.LocalDrink, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Water", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${state.waterMl} / ${state.waterGoalMl} ml",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onUndo) { Text("Undo") }
            }
            androidx.compose.material3.LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.secondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = { onAdd(250) }, label = { Text("+250 ml") })
                AssistChip(onClick = { onAdd(500) }, label = { Text("+500 ml") })
                AssistChip(onClick = onOpen, label = { Text("Goal") })
            }
        }
    }
}

@Composable
private fun WeightCard(state: DashboardState, onAddWeight: () -> Unit) {
    Card {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.MonitorWeight, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Weight", style = MaterialTheme.typography.titleSmall)
                val latest = state.latestWeightKg
                if (latest != null) {
                    val delta = state.weightDeltaKg
                    Text(
                        buildString {
                            append("${formatNumber(latest, 1)} kg")
                            if (delta != null && kotlin.math.abs(delta) > 0.05) {
                                append("  ")
                                append(formatSigned(delta, " kg", 1))
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "No weigh-in yet",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            OutlinedButton(onClick = onAddWeight) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Log")
            }
        }
    }
}

@Composable
private fun WaterGoalDialog(current: Int, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    var value by remember(current) { mutableStateOf(current.toString()) }
    val parsed = value.toIntOrNull()
    val error = when {
        value.isBlank() -> null
        parsed == null -> "Enter a number"
        parsed !in 250..8000 -> "Enter 250–8000 ml"
        else -> null
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Daily water goal") },
        text = {
            NumericTextField(
                value = value,
                onValueChange = { value = it.filter(Char::isDigit).take(5) },
                label = "Millilitres",
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                isError = error != null,
                supportingText = error,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { parsed?.let(onConfirm) },
                enabled = error == null && parsed != null && parsed in 250..8000,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Exercise credit today.
 *
 * The value is already inside the ring through `DayTargets.exerciseCreditMode`;
 * this card exists so the user can see the number and edit its source without
 * walking to the diary.
 */
@Composable
private fun ExerciseCard(exerciseKcal: Double, onOpen: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.DirectionsRun, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Exercise", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (exerciseKcal > 0) {
                        "${formatKcal(exerciseKcal)} kcal logged today"
                    } else {
                        "Log cardio, strength or steps"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onOpen) { Text("Log") }
        }
    }
}

@Composable
private fun FastingCard(
    active: com.voidstack.fitness.domain.calc.FastingSession?,
    onOpen: () -> Unit,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.LaunchedEffect(active?.id) {
        while (active != null) {
            now = System.currentTimeMillis()
            kotlinx.coroutines.delay(1_000)
        }
    }
    val live = active?.let {
        com.voidstack.fitness.domain.calc.FastingCalculator.currentState(
            it,
            kotlinx.datetime.Instant.fromEpochMilliseconds(now),
        )
    }
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
        colors = CardDefaults.cardColors(
            containerColor = if (active != null) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Fasting", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (live != null) {
                        "${active?.protocol?.name} · ${live.elapsedLabel} elapsed · ${live.remainingLabel} left"
                    } else {
                        "Not fasting · tap to start a protocol"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            TextButton(onClick = onOpen) { Text(if (active != null) "Open" else "Start") }
        }
    }
}
