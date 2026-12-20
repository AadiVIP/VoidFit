package com.voidstack.fitness.exercise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.database.mapper.ExerciseLogModel
import com.voidstack.fitness.domain.calc.ActivityIntensity
import com.voidstack.fitness.domain.model.UnitSystem
import com.voidstack.fitness.ui.components.NumericTextField
import com.voidstack.fitness.ui.components.formatNumber
import kotlin.math.roundToInt

/**
 * Exercise.
 *
 * The burn preview is the calculator's output, not a parallel estimate: if the
 * number on the button disagrees with the number written to the diary, one of
 * them is lying. Steps live in their own card because they are read from device
 * storage rather than typed, and Phase 6 will replace their source without
 * changing the screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseScreen(
    onBack: () -> Unit,
    viewModel: ExerciseViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Exercise") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                StepsCard(
                    steps = state.steps,
                    kcal = state.stepsKcal,
                    input = state.stepsInput,
                    onInput = viewModel::setStepsInput,
                    onSave = viewModel::saveSteps,
                )
            }

            item {
                Card {
                    Column(Modifier.padding(16.dp)) {
                        TabRow(selectedTabIndex = state.tab.ordinal) {
                            Tab(
                                selected = state.tab == ExerciseTab.CARDIO,
                                onClick = { viewModel.setTab(ExerciseTab.CARDIO) },
                                text = { Text("Cardio") },
                                icon = { Icon(Icons.Filled.DirectionsRun, null) },
                            )
                            Tab(
                                selected = state.tab == ExerciseTab.STRENGTH,
                                onClick = { viewModel.setTab(ExerciseTab.STRENGTH) },
                                text = { Text("Strength") },
                                icon = { Icon(Icons.Filled.FitnessCenter, null) },
                            )
                        }

                        Spacer(Modifier.height(12.dp))
                        Text(
                            if (state.usingProfileWeight) {
                                "Using profile weight ${formatNumber(state.profileWeightKg, 1)} kg — log a weigh-in for a closer estimate."
                            } else {
                                "Using latest weigh-in ${formatNumber(state.effectiveWeightKg, 1)} kg."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))

                        when (state.tab) {
                            ExerciseTab.CARDIO -> CardioForm(state, viewModel)
                            ExerciseTab.STRENGTH -> StrengthForm(state, viewModel)
                        }
                    }
                }
            }

            if (state.logs.isNotEmpty()) {
                item { Text("Logged today", style = MaterialTheme.typography.titleMedium) }
                items(state.logs, key = { it.id }) { log ->
                    LogRow(log, state.unitSystem, onDelete = { viewModel.deleteLog(log.id) })
                }
            }
        }
    }
}

@Composable
private fun StepsCard(
    steps: Long,
    kcal: Double,
    input: String,
    onInput: (String) -> Unit,
    onSave: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Straighten, contentDescription = null)
                Column(Modifier.padding(start = 12.dp)) {
                    Text("Steps", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (steps > 0) {
                            "${formatNumber(steps.toDouble())} steps · ~${kcal.roundToInt()} kcal"
                        } else {
                            "No steps recorded today"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = onInput,
                    label = { Text("Today's steps") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = onSave,
                    modifier = Modifier.align(Alignment.CenterVertically),
                    enabled = input.isNotBlank(),
                ) { Text("Save") }
            }
            Text(
                "Step kcal are tracked separately and never double-counted as exercise credit.",
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun CardioForm(state: ExerciseState, viewModel: ExerciseViewModel) {
    var picking by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = { picking = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(state.cardioIntensity.category, modifier = Modifier.weight(1f))
            Text("${state.cardioIntensity.met} MET")
        }
        if (picking) {
            AlertDialog(
                onDismissRequest = { picking = false },
                title = { Text("Activity") },
                text = {
                    LazyColumn(Modifier.height(400.dp)) {
                        items(ActivityIntensity.entries) { intensity ->
                            TextButton(
                                onClick = {
                                    viewModel.setCardioIntensity(intensity)
                                    picking = false
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    "${intensity.category} · ${intensity.met} MET",
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { picking = false }) { Text("Close") }
                },
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumericTextField(
                value = state.cardioMinutes,
                onValueChange = viewModel::setCardioMinutes,
                label = "Minutes",
                isError = state.cardioMinutesError != null,
                supportingText = state.cardioMinutesError,
                modifier = Modifier.weight(1f),
            )
            NumericTextField(
                value = state.cardioManualCalories,
                onValueChange = viewModel::setCardioManualCalories,
                label = "Override kcal",
                placeholder = "optional",
                isError = state.cardioManualCaloriesError != null,
                supportingText = state.cardioManualCaloriesError,
                modifier = Modifier.weight(1f),
            )
        }

        OutlinedTextField(
            value = state.cardioNotes,
            onValueChange = viewModel::setCardioNotes,
            label = { Text("Notes") },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Estimated burn", modifier = Modifier.weight(1f))
            Text(state.cardioKcalLabel, fontWeight = FontWeight.SemiBold)
        }
        Button(
            onClick = viewModel::logCardio,
            enabled = state.canLogCardio && !state.saving,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Log cardio") }
    }
}

@Composable
private fun StrengthForm(state: ExerciseState, viewModel: ExerciseViewModel) {
    val unit = if (state.unitSystem == UnitSystem.IMPERIAL) "lb" else "kg"
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = state.strengthName,
            onValueChange = viewModel::setStrengthName,
            label = { Text("Exercise name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumericTextField(
                value = state.strengthReps,
                onValueChange = viewModel::setStrengthReps,
                label = "Reps",
                keyboardType = KeyboardType.Number,
                isError = state.strengthRepsError != null,
                supportingText = state.strengthRepsError,
                modifier = Modifier.weight(1f),
            )
            NumericTextField(
                value = state.strengthWeight,
                onValueChange = viewModel::setStrengthWeight,
                label = "Weight ($unit)",
                isError = state.strengthWeightError != null,
                supportingText = state.strengthWeightError,
                modifier = Modifier.weight(1f),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(
                selected = state.strengthWarmup,
                onClick = { viewModel.setStrengthWarmup(!state.strengthWarmup) },
                label = { Text("Warm-up") },
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = viewModel::addSet, enabled = state.canAddSet) { Text("Add set") }
        }

        if (state.currentSets.isNotEmpty()) {
            Text("Current exercise", style = MaterialTheme.typography.labelMedium)
            state.currentSets.forEachIndexed { index, set ->
                Text(
                    "Set ${index + 1}: ${set.reps} × ${formatNumber(set.weightKg, 1)} kg" +
                        if (set.isWarmup) " (warm-up)" else "",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row {
                TextButton(onClick = viewModel::removeLastSet) { Text("Undo set") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = viewModel::finishExercise) { Text("Finish exercise") }
            }
        }

        state.exercises.forEachIndexed { index, exercise ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(exercise.name, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${exercise.sets.size} sets · ${formatNumber(exercise.volumeKg, 0)} kg volume",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                IconButton(onClick = { viewModel.removeExercise(index) }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Remove exercise")
                }
            }
        }

        HorizontalDivider()
        NumericTextField(
            value = state.strengthMinutes,
            onValueChange = viewModel::setStrengthMinutes,
            label = "Session minutes",
            isError = state.strengthMinutesError != null,
            supportingText = state.strengthMinutesError,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.strengthNotes,
            onValueChange = viewModel::setStrengthNotes,
            label = { Text("Notes") },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Volume", modifier = Modifier.weight(1f))
            Text("${formatNumber(state.strengthVolumeKg, 0)} kg", fontWeight = FontWeight.SemiBold)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Estimated burn", modifier = Modifier.weight(1f))
            Text("${state.strengthPreviewKcal.roundToInt()} kcal", fontWeight = FontWeight.SemiBold)
        }
        Button(
            onClick = viewModel::logStrength,
            enabled = state.canLogStrength && !state.saving,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Log workout") }
    }
}

@Composable
private fun LogRow(log: ExerciseLogModel, unitSystem: UnitSystem, onDelete: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(log.name, style = MaterialTheme.typography.bodyMedium)
                Text(
                    buildString {
                        append("${log.minutes.roundToInt()} min")
                        append(" · ${log.caloriesKcal.roundToInt()} kcal")
                        log.totalVolumeKg?.let { append(" · ${formatNumber(it, 0)} kg volume") }
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete")
            }
        }
    }
}
