package com.voidstack.fitness.diary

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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.goals.DEFAULT_MEALS

/**
 * Copy a day (or one meal) across several dates.
 *
 * The list scrolls from the day after the source forward two weeks, which covers
 * the two real cases — "meal prep for the week" and "clone yesterday onto
 * tomorrow". Dates that already hold entries are marked so nobody silently
 * doubles up a day they already logged.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CopyDayScreen(
    onBack: () -> Unit,
    onDone: () -> Unit,
    viewModel: CopyDayViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Copy day") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        bottomBar = {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.message?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    onClick = viewModel::copy,
                    enabled = state.canCopy && !state.copying,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val count = state.selectedTargets.size
                    Text(
                        when {
                            state.copying -> "Copying…"
                            state.done -> "Done"
                            count == 0 -> "Pick at least one day"
                            else -> "Copy to $count day${if (count == 1) "" else "s"}"
                        },
                    )
                }
                if (state.done) {
                    TextButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
                        Text("Back to diary")
                    }
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Copying from", style = MaterialTheme.typography.labelMedium)
                        Text(
                            state.sourceDate.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "${state.sourceCount} item(s)" +
                                state.sourceMeals.entries.joinToString(
                                    prefix = " · ",
                                    separator = ", ",
                                ) { (meal, n) -> "$meal $n" },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(
                        CopyMode.WHOLE_DAY to "Whole day",
                        CopyMode.MEAL to "One meal",
                    ).forEachIndexed { index, (mode, label) ->
                        SegmentedButton(
                            selected = state.mode == mode,
                            onClick = { viewModel.setMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index, 2),
                        ) { Text(label) }
                    }
                }
            }

            if (state.mode == CopyMode.MEAL) {
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DEFAULT_MEALS.forEach { meal ->
                            FilterChip(
                                selected = state.selectedMeal == meal,
                                onClick = { viewModel.setMeal(meal) },
                                label = {
                                    Text(
                                        "$meal${state.sourceMeals[meal]?.let { " ($it)" }.orEmpty()}",
                                    )
                                },
                            )
                        }
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(
                        onClick = viewModel::selectAllEmpty,
                        label = { Text("Select empty days") },
                    )
                    AssistChip(
                        onClick = viewModel::clearSelection,
                        label = { Text("Clear") },
                    )
                }
            }

            items(state.targets, key = { it.date.toString() }) { target ->
                Card(
                    onClick = { viewModel.toggleTarget(target.date) },
                    colors = CardDefaults.cardColors(
                        containerColor = if (target.selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    ),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = target.selected,
                            onCheckedChange = { viewModel.toggleTarget(target.date) },
                        )
                        Column(Modifier.weight(1f)) {
                            Text(target.date.toString(), style = MaterialTheme.typography.bodyLarge)
                            if (target.hasEntries) {
                                Text(
                                    "Already has entries",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
