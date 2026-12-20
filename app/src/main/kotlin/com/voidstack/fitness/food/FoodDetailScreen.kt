@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.voidstack.fitness.food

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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.goals.DEFAULT_MEALS
import com.voidstack.fitness.ui.components.EmptyState
import com.voidstack.fitness.ui.components.NutrientBar
import com.voidstack.fitness.ui.components.NumericTextField
import com.voidstack.fitness.ui.components.formatKcal
import com.voidstack.fitness.ui.components.formatNumber

/**
 * Food detail and serving picker.
 *
 * The layout answers three questions in order: what is this food (header +
 * per-100 g facts), how much am I eating (portion mode + amount), and where does
 * it go (meal + time). The nutrition preview updates from the portion, never the
 * other way round, so the number the user commits to is the number they see.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoodDetailScreen(
    onBack: () -> Unit,
    onLogged: () -> Unit,
    viewModel: FoodDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.saved) {
        if (state.saved) onLogged()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        state.food?.name ?: "Food",
                        maxLines = 1,
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        bottomBar = {
            if (state.food != null) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "${formatKcal(state.preview.caloriesKcal)} kcal",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            state.portion?.let {
                                "${formatNumber(it.grams, 0)} g · ${formatNumber(it.servings, 2)} serving"
                            } ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(
                        onClick = viewModel::log,
                        enabled = state.canLog && !state.saving,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (state.saving) "Logging…" else "Log to ${state.meal}")
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when {
                !state.loaded -> EmptyState("Loading", "Fetching this food…")
                state.missing || state.food == null -> EmptyState(
                    title = "Food not found",
                    message = "It may have been deleted.",
                )
                else -> {
                    val food = state.food!!
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                food.brand?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = MaterialTheme.typography.labelMedium)
                                }
                                Text(
                                    "${formatKcal(food.per100g.caloriesKcal)} kcal per 100 g",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    "1 serving = ${formatNumber(food.servingGrams, 0)} g" +
                                        if (food.servingDescription.isNotBlank()) " · ${food.servingDescription}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                food.dietTags.takeIf { it.isNotEmpty() }?.let { tags ->
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        tags.forEach { tag ->
                                            Text(
                                                tag.lowercase().replace('_', ' '),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(top = 4.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Text("Amount", style = MaterialTheme.typography.titleSmall)
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            val modes = buildList {
                                add(PortionMode.SERVINGS)
                                add(PortionMode.GRAMS)
                                if (state.supportsUnits) add(PortionMode.UNITS)
                            }
                            modes.forEachIndexed { index, mode ->
                                SegmentedButton(
                                    selected = state.mode == mode,
                                    onClick = { viewModel.setMode(mode) },
                                    shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                                ) {
                                    Text(
                                        when (mode) {
                                            PortionMode.SERVINGS -> "Servings"
                                            PortionMode.GRAMS -> "Grams"
                                            PortionMode.UNITS -> "Pieces"
                                        },
                                    )
                                }
                            }
                        }

                        when (state.mode) {
                            PortionMode.SERVINGS -> AmountField(
                                label = "Servings",
                                value = state.servingsInput,
                                error = state.amountError,
                                onValueChange = viewModel::setServingsInput,
                                onPreset = viewModel::setServings,
                            )
                            PortionMode.GRAMS -> AmountField(
                                label = "Grams",
                                value = state.gramsInput,
                                error = state.amountError,
                                onValueChange = viewModel::setGramsInput,
                                onPreset = viewModel::setGrams,
                            )
                            PortionMode.UNITS -> AmountField(
                                label = "Pieces",
                                value = state.unitsInput,
                                error = state.amountError,
                                onValueChange = viewModel::setUnitsInput,
                                onPreset = viewModel::setUnits,
                            )
                        }

                        NutrientBreakdown(state.preview, food.per100g)

                        HorizontalDivider()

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

                        TimeRow(state.hour, state.minute) { h, m -> viewModel.setTime(h, m) }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun AmountField(
    label: String,
    value: String,
    error: String?,
    onValueChange: (String) -> Unit,
    onPreset: (Double) -> Unit,
) {
    Column {
        NumericTextField(
            label = label,
            value = value,
            isError = error != null,
            supportingText = error,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            listOf(0.5, 1.0, 1.5, 2.0).forEach { multiplier ->
                TextButton(onClick = { onPreset(multiplier) }) {
                    Text("${formatNumber(multiplier, 1)}×")
                }
            }
        }
    }
}

@Composable
private fun NutrientBreakdown(portion: Nutrients, per100: Nutrients) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Macros", style = MaterialTheme.typography.titleSmall)
        NutrientBar("Protein", portion.proteinG, per100.proteinG * 2, "g")
        NutrientBar("Carbs", portion.carbsG, per100.carbsG * 2, "g")
        NutrientBar("Fat", portion.fatG, per100.fatG * 2, "g")
        HorizontalDivider()
        Text("Micros", style = MaterialTheme.typography.titleSmall)
        MicroRow("Fibre", portion.fiberG, "g")
        MicroRow("Sugar", portion.sugarG, "g")
        MicroRow("Saturated fat", portion.saturatedFatG, "g")
        MicroRow("Sodium", portion.sodiumMg, "mg")
        MicroRow("Potassium", portion.potassiumMg, "mg")
        MicroRow("Cholesterol", portion.cholesterolMg, "mg")
        MicroRow("Calcium", portion.calciumMg, "mg")
        MicroRow("Iron", portion.ironMg, "mg")
    }
}

@Composable
private fun MicroRow(label: String, value: Double, unit: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("${formatNumber(value, if (unit == "g") 1 else 0)} $unit", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun TimeRow(hour: Int, minute: Int, onChange: (Int, Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Time eaten", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        TextButton(
            onClick = { onChange(if (hour >= 23) 0 else hour + 1, minute) },
            enabled = false,
        ) {}
        Text(
            "%02d:%02d".format(hour, minute),
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.width(4.dp))
        TextButton(onClick = { onChange((hour + 1) % 24, minute) }) { Text("+1h") }
        TextButton(onClick = { onChange((hour + 23) % 24, minute) }) { Text("−1h") }
    }
}
