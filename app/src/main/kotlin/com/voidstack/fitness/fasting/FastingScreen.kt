package com.voidstack.fitness.fasting

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.domain.calc.FastingCalculator
import com.voidstack.fitness.domain.calc.FastingProtocol
import com.voidstack.fitness.domain.calc.FastingSession
import com.voidstack.fitness.ui.components.NumericTextField
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/**
 * Fasting.
 *
 * The ring is drawn from the same `FastingState` that produces the countdown
 * text, so "16:00 remaining" and 85% progress cannot drift apart. Editing the
 * start or end is deliberately an explicit dialog: accidentally dragging a
 * timer should not rewrite history.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FastingScreen(
    onBack: () -> Unit,
    viewModel: FastingViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var editingStart by remember { mutableStateOf(false) }
    var editingEnd by remember { mutableStateOf(false) }
    var confirmingDiscard by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Fasting") },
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
            state.active?.let { active ->
                item {
                    ActiveFastCard(
                        session = active,
                        state = state,
                        onComplete = viewModel::complete,
                        onEditStart = { editingStart = true },
                        onEditEnd = { editingEnd = true },
                        onDiscard = { confirmingDiscard = true },
                    )
                }
            } ?: item {
                StartFastCard(state, viewModel)
            }

            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FastingStat("Streak", "${state.streakDays}", "days", Modifier.weight(1f))
                    FastingStat("Compliance", "${state.compliancePct.toInt()}", "%", Modifier.weight(1f))
                    FastingStat(
                        "Longest",
                        FastingCalculator.formatDuration(state.longestMinutes),
                        "",
                        Modifier.weight(1f),
                    )
                }
            }

            if (state.history.isNotEmpty()) {
                item { Text("History", style = MaterialTheme.typography.titleMedium) }
                items(state.history, key = { it.id }) { session ->
                    HistoryRow(session, onDelete = { viewModel.deleteHistory(session.id) })
                }
            }
        }
    }

    if (editingStart) {
        val session = state.active
        if (session != null) {
            EditInstantDialog(
                title = "Fast started at",
                initialMillis = session.startTime.toEpochMilliseconds(),
                onDismiss = { editingStart = false },
                onSave = {
                    editingStart = false
                    viewModel.updateStart(it)
                },
            )
        }
    }

    if (editingEnd) {
        val session = state.active
        if (session != null) {
            EditInstantDialog(
                title = "Fast ended at",
                initialMillis = session.endTime?.toEpochMilliseconds() ?: state.nowMillis,
                onDismiss = { editingEnd = false },
                onSave = {
                    editingEnd = false
                    viewModel.updateEnd(it)
                },
            )
        }
    }

    if (confirmingDiscard) {
        AlertDialog(
            onDismissRequest = { confirmingDiscard = false },
            title = { Text("Discard this fast?") },
            text = { Text("It will not appear in your history or streak.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmingDiscard = false
                        viewModel.cancel()
                    },
                ) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDiscard = false }) { Text("Keep fasting") }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StartFastCard(state: FastingUiState, viewModel: FastingViewModel) {
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Timer, contentDescription = null)
                Column(Modifier.padding(start = 12.dp)) {
                    Text("Start a fast", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Pick a protocol or set your own hours.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (FastingProtocol.PRESETS + FastingProtocol.custom(13.0)).forEach { preset ->
                    FilterChip(
                        selected = state.selected.id == preset.id &&
                            state.selected.fastingHours == preset.fastingHours,
                        onClick = { viewModel.selectPreset(preset) },
                        label = { Text(preset.name) },
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                NumericTextField(
                    value = state.customHours,
                    onValueChange = viewModel::setCustomHours,
                    label = "Custom fasting hours",
                    isError = state.customHoursError != null,
                    supportingText = state.customHoursError,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.size(12.dp))
                Text(
                    viewModel.hoursLabel(state.selected.fastingHours),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(
                "Eating window: ${viewModel.hoursLabel(state.selected.eatingHours)} · " +
                    "ends ${FastingCalculator.formatDuration(state.selected.fastingMinutes.toLong())} after start.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = viewModel::start, modifier = Modifier.fillMaxWidth()) {
                Text("Start ${state.selected.name} fast")
            }
        }
    }
}

@Composable
private fun ActiveFastCard(
    session: FastingSession,
    state: FastingUiState,
    onComplete: () -> Unit,
    onEditStart: () -> Unit,
    onEditEnd: () -> Unit,
    onDiscard: () -> Unit,
) {
    val live = state.live ?: FastingCalculator.currentState(
        session,
        Instant.fromEpochMilliseconds(state.nowMillis),
    )
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("${session.protocol.name} fast", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Box(contentAlignment = Alignment.Center) {
                FastingRing(progress = live.progress)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        live.elapsedLabel,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        if (live.isGoalReached) "Goal reached" else "${live.remainingLabel} left",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            Text(live.stage.label, style = MaterialTheme.typography.titleSmall)
            Text(
                live.stage.description,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
            Text(
                "Started ${session.startTime.toLocalDateTime(TimeZone.currentSystemDefault()).label()}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row {
                TextButton(onClick = onEditStart) { Text("Edit start") }
                TextButton(onClick = onEditEnd) { Text("Edit end") }
            }
            Button(onClick = onComplete, modifier = Modifier.fillMaxWidth()) {
                Text("Complete fast")
            }
            TextButton(onClick = onDiscard) {
                Text("Discard", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun FastingRing(progress: Double) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(220.dp)) {
        val stroke = 18.dp.toPx()
        val inset = stroke / 2
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawArc(
            color = track,
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        drawArc(
            color = color,
            startAngle = -90f,
            sweepAngle = (progress.coerceIn(0.0, 1.0) * 360.0).toFloat(),
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}

@Composable
private fun FastingStat(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            if (unit.isNotBlank()) Text(unit, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun HistoryRow(session: FastingSession, onDelete: () -> Unit) {
    val end = session.endTime
    val minutes = if (end != null) {
        ((end.toEpochMilliseconds() - session.startTime.toEpochMilliseconds()) / 60_000).coerceAtLeast(0)
    } else {
        0L
    }
    val date = session.startTime.toLocalDateTime(TimeZone.currentSystemDefault()).date
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("$date · ${session.protocol.name}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (end == null) "In progress"
                    else "${FastingCalculator.formatDuration(minutes)}" +
                        if (session.wasBrokenEarly) " · ended early" else " · completed",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete")
            }
        }
    }
}

@Composable
private fun EditInstantDialog(
    title: String,
    initialMillis: Long,
    onDismiss: () -> Unit,
    onSave: (Long) -> Unit,
) {
    val zone = TimeZone.currentSystemDefault()
    var text by remember {
        mutableStateOf(
            Instant.fromEpochMilliseconds(initialMillis).toLocalDateTime(zone)
                .let { "${it.date}T${it.hour.toString().padStart(2, '0')}:${it.minute.toString().padStart(2, '0')}" },
        )
    }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; error = null },
                    label = { Text("YYYY-MM-DDTHH:MM") },
                    singleLine = true,
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsed = runCatching {
                        LocalDateTime.parse(text.trim()).toInstant(zone).toEpochMilliseconds()
                    }.getOrNull()
                    if (parsed == null) error = "Use YYYY-MM-DDTHH:MM" else onSave(parsed)
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun kotlinx.datetime.LocalDateTime.label(): String =
    "${date} ${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
