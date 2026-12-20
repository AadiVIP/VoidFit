package com.voidstack.fitness.diary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.ui.components.NumericTextField
import com.voidstack.fitness.ui.components.formatKcal

/**
 * Per-day goal override.
 *
 * Shows the base plan and what the user is about to change it to side by side, so
 * "900 kcal extra because it's a wedding" is a conscious act rather than an
 * accident.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayGoalsScreen(
    onBack: () -> Unit,
    onSaved: () -> Unit,
    viewModel: DayGoalsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.saved) {
        if (state.saved) onSaved()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Goals for ${state.date}") },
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
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    onClick = viewModel::save,
                    enabled = state.canSave && !state.saving,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (state.saving) "Saving…" else "Save for this day")
                }
                if (state.existOverride) {
                    TextButton(
                        onClick = viewModel::clearOverride,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Remove override") }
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
            state.baseTargets?.let { base ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Base plan", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${formatKcal(base.caloriesKcal)} kcal · " +
                                "P ${base.macroTargets.proteinG.toInt()} · " +
                                "C ${base.macroTargets.carbsG.toInt()} · " +
                                "F ${base.macroTargets.fatG.toInt()}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GoalField(
                    "Protein", state.protein, viewModel::setProtein,
                    error = state.proteinError,
                    modifier = Modifier.weight(1f),
                )
                GoalField(
                    "Carbs", state.carbs, viewModel::setCarbs,
                    error = state.carbsError,
                    modifier = Modifier.weight(1f),
                )
                GoalField(
                    "Fat", state.fat, viewModel::setFat,
                    error = state.fatError,
                    modifier = Modifier.weight(1f),
                )
            }
            TextButton(onClick = viewModel::resetToBase) { Text("Reset to base plan") }

            Text(
                "An override applies to this date only. Weekly calorie cycling and the base " +
                    "goal are untouched.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun GoalField(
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
        keyboardType = KeyboardType.Number,
        isError = error != null,
        supportingText = error,
        modifier = modifier,
    )
}
