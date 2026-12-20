@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.voidstack.fitness.quickadd

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.goals.DEFAULT_MEALS
import com.voidstack.fitness.ui.components.NumericTextField
import com.voidstack.fitness.ui.components.formatKcal

/**
 * Quick-add calories or macros.
 *
 * One screen, two shapes, because both answer "I ate something and I do not want
 * to find it in a database".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickAddScreen(
    onBack: () -> Unit,
    onSaved: () -> Unit,
    viewModel: QuickAddViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.saved) {
        if (state.saved) onSaved()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Quick add") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        bottomBar = {
            Column(Modifier.padding(16.dp)) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Adding", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${formatKcal(state.effectiveCalories)} kcal",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Button(
                    onClick = viewModel::save,
                    enabled = state.canSave && !state.saving,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (state.saving) "Adding…" else "Add to ${state.meal}")
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(
                    QuickAddMode.CALORIES to "Calories",
                    QuickAddMode.MACROS to "Macros",
                ).forEachIndexed { index, (mode, label) ->
                    SegmentedButton(
                        selected = state.mode == mode,
                        onClick = { viewModel.setMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index, 2),
                    ) { Text(label) }
                }
            }

            OutlinedTextField(
                value = state.label,
                onValueChange = viewModel::setLabel,
                label = { Text("What was it?") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (state.mode == QuickAddMode.CALORIES) {
                NumericTextField(
                    value = state.calories,
                    onValueChange = viewModel::setCalories,
                    label = "Calories",
                    suffix = "kcal",
                    keyboardType = KeyboardType.Number,
                    isError = state.caloriesError != null,
                    supportingText = state.caloriesError,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MacroField(
                        "Protein", state.protein, viewModel::setProtein,
                        error = state.proteinError,
                        modifier = Modifier.weight(1f),
                    )
                    MacroField(
                        "Carbs", state.carbs, viewModel::setCarbs,
                        error = state.carbsError,
                        modifier = Modifier.weight(1f),
                    )
                    MacroField(
                        "Fat", state.fat, viewModel::setFat,
                        error = state.fatError,
                        modifier = Modifier.weight(1f),
                    )
                }
                NumericTextField(
                    value = state.calories,
                    onValueChange = viewModel::setCalories,
                    label = "Calories (optional)",
                    suffix = "kcal",
                    keyboardType = KeyboardType.Number,
                    isError = state.caloriesError != null,
                    supportingText = state.caloriesError
                        ?: "Left blank, it is derived from the macros.",
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Text("Meal", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DEFAULT_MEALS.forEach { meal ->
                    FilterChip(
                        selected = state.meal == meal,
                        onClick = { viewModel.setMeal(meal) },
                        label = { Text(meal) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MacroField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    error: String? = null,
    modifier: Modifier = Modifier,
) {
    NumericTextField(
        value = value,
        onValueChange = onChange,
        label = label,
        suffix = "g",
        isError = error != null,
        supportingText = error,
        modifier = modifier,
    )
}
