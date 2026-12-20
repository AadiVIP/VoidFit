package com.voidstack.fitness.catalog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.ui.components.NumericInput
import com.voidstack.fitness.ui.components.NumericTextField
import com.voidstack.fitness.ui.components.formatNumber
import kotlin.math.abs

/**
 * Create / edit a custom food.
 *
 * Deliberately shows per-serving fields with the serving weight right above them,
 * because that is how a package label is laid out. The per-100 g conversion is an
 * implementation detail the user never has to do in their head.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomFoodScreen(
    onBack: () -> Unit,
    onSaved: (foodId: String?) -> Unit,
    viewModel: CustomFoodViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.saved) {
        if (state.saved) onSaved(state.editingId)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (state.editingId == null) "New food" else "Edit food") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (state.editingId != null) {
                        IconButton(onClick = { viewModel.delete() }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete food")
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column(Modifier.padding(16.dp)) {
                state.error?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                Button(
                    onClick = viewModel::save,
                    enabled = state.canSave && !state.saving,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (state.saving) "Saving…" else "Save food")
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.prefillSource == "label") {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Prefilled from a label scan", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Check every field against the package before saving. Nothing is stored yet.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        state.warnings.forEach { warning ->
                            Row(verticalAlignment = Alignment.Top) {
                                Icon(
                                    Icons.Filled.Warning,
                                    contentDescription = null,
                                    modifier = Modifier.width(16.dp),
                                    tint = MaterialTheme.colorScheme.error,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(warning, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }

            Field("Name", state.name) { s -> viewModel.update { it.copy(name = s) } }
            Field("Brand (optional)", state.brand) { s -> viewModel.update { it.copy(brand = s) } }
            Field("Barcode (optional)", state.barcode) { s ->
                viewModel.update { it.copy(barcode = s.filter(Char::isDigit)) }
            }

            Text("Serving", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(
                    label = "Serving size",
                    value = state.servingGrams,
                    suffix = "g",
                    error = state.servingGramsError,
                    modifier = Modifier.weight(1f),
                ) { s -> viewModel.update { it.copy(servingGrams = s) } }
                NumberField(
                    label = "Pieces per serving",
                    value = state.piecesPerServing,
                    suffix = "count",
                    error = state.piecesError,
                    modifier = Modifier.weight(1f),
                ) { s -> viewModel.update { it.copy(piecesPerServing = s) } }
            }
            Field(
                "Serving description (e.g. 1 cup)",
                state.servingDescription,
            ) { s -> viewModel.update { it.copy(servingDescription = s) } }

            Text(
                "Nutrition per serving",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(
                    "Calories", state.calories, "kcal", Modifier.weight(1f),
                    error = state.caloriesError,
                ) { s ->
                    viewModel.update { it.copy(calories = s) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(
                    "Protein", state.protein, "g", Modifier.weight(1f),
                    error = state.nutrientError(state.protein),
                ) { s ->
                    viewModel.update { it.copy(protein = s) }
                }
                NumberField(
                    "Carbs", state.carbs, "g", Modifier.weight(1f),
                    error = state.nutrientError(state.carbs),
                ) { s ->
                    viewModel.update { it.copy(carbs = s) }
                }
                NumberField(
                    "Fat", state.fat, "g", Modifier.weight(1f),
                    error = state.nutrientError(state.fat),
                ) { s ->
                    viewModel.update { it.copy(fat = s) }
                }
            }

            val drift = state.energyDrift
            if (drift != null && abs(drift) > 15.0) {
                Text(
                    "Macros imply about ${formatNumber(state.perServing.macroEnergyKcal)} kcal, " +
                        "${formatNumber(abs(drift))} ${if (drift > 0) "under" else "over"} the stated calories. " +
                        "Double-check the numbers.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            TextButton(onClick = { viewModel.setExpandMicros(!state.expandMicros) }) {
                Icon(
                    if (state.expandMicros) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                )
                Spacer(Modifier.width(6.dp))
                Text(if (state.expandMicros) "Hide micronutrients" else "Add micronutrients")
            }

            if (state.expandMicros) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Fibre", state.fiber, "g", Modifier.weight(1f)) { s ->
                        viewModel.update { it.copy(fiber = s) }
                    }
                    NumberField("Sugar", state.sugar, "g", Modifier.weight(1f)) { s ->
                        viewModel.update { it.copy(sugar = s) }
                    }
                    NumberField("Sat. fat", state.saturatedFat, "g", Modifier.weight(1f)) { s ->
                        viewModel.update { it.copy(saturatedFat = s) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Sodium", state.sodium, "mg", Modifier.weight(1f)) { s ->
                        viewModel.update { it.copy(sodium = s) }
                    }
                    NumberField("Potassium", state.potassium, "mg", Modifier.weight(1f)) { s ->
                        viewModel.update { it.copy(potassium = s) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Cholesterol", state.cholesterol, "mg", Modifier.weight(1f)) { s ->
                        viewModel.update { it.copy(cholesterol = s) }
                    }
                    NumberField("Calcium", state.calcium, "mg", Modifier.weight(1f)) { s ->
                        viewModel.update { it.copy(calcium = s) }
                    }
                    NumberField("Iron", state.iron, "mg", Modifier.weight(1f)) { s ->
                        viewModel.update { it.copy(iron = s) }
                    }
                }
            }

            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Per 100 g (saved value)", style = MaterialTheme.typography.labelMedium)
                    val p = state.per100g
                    Text(
                        "${formatNumber(p.caloriesKcal)} kcal · P ${formatNumber(p.proteinG, 1)} g · " +
                            "C ${formatNumber(p.carbsG, 1)} g · F ${formatNumber(p.fatG, 1)} g",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Spacer(Modifier.height(48.dp))
        }
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun NumberField(
    label: String,
    value: String,
    suffix: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    onChange: (String) -> Unit,
) {
    NumericTextField(
        label = label,
        value = value,
        suffix = suffix,
        isError = error != null,
        supportingText = error,
        onValueChange = { text ->
            // Digits and a single decimal separator only. No clamping: an
            // out-of-range draft stays put and shows [error] instead.
            onChange(NumericInput.filterDecimal(text, maxIntegerDigits = 6, maxDecimals = 2))
        },
        modifier = modifier,
    )
}
