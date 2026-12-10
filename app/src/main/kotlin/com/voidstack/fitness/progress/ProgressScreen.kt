package com.voidstack.fitness.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.domain.analytics.FoodContribution
import com.voidstack.fitness.domain.analytics.Insight
import com.voidstack.fitness.domain.analytics.InsightSeverity
import com.voidstack.fitness.domain.analytics.NutrientAnalysis
import com.voidstack.fitness.domain.analytics.WeeklyDigest
import com.voidstack.fitness.domain.analytics.WeeklyDigestBuilder
import com.voidstack.fitness.domain.calc.AdaptiveTdeeResult
import com.voidstack.fitness.ui.components.formatKcal
import com.voidstack.fitness.ui.components.formatNumber
import com.voidstack.fitness.ui.components.formatSigned
import kotlin.math.roundToInt

/**
 * Progress: the evidence tab.
 *
 * A weight chart that shows raw weigh-ins and the trend together, then the
 * analysis that answers "why": which foods drive each nutrient, what last week
 * actually looked like, and whether the calorie target still matches observed
 * energy expenditure. Every card links back to the diary data that produced it.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProgressScreen(
    onLogWeight: () -> Unit,
    onOpenMeasurements: () -> Unit = {},
    onOpenPhotos: () -> Unit = {},
    onOpenFasting: () -> Unit = {},
    onOpenCoach: () -> Unit = {},
    viewModel: ProgressViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var digestTab by remember { mutableStateOf(0) }
    var nutrientKey by remember { mutableStateOf("calories") }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Progress") }) },
        snackbarHost = { SnackbarHost(snackbar) },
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
                    StatCard("Streak", "${state.streakDays}", "days", Modifier.weight(1f))
                    StatCard("On target", formatNumber(state.adherencePct, 0), "%", Modifier.weight(1f))
                    StatCard("30-day avg", formatKcal(state.averageKcal), "kcal", Modifier.weight(1f))
                }
            }

            item {
                WeightChartCard(
                    state = state,
                    onWindow = viewModel::setChartWindow,
                    onLogWeight = onLogWeight,
                )
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onOpenMeasurements, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Straighten, contentDescription = null)
                        Spacer(Modifier.size(6.dp))
                        Text("Measurements")
                    }
                    OutlinedButton(onClick = onOpenPhotos, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.CameraAlt, contentDescription = null)
                        Spacer(Modifier.size(6.dp))
                        Text("Photos")
                    }
                    OutlinedButton(onClick = onOpenFasting, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Timer, contentDescription = null)
                        Spacer(Modifier.size(6.dp))
                        Text("Fasting")
                    }
                }
            }

            state.latest?.let { latest ->
                item {
                    MeasurementSummaryCard(latest, state, onOpenMeasurements)
                }
            }

            item {
                AdaptiveTdeeCard(
                    result = state.tdee,
                    currentTarget = state.currentCaloriesTarget,
                    onApply = viewModel::applyTdee,
                )
            }

            if (state.insights.isNotEmpty()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Coach",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        androidx.compose.material3.TextButton(onClick = onOpenCoach) {
                            Text("Ask")
                        }
                    }
                }
                items(state.insights, key = { it.id }) { InsightCard(it) }
            } else if (state.loaded) {
                item {
                    androidx.compose.material3.OutlinedCard(
                        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenCoach),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Ask the coach", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "See a 14-day digest of your logs. Works without AI.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item {
                FoodAnalysisCard(
                    state = state,
                    selectedKey = nutrientKey,
                    onSelectKey = { nutrientKey = it },
                    onWindow = viewModel::setAnalysisWindow,
                )
            }

            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Digests", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    FilterChip(
                        selected = digestTab == 0,
                        onClick = { digestTab = 0 },
                        label = { Text("Weekly") },
                    )
                    Spacer(Modifier.size(8.dp))
                    FilterChip(
                        selected = digestTab == 1,
                        onClick = { digestTab = 1 },
                        label = { Text("Monthly") },
                    )
                }
            }
            val cards = if (digestTab == 0) state.weeklyDigests else state.monthlyDigests
            if (cards.isEmpty()) {
                item {
                    Text(
                        "Log meals for a week and the digest fills in automatically.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(cards, key = { it.label }) { card -> DigestCard(card) }
            }
        }
    }
}

@Composable
private fun WeightChartCard(
    state: ProgressState,
    onWindow: (ChartWindow) -> Unit,
    onLogWeight: () -> Unit,
) {
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.MonitorWeight, contentDescription = null)
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text("Weight trend", style = MaterialTheme.typography.titleMedium)
                    Text(
                        state.latestWeightKg?.let {
                            "${formatNumber(it, 1)} kg" +
                                state.weightChangeKg?.let { delta -> " (" + formatSigned(delta, " kg") + ")" }
                                    .orEmpty()
                        } ?: "No weigh-ins yet",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                TextButton(onClick = onLogWeight) { Text("Log") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ChartWindow.entries.forEach { window ->
                    FilterChip(
                        selected = state.chartWindow == window,
                        onClick = { onWindow(window) },
                        label = { Text(window.label) },
                    )
                }
            }

            if (state.chartPoints.size < 2) {
                Text(
                    "Two weigh-ins are enough to draw a trend line. Daily water noise is smoothed with an EWMA.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                WeightChart(state.chartPoints, state.targetWeightKg)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    LegendDot(MaterialTheme.colorScheme.primary, "Trend")
                    LegendDot(MaterialTheme.colorScheme.secondary, "Weigh-ins")
                    state.targetWeightKg?.let {
                        LegendDot(MaterialTheme.colorScheme.tertiary, "Target ${formatNumber(it, 1)} kg")
                    }
                }
            }
        }
    }
}

@Composable
private fun WeightChart(points: List<WeightPoint>, targetKg: Double?) {
    val raw = MaterialTheme.colorScheme.secondary
    val trend = MaterialTheme.colorScheme.primary
    val target = MaterialTheme.colorScheme.tertiary
    val minY = (points.minOf { it.rawKg } to points.maxOf { it.rawKg }).let { (lo, hi) ->
        listOfNotNull(lo, hi, targetKg).let { values ->
            values.min() - 1.0 to values.max() + 1.0
        }
    }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(200.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        val pad = 12.dp.toPx()
        val left = points.first().date.toEpochDays().toFloat()
        val right = points.last().date.toEpochDays().toFloat().coerceAtLeast(left + 1f)
        fun x(day: Int): Float = pad + (day - left) / (right - left) * (size.width - pad * 2)
        fun y(kg: Double): Float {
            val t = ((kg - minY.first) / (minY.second - minY.first)).toFloat()
            return size.height - pad - t * (size.height - pad * 2)
        }

        targetKg?.let {
            drawLine(
                color = target,
                start = Offset(pad, y(it)),
                end = Offset(size.width - pad, y(it)),
                strokeWidth = 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)),
            )
        }

        val trendPath = Path()
        points.forEachIndexed { index, point ->
            val px = x(point.date.toEpochDays())
            val py = y(point.trendKg)
            if (index == 0) trendPath.moveTo(px, py) else trendPath.lineTo(px, py)
        }
        drawPath(trendPath, color = trend, style = Stroke(width = 3.dp.toPx()))

        points.forEach { point ->
            drawCircle(raw, radius = 2.5.dp.toPx(), center = Offset(x(point.date.toEpochDays()), y(point.rawKg)))
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(formatNumber(minY.first + 1.0, 1) + " kg", style = MaterialTheme.typography.labelSmall)
        Text(formatNumber(minY.second - 1.0, 1) + " kg", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun MeasurementSummaryCard(
    latest: com.voidstack.fitness.database.mapper.BodyMeasurementModel,
    state: ProgressState,
    onOpen: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Measurements", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onOpen) { Text("Manage") }
            }
            Text(
                latest.date.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val parents = state.measurements.filter { it.date < latest.date }
            val previous = parents.maxByOrNull { it.date }
            MeasurementDelta("Waist", latest.waistCm, previous?.waistCm, "cm")
            MeasurementDelta("Hips", latest.hipsCm, previous?.hipsCm, "cm")
            MeasurementDelta("Body fat", latest.bodyFatPercent, previous?.bodyFatPercent, "%")
        }
    }
}

@Composable
private fun MeasurementDelta(label: String, current: Double?, previous: Double?, unit: String) {
    if (current == null) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        Text(
            "${formatNumber(current, 1)} $unit" +
                if (previous != null) " (" + formatSigned(current - previous, " $unit") + ")" else "",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun AdaptiveTdeeCard(
    result: AdaptiveTdeeResult?,
    currentTarget: Double,
    onApply: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.TrendingUp, contentDescription = null)
                Text(
                    "Adaptive TDEE",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 8.dp).weight(1f),
                )
                if (currentTarget > 0) {
                    Text(
                        "Target ${currentTarget.roundToInt()}",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            if (result == null || !result.isActionable) {
                Text(
                    result?.message ?: "Log meals and weigh-ins for two weeks to unlock a check-in.",
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                Text(
                    "Observed TDEE ≈ ${result.observedTdeeKcal!!.roundToInt()} kcal",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(result.message, style = MaterialTheme.typography.bodySmall)
                Text(
                    "Confidence ${result.confidence.name.lowercase()} · " +
                        "${result.loggedDays} logged days in the last ${result.daysAnalyzed}. " +
                        "Weigh-in noise is smoothed; under-logging lowers the estimate.",
                    style = MaterialTheme.typography.labelSmall,
                )
                result.suggestedTargetKcal?.let { suggested ->
                    Button(onClick = onApply, modifier = Modifier.fillMaxWidth()) {
                        Text("Apply updated calorie goal (${suggested.roundToInt()} kcal)")
                    }
                }
            }
        }
    }
}

@Composable
private fun InsightCard(insight: Insight) {
    val container = when (insight.severity) {
        InsightSeverity.POSITIVE -> MaterialTheme.colorScheme.primaryContainer
        InsightSeverity.ATTENTION -> MaterialTheme.colorScheme.errorContainer
        InsightSeverity.NEUTRAL -> MaterialTheme.colorScheme.surfaceVariant
    }
    Card(colors = CardDefaults.cardColors(containerColor = container)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(insight.title, style = MaterialTheme.typography.titleSmall)
            Text(insight.body, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FoodAnalysisCard(
    state: ProgressState,
    selectedKey: String,
    onSelectKey: (String) -> Unit,
    onWindow: (Int) -> Unit,
) {
    val report = state.analysis
    val nutrients = listOfNotNull(
        report?.calories,
        report?.protein,
        report?.carbs,
        report?.fat,
        report?.sugar,
        report?.sodium,
        report?.saturatedFat,
        report?.fiber,
    )
    val selected = nutrients.firstOrNull { it.nutrientKey == selectedKey } ?: nutrients.firstOrNull()

    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("What drives your numbers", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.analysisWindow == 7,
                    onClick = { onWindow(7) },
                    label = { Text("7 days") },
                )
                FilterChip(
                    selected = state.analysisWindow == 30,
                    onClick = { onWindow(30) },
                    label = { Text("30 days") },
                )
            }
            if (selected == null) {
                Text(
                    "No entries in this window yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    nutrients.forEach { nutrient ->
                        FilterChip(
                            selected = nutrient.nutrientKey == selected.nutrientKey,
                            onClick = { onSelectKey(nutrient.nutrientKey) },
                            label = { Text(nutrient.nutrientLabel) },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${formatNumber(selected.total, 0)} ${selected.unit} total",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            "${formatNumber(selected.dailyAverage, 1)} ${selected.unit}/day across " +
                                "${report?.windowDays ?: state.analysisWindow} days",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    selected.highestDayValue.takeIf { it > 0 }?.let { high ->
                        Text(
                            "Peak ${formatNumber(high, 0)}",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                HorizontalDivider()
                if (selected.top.isEmpty()) {
                    Text("Nothing logged for this nutrient.", style = MaterialTheme.typography.bodySmall)
                } else {
                    selected.top.take(6).forEach { contribution ->
                        ContributionRow(contribution, selected)
                    }
                }
            }
        }
    }
}

@Composable
private fun ContributionRow(contribution: FoodContribution, nutrient: NutrientAnalysis) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                contribution.foodName,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${formatNumber(contribution.totalValue, 0)} ${nutrient.unit}",
                style = MaterialTheme.typography.labelMedium,
            )
        }
        LinearProgressIndicator(
            progress = { (contribution.percentOfTotal / 100.0).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
        )
        Text(
            "${formatNumber(contribution.percentOfTotal, 0)}% · " +
                "${contribution.occurrences}× on ${contribution.daysConsumed} days",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DigestCard(card: DigestCard) {
    val digest = card.digest
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(card.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(
                    "${digest.daysLogged}/${digest.windowDays} days",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Text(
                "${formatKcal(digest.averageCalories)} kcal/day · " +
                    "P ${formatNumber(digest.averageProtein, 0)} · " +
                    "C ${formatNumber(digest.averageCarbs, 0)} · " +
                    "F ${formatNumber(digest.averageFat, 0)} g",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                WeeklyDigestBuilder.summarize(digest),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Adherence ${(digest.adherenceRate * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                )
                digest.trendWeightChangeKg?.let {
                    Text("Trend ${formatSigned(it, " kg", 2)}", style = MaterialTheme.typography.labelSmall)
                }
                if (digest.fastingDays > 0) {
                    Text("${digest.fastingDays} fasts", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
private fun StatCard(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(unit, style = MaterialTheme.typography.labelSmall)
        }
    }
}
