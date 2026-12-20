package com.voidstack.fitness.catalog

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import com.voidstack.fitness.ui.components.NumericTextField
import com.voidstack.fitness.ui.components.formatKcal
import com.voidstack.fitness.ui.components.formatNumber
import kotlin.math.abs

/**
 * Recipe builder.
 *
 * Three stacked sections in the order a cook thinks: what is it called and how
 * many servings, what goes in it, and what comes out (raw weight, cooked yield,
 * per-serving nutrition). The live analysis card at the bottom is the payoff —
 * change one ingredient's grams and the per-serving calories move immediately.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipeBuilderScreen(
    onBack: () -> Unit,
    onSaved: (recipeId: String?) -> Unit,
    viewModel: RecipeBuilderViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showManualDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.saved) {
        if (state.saved) onSaved(state.editingId)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (state.editingId == null) "New recipe" else "Edit recipe") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
                    Text(if (state.saving) "Saving…" else "Save recipe")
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
            OutlinedTextField(
                value = state.name,
                onValueChange = viewModel::setName,
                label = { Text("Recipe name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.description,
                onValueChange = viewModel::setDescription,
                label = { Text("Description (optional)") },
                modifier = Modifier.fillMaxWidth(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumericTextField(
                    value = state.servingsText,
                    onValueChange = viewModel::setServings,
                    label = "Servings",
                    keyboardType = KeyboardType.Number,
                    isError = state.servingsError != null,
                    supportingText = state.servingsError,
                    modifier = Modifier.weight(1f),
                )
                NumericTextField(
                    value = state.cookedYieldText,
                    onValueChange = viewModel::setCookedYield,
                    label = "Cooked yield (g)",
                    placeholder = "raw weight",
                    isError = state.cookedYieldError != null,
                    supportingText = state.cookedYieldError,
                    modifier = Modifier.weight(1f),
                )
            }
            TextButton(onClick = viewModel::useSuggestedYield) {
                Text("Use suggested cooked yield (${formatNumber(state.suggestedCookedYield(), 0)} g)")
            }

            HorizontalDivider()
            Text("Ingredients", style = MaterialTheme.typography.titleSmall)

            state.ingredients.forEach { line ->
                IngredientRow(
                    line = line,
                    onGramsChange = { grams -> viewModel.setIngredientGrams(line.key, grams) },
                    onRemove = { viewModel.removeIngredient(line.key) },
                )
            }
            if (state.ingredients.isEmpty()) {
                Text(
                    "No ingredients yet. Search below to add one.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::setSearchQuery,
                label = { Text("Add an ingredient") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.setSearchQuery("") }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (state.searchResults.isNotEmpty()) {
                Card {
                    LazyColumn(modifier = Modifier.height(220.dp)) {
                        items(state.searchResults, key = { it.id }) { food ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.addFood(food) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(food.name, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "${formatKcal(food.per100g.caloriesKcal)} kcal / 100 g",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
            TextButton(onClick = { showManualDialog = true }) {
                Text("Add a custom ingredient by calories")
            }

            state.analysis?.let { analysis -> AnalysisCard(analysis, state.energyDrift) }
            Spacer(Modifier.height(48.dp))
        }
    }

    if (showManualDialog) {
        ManualIngredientDialog(
            onDismiss = { showManualDialog = false },
            onConfirm = { name, grams, kcal ->
                viewModel.addManualLine(name, grams, kcal)
                showManualDialog = false
            },
        )
    }
}

@Composable
private fun IngredientRow(
    line: IngredientLine,
    onGramsChange: (String) -> Unit,
    onRemove: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(line.name, style = MaterialTheme.typography.bodyMedium)
            Text(
                "${formatKcal(line.caloriesPer100g)} kcal / 100 g",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        NumericTextField(
            value = line.gramsText,
            onValueChange = onGramsChange,
            label = "g",
            isError = line.gramsError != null,
            supportingText = line.gramsError,
            modifier = Modifier.width(96.dp),
        )
        IconButton(onClick = onRemove) {
            Icon(Icons.Filled.Close, contentDescription = "Remove ingredient")
        }
    }
}

@Composable
private fun AnalysisCard(analysis: com.voidstack.fitness.domain.plan.RecipeAnalysis, drift: Double) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Analysis", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "Raw ${formatNumber(analysis.rawTotalGrams, 0)} g → cooked " +
                    "${formatNumber(analysis.cookedYieldGrams, 0)} g " +
                    "(${formatNumber(analysis.yieldRatio * 100, 0)}%)",
                style = MaterialTheme.typography.bodySmall,
            )
            val perServing = analysis.perServingNutrients
            Text(
                "${formatKcal(perServing.caloriesKcal)} kcal per serving",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "P ${formatNumber(perServing.proteinG, 1)} g · " +
                    "C ${formatNumber(perServing.carbsG, 1)} g · " +
                    "F ${formatNumber(perServing.fatG, 1)} g",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Serving size ${formatNumber(analysis.servingGrams, 0)} g · " +
                    "per 100 g: ${formatKcal(analysis.per100gNutrients.caloriesKcal)} kcal",
                style = MaterialTheme.typography.labelSmall,
            )
            if (analysis.unresolvedIngredients.isNotEmpty()) {
                Text(
                    "Unresolved: ${analysis.unresolvedIngredients.joinToString()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (abs(drift) > 15.0) {
                Text(
                    "Macros and calories are ${formatNumber(abs(drift))} kcal apart — check the ingredients.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun ManualIngredientDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, grams: String, kcalPer100g: String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var grams by remember { mutableStateOf("100") }
    var kcal by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom ingredient") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(
                    grams,
                    { grams = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Grams") },
                    singleLine = true,
                )
                OutlinedTextField(
                    kcal,
                    { kcal = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("kcal per 100 g") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name, grams, kcal) },
                enabled = name.isNotBlank() &&
                    (grams.toDoubleOrNull() ?: 0.0) > 0.0 &&
                    (kcal.toDoubleOrNull() ?: 0.0) > 0.0,
            ) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
