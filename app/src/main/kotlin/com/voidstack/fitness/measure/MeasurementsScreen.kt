package com.voidstack.fitness.measure

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.database.mapper.BodyMeasurementModel
import com.voidstack.fitness.domain.model.UnitSystem
import com.voidstack.fitness.ui.components.NumericTextField

/**
 * Body measurements.
 *
 * The input row is a grid of optional fields rather than a wizard. People
 * measure different things on different days; requiring all seven would produce
 * empty history rows, which is worse than a partial snapshot.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeasurementsScreen(
    onBack: () -> Unit,
    viewModel: MeasurementsViewModel = hiltViewModel(),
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
                title = { Text("Measurements") },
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.unitSystem == UnitSystem.METRIC,
                        onClick = { viewModel.setUnitSystem(UnitSystem.METRIC) },
                        label = { Text("Metric (cm)") },
                    )
                    FilterChip(
                        selected = state.unitSystem == UnitSystem.IMPERIAL,
                        onClick = { viewModel.setUnitSystem(UnitSystem.IMPERIAL) },
                        label = { Text("Imperial (in)") },
                    )
                }
            }

            item {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Today", style = MaterialTheme.typography.titleMedium)
                        MeasurementField(
                            "Neck", state.draft.neck, state.unit,
                            state.fieldError(state.draft.neck), viewModel::setNeck,
                        )
                        MeasurementField(
                            "Chest", state.draft.chest, state.unit,
                            state.fieldError(state.draft.chest), viewModel::setChest,
                        )
                        MeasurementField(
                            "Waist", state.draft.waist, state.unit,
                            state.fieldError(state.draft.waist), viewModel::setWaist,
                        )
                        MeasurementField(
                            "Hips", state.draft.hips, state.unit,
                            state.fieldError(state.draft.hips), viewModel::setHips,
                        )
                        MeasurementField(
                            "Biceps", state.draft.biceps, state.unit,
                            state.fieldError(state.draft.biceps), viewModel::setBiceps,
                        )
                        MeasurementField(
                            "Thighs", state.draft.thighs, state.unit,
                            state.fieldError(state.draft.thighs), viewModel::setThighs,
                        )
                        NumericTextField(
                            label = "Body fat %",
                            value = state.draft.bodyFat,
                            isError = state.bodyFatError != null,
                            supportingText = state.bodyFatError,
                            onValueChange = viewModel::setBodyFat,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = viewModel::save,
                            enabled = state.canSave && !state.saving,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Save measurement") }
                    }
                }
            }

            state.latest?.let { latest ->
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        ),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Latest · ${latest.date}", fontWeight = FontWeight.SemiBold)
                            MeasurementLine(latest, state)
                        }
                    }
                }
            }

            if (state.rows.isEmpty()) {
                item {
                    Text(
                        "No measurements yet. The first snapshot becomes the baseline for every delta.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                item { Text("History", style = MaterialTheme.typography.titleMedium) }
                items(state.rows, key = { it.id }) { row ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(row.date.toString(), fontWeight = FontWeight.Medium)
                                MeasurementLine(row, state)
                            }
                            IconButton(onClick = { viewModel.delete(row.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MeasurementField(
    label: String,
    value: String,
    unit: String,
    error: String?,
    onChange: (String) -> Unit,
) {
    NumericTextField(
        label = "$label ($unit)",
        value = value,
        isError = error != null,
        supportingText = error,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun MeasurementLine(row: BodyMeasurementModel, state: MeasurementsState) {
    val parts = buildList {
        row.neckCm?.let { add("Neck ${state.displayCm(it)} ${state.unit}") }
        row.chestCm?.let { add("Chest ${state.displayCm(it)} ${state.unit}") }
        row.waistCm?.let { add("Waist ${state.displayCm(it)} ${state.unit}") }
        row.hipsCm?.let { add("Hips ${state.displayCm(it)} ${state.unit}") }
        row.bicepsCm?.let { add("Biceps ${state.displayCm(it)} ${state.unit}") }
        row.thighsCm?.let { add("Thighs ${state.displayCm(it)} ${state.unit}") }
        row.bodyFatPercent?.let { add("BF ${"%.1f".format(it)}%") }
    }
    Text(
        if (parts.isEmpty()) "No values" else parts.joinToString(" · "),
        style = MaterialTheme.typography.bodySmall,
    )
}
