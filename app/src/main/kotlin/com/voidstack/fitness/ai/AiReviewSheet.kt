@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.voidstack.fitness.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.voidstack.fitness.goals.DEFAULT_MEALS
import com.voidstack.fitness.ui.components.formatKcal
import com.voidstack.fitness.ui.components.formatNumber

/**
 * The confirmation sheet every AI food path lands on.
 *
 * This is the material form of the safety boundary: nothing the model said is a
 * fact yet. Each row shows the AI's words next to the database row it resolved to,
 * an amount the user can change, and — where no local food exists — an explicit
 * *Estimated* badge so an invented macro number can never masquerade as measured
 * data.
 *
 * The sheet is deliberately the *last* step before [onConfirm], which is the only
 * thing that touches the diary.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiReviewSheet(
    items: List<AiReviewItem>,
    meal: String,
    notice: String?,
    onDismiss: () -> Unit,
    onToggleItem: (Int) -> Unit,
    onSelectCandidate: (Int, Int) -> Unit,
    onGrams: (Int, Double) -> Unit,
    onMeal: (String) -> Unit,
    onConfirm: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val included = items.filter { it.include && (it.hasMatch || it.usingEstimate) }
    val totalKcal = included.sumOf { it.calories }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Review what will be logged",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "Nothing is saved until you confirm. Adjust amounts or untick anything " +
                    "that looks wrong.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            notice?.let {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                ) {
                    Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                }
            }

            Text("Meal", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DEFAULT_MEALS.forEach { option ->
                    FilterChip(
                        selected = meal == option,
                        onClick = { onMeal(option) },
                        label = { Text(option) },
                    )
                }
            }

            items.forEachIndexed { index, item ->
                ReviewRow(
                    item = item,
                    onToggle = { onToggleItem(index) },
                    onSelect = { candidateIndex -> onSelectCandidate(index, candidateIndex) },
                    onGrams = { grams -> onGrams(index, grams) },
                )
            }

            if (items.isEmpty()) {
                Text(
                    "The model did not find any food. Try rewording, or use search instead.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Total", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${formatKcal(totalKcal)} kcal",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Button(
                onClick = onConfirm,
                enabled = included.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Check, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (included.isEmpty()) "Nothing to log"
                    else "Log ${included.size} item${if (included.size == 1) "" else "s"} to $meal",
                )
            }
        }
    }
}

@Composable
private fun ReviewRow(
    item: AiReviewItem,
    onToggle: () -> Unit,
    onSelect: (Int) -> Unit,
    onGrams: (Double) -> Unit,
) {
    // The slider edits roughly portion-sized ranges; the text field handles the
    // precise case. Coupling them means the slider never fights the keyboard.
    var showSlider by remember { mutableStateOf(false) }
    var gramsText by remember(item.grams) { mutableStateOf(formatNumber(item.grams, 0)) }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (item.include) MaterialTheme.colorScheme.surfaceVariant
            else MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        item.draft.query,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        buildString {
                            append("${formatNumber(item.grams, 0)} g")
                            if (item.draft.mealHint != null) append(" · ${item.draft.mealHint}")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "${formatKcal(item.calories)} kcal",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.width(8.dp))
                Switch(checked = item.include, onCheckedChange = { onToggle() })
            }

            when {
                item.hasMatch -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item.candidates.forEachIndexed { index, food ->
                            FilterChip(
                                selected = item.selectedIndex == index,
                                onClick = { onSelect(index) },
                                label = {
                                    Text(
                                        food.name.take(26),
                                        maxLines = 1,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                            )
                        }
                    }
                }
                item.usingEstimate -> {
                    EstimatedBadge(kcalPer100g = item.estimate?.caloriesKcal ?: 0.0)
                    Text(
                        "No local food matched. These numbers are an AI guess — edit the " +
                            "amount or log it as a quick add instead.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "No local match — search for this food to log it.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            if (item.include && (item.hasMatch || item.usingEstimate)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = gramsText,
                        onValueChange = { input ->
                            gramsText = input
                            input.toDoubleOrNull()?.let(onGrams)
                        },
                        label = { Text("Grams") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    AssistChip(
                        onClick = { showSlider = !showSlider },
                        label = { Text(if (showSlider) "Hide slider" else "Adjust") },
                    )
                }
                if (showSlider) {
                    Slider(
                        value = item.grams.toFloat().coerceIn(5f, 800f),
                        onValueChange = { value ->
                            gramsText = formatNumber(value.toDouble(), 0)
                            onGrams(value.toDouble())
                        },
                        valueRange = 5f..800f,
                        onValueChangeFinished = { showSlider = false },
                    )
                }
            }
        }
    }
}
