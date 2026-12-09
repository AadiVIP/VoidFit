package com.voidstack.fitness.catalog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.goals.DEFAULT_MEALS
import com.voidstack.fitness.ui.components.EmptyState
import com.voidstack.fitness.ui.components.formatKcal
import com.voidstack.fitness.ui.components.formatNumber

/**
 * Saved meals.
 *
 * List → detail → log, with a multiplier on the detail sheet. The multiplier
 * exists because a saved meal is a template, not a portion: "Sunday roast" is
 * logged as a full one, "the same roast, but two thirds" is a Tuesday.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SavedMealsScreen(
    onBack: () -> Unit,
    onLogged: () -> Unit,
    onCreate: () -> Unit,
    viewModel: SavedMealsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var multiplier by remember { mutableStateOf(1.0) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(state.saved) {
        if (state.saved) onLogged()
    }

    val open = state.openBundle

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(open?.meal?.name ?: "Saved meals") },
                navigationIcon = {
                    IconButton(onClick = { if (open != null) viewModel.close() else onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (open != null) {
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete saved meal")
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (open != null) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Logging ${formatNumber(multiplier, 2)}× " +
                            "(${formatKcal((open.meal.nutrients.caloriesKcal * multiplier))} kcal)",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0.5, 1.0, 1.5, 2.0).forEach { option ->
                            FilterChip(
                                selected = multiplier == option,
                                onClick = { multiplier = option },
                                label = { Text("${formatNumber(option, 1)}×") },
                            )
                        }
                    }
                    Button(
                        onClick = { viewModel.log(multiplier) },
                        enabled = !state.saving,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (state.saving) "Logging…" else "Log to ${state.meal}")
                    }
                }
            }
        },
    ) { padding ->
        if (open != null) {
            SavedMealDetail(
                bundle = open,
                meal = state.meal,
                onMeal = viewModel::setMeal,
                modifier = Modifier.fillMaxSize().padding(padding),
            )
        } else if (state.loading) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) { CircularProgressIndicator() }
        } else if (state.meals.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                EmptyState(
                    title = "No saved meals yet",
                    message = "Save a meal from the diary and it will show up here, ready to log in one tap.",
                )
                OutlinedButton(onClick = onCreate) { Text("Create a saved meal") }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.meals, key = { it.id }) { meal ->
                    Card(
                        onClick = { viewModel.open(meal.id) },
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                meal.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "${meal.itemCount} item(s) · ${formatNumber(meal.totalGrams, 0)} g",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                "${formatKcal(meal.nutrients.caloriesKcal)} kcal · " +
                                    "P ${formatNumber(meal.nutrients.proteinG, 1)} · " +
                                    "C ${formatNumber(meal.nutrients.carbsG, 1)} · " +
                                    "F ${formatNumber(meal.nutrients.fatG, 1)}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                item {
                    FilledTonalButton(
                        onClick = onCreate,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Create a saved meal") }
                }
            }
        }
    }

    state.message?.let { message ->
        if (message != "Logged" && !message.startsWith("Logged ")) {
            LaunchedEffect(message) { viewModel.consumeMessage() }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete saved meal?") },
            text = { Text("This removes the template. Meals already logged stay in your diary.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    open?.let { viewModel.delete(it.meal.id) }
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedMealDetail(
    bundle: SavedMealBundle,
    meal: String,
    onMeal: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "${formatKcal(bundle.meal.nutrients.caloriesKcal)} kcal",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "P ${formatNumber(bundle.meal.nutrients.proteinG, 1)} g · " +
                            "C ${formatNumber(bundle.meal.nutrients.carbsG, 1)} g · " +
                            "F ${formatNumber(bundle.meal.nutrients.fatG, 1)} g",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        item {
            Text("Add to meal", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DEFAULT_MEALS.forEach { option ->
                    FilterChip(
                        selected = meal == option,
                        onClick = { onMeal(option) },
                        label = { Text(option) },
                    )
                }
            }
        }
        item {
            Text("Items", style = MaterialTheme.typography.titleSmall)
        }
        items(bundle.items, key = { it.id }) { item ->
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(item.foodName, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${formatNumber(item.grams, 0)} g",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(
                    "${formatKcal(item.nutrients.caloriesKcal)} kcal",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider(Modifier.padding(top = 4.dp))
            }
        }
    }
}
