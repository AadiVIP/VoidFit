package com.voidstack.fitness.progress

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.ui.components.EmptyState
import com.voidstack.fitness.ui.components.formatKcal
import com.voidstack.fitness.ui.components.formatNumber
import com.voidstack.fitness.ui.components.formatSigned

/**
 * Progress.
 *
 * A thirty-day bar strip rather than a line chart: the question users actually
 * ask is "did I stay inside my budget this month", which bars answer at a glance
 * and a smoothed line hides. Weigh-ins are listed below because the trend only
 * matters next to when it was measured.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProgressScreen(
    onLogWeight: () -> Unit,
    viewModel: ProgressViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { TopAppBar(title = { Text("Progress") }) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    StatCard(
                        label = "Streak",
                        value = "${state.streakDays}",
                        unit = "days",
                        icon = { Icon(Icons.Filled.LocalFireDepartment, null) },
                        modifier = Modifier.weight(1f),
                    )
                    StatCard(
                        label = "On target",
                        value = formatNumber(state.adherencePct, 0),
                        unit = "%",
                        icon = { Icon(Icons.Filled.TrendingUp, null) },
                        modifier = Modifier.weight(1f),
                    )
                    StatCard(
                        label = "30-day avg",
                        value = formatKcal(state.averageKcal),
                        unit = "kcal",
                        icon = null,
                        modifier = Modifier.weight(1f),
                    )
                    StatCard(
                        label = "This week",
                        value = formatKcal(state.weeklyAverageKcal),
                        unit = "kcal",
                        icon = null,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            item {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Last 30 days", style = MaterialTheme.typography.titleMedium)
                        CalorieStrip(state.days)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LegendDot(MaterialTheme.colorScheme.primary, "On target")
                            LegendDot(MaterialTheme.colorScheme.tertiary, "Over or under")
                            LegendDot(MaterialTheme.colorScheme.surfaceVariant, "No log")
                        }
                        Text(
                            "${state.loggedDays} of 30 days logged · " +
                                "${state.onTargetDays} within 10% of target",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.MonitorWeight, contentDescription = null)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text("Weight", style = MaterialTheme.typography.titleSmall)
                            when {
                                state.latestWeightKg == null -> Text(
                                    "No weigh-ins yet",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                else -> Text(
                                    "${formatNumber(state.latestWeightKg!!, 1)} kg" +
                                        state.weightChangeKg?.let { " (" + formatSigned(it, " kg") + ")" }
                                            .orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                        androidx.compose.material3.TextButton(onClick = onLogWeight) {
                            Text("Log")
                        }
                    }
                }
            }

            if (state.weights.isEmpty()) {
                item {
                    EmptyState(
                        title = "No weigh-ins yet",
                        message = "Log your weight from the dashboard or the More tab and the trend appears here.",
                    )
                }
            } else {
                items(state.weights.reversed(), key = { it.id }) { weight ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(weight.date.toString(), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${formatNumber(weight.weightKg, 1)} kg" +
                                weight.bodyFatPercent?.let { " · ${formatNumber(it, 1)}% BF" }.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

/** Thirty cramped bars, one per day, coloured by adherence. */
@Composable
private fun CalorieStrip(days: List<CalorieDay>) {
    val maxKcal = days.maxOfOrNull { maxOf(it.consumedKcal, it.targetKcal) } ?: 1.0
    Row(
        modifier = Modifier.fillMaxWidth().height(96.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        days.forEach { day ->
            val height = if (maxKcal <= 0.0) 0f
            else (day.consumedKcal / maxKcal).toFloat().coerceIn(0.02f, 1f)
            val color = when {
                !day.logged -> MaterialTheme.colorScheme.surfaceVariant
                day.onTarget -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.tertiary
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .height((96 * height).dp)
                    .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                    .background(color),
            )
        }
    }
}

@Composable
private fun LegendDot(color: androidx.compose.ui.graphics.Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(color))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

@Composable
private fun StatCard(
    label: String,
    value: String,
    unit: String,
    icon: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                icon?.invoke()
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(start = if (icon != null) 4.dp else 0.dp),
                )
            }
            Text(
                value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(unit, style = MaterialTheme.typography.labelSmall)
        }
    }
}
