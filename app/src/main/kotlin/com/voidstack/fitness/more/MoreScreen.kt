@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.voidstack.fitness.more

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.database.mapper.ThemeMode
import com.voidstack.fitness.domain.calc.ExerciseCreditMode
import com.voidstack.fitness.goals.DEFAULT_MEALS
import com.voidstack.fitness.ui.components.NumericTextField
import com.voidstack.fitness.ui.components.formatKcal
import com.voidstack.fitness.ui.components.formatNumber
import kotlinx.datetime.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/**
 * More: profile, goals and the settings that actually change the numbers.
 *
 * Nutrition settings are deliberately not buried behind a "developer options"
 * veil — net carbs and exercise credit are the two switches most likely to make
 * a user's numbers look "wrong", so they sit in the open with a live preview of
 * today's targets above them.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MoreScreen(
    onEditProfile: () -> Unit,
    onEditGoals: () -> Unit,
    onOpenSavedMeals: () -> Unit,
    onOpenRecipes: () -> Unit,
    onOpenCustomFoods: () -> Unit,
    onOpenDayGoals: () -> Unit,
    onOpenMeasurements: () -> Unit = {},
    onOpenPhotos: () -> Unit = {},
    onOpenFasting: () -> Unit = {},
    onOpenBackup: () -> Unit = {},
    onOpenHealthConnect: () -> Unit = {},
    onOpenAiSettings: () -> Unit = {},
    onOpenCoach: () -> Unit = {},
    viewModel: MoreViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showWaterDialog by remember { mutableStateOf(false) }
    var showMealSplit by remember { mutableStateOf(false) }
    var showWeekday by remember { mutableStateOf(false) }

    Scaffold(topBar = { TopAppBar(title = { Text("More") }) }) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
        ) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                    ),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Today's targets", style = MaterialTheme.typography.labelMedium)
                        Text(
                            "${formatKcal(state.targets?.caloriesKcal ?: 0.0)} kcal",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        state.targets?.let { targets ->
                            Text(
                                "P ${formatNumber(targets.proteinG, 0)} g · " +
                                    "C ${formatNumber(targets.carbsG, 0)} g · " +
                                    "F ${formatNumber(targets.fatG, 0)} g",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Text(
                            state.settings.goalType.name.lowercase()
                                .replaceFirstChar { it.uppercase() } +
                                " · " + state.settings.macroMode.name.lowercase(),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            item { SectionHeader("Profile") }
            item {
                ListItem(
                    headlineContent = { Text("Edit profile & goals") },
                    supportingContent = {
                        Text(
                            "${state.settings.profile.ageYears} y · " +
                                "${formatNumber(state.settings.profile.heightCm, 0)} cm · " +
                                "${formatNumber(state.settings.profile.weightKg, 1)} kg",
                        )
                    },
                    leadingContent = { Icon(Icons.Filled.Person, contentDescription = null) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                    modifier = Modifier.clickable(onClick = onEditProfile),
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Goal for a single day") },
                    supportingContent = { Text("Override a wedding, a long run, a fast") },
                    leadingContent = { Icon(Icons.Filled.Restaurant, contentDescription = null) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                    modifier = Modifier.clickable(onClick = onOpenDayGoals),
                )
            }

            item { SectionHeader("Library") }
            item {
                ListItem(
                    headlineContent = { Text("Saved meals") },
                    leadingContent = { Icon(Icons.Filled.Restaurant, contentDescription = null) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                    modifier = Modifier.clickable(onClick = onOpenSavedMeals),
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Recipes") },
                    supportingContent = { Text("Multi-ingredient dishes with cooked yield") },
                    leadingContent = { Icon(Icons.Filled.Restaurant, contentDescription = null) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                    modifier = Modifier.clickable(onClick = onOpenRecipes),
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Custom foods") },
                    leadingContent = { Icon(Icons.Filled.Restaurant, contentDescription = null) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                    modifier = Modifier.clickable(onClick = onOpenCustomFoods),
                )
            }

            item { SectionHeader("Tracking") }
            item {
                ListItem(
                    headlineContent = { Text("Fasting") },
                    supportingContent = { Text("Protocols, live timer and history") },
                    leadingContent = { Icon(Icons.Filled.Timer, contentDescription = null) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                    modifier = Modifier.clickable(onClick = onOpenFasting),
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Body measurements") },
                    supportingContent = { Text("Waist, neck, hips, limbs and body fat") },
                    leadingContent = { Icon(Icons.Filled.Straighten, contentDescription = null) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                    modifier = Modifier.clickable(onClick = onOpenMeasurements),
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Progress photos") },
                    supportingContent = { Text("Private timeline and side-by-side compare") },
                    leadingContent = { Icon(Icons.Filled.CameraAlt, contentDescription = null) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                    modifier = Modifier.clickable(onClick = onOpenPhotos),
                )
            }

            item { SectionHeader("Data") }
            item {
                ListItem(
                    headlineContent = { Text("Health Connect") },
                    supportingContent = {
                        Text("Sync meals, water, body metrics and workouts on this device")
                    },
                    leadingContent = {
                        Icon(Icons.Filled.HealthAndSafety, contentDescription = null)
                    },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                    modifier = Modifier.clickable(onClick = onOpenHealthConnect),
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Backup & export") },
                    supportingContent = { Text("Full JSON backup or CSV spreadsheet archive") },
                    leadingContent = { Icon(Icons.Filled.Archive, contentDescription = null) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                    modifier = Modifier.clickable(onClick = onOpenBackup),
                )
            }

            item { SectionHeader("Optional AI") }
            item {
                ListItem(
                    headlineContent = { Text("AI features") },
                    supportingContent = {
                        Text(
                            when {
                                !state.aiEnabled ->
                                    "Off — everything works offline. Add your own key to unlock extras"
                                state.aiTextReady ->
                                    "On · ${state.aiProviderLabel}" +
                                        if (state.aiVisionReady) " · photo scan available" else ""
                                else -> "On but incomplete — set a key and model ids"
                            },
                        )
                    },
                    leadingContent = {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null)
                    },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                    modifier = Modifier.clickable(onClick = onOpenAiSettings),
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Ask the coach") },
                    supportingContent = {
                        Text(
                            if (state.aiTextReady) "Chat about your last 14 days"
                            else "See your 14-day digest and rule-based insights",
                        )
                    },
                    leadingContent = { Icon(Icons.Filled.Psychology, contentDescription = null) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                    modifier = Modifier.clickable(onClick = onOpenCoach),
                )
            }

            item { SectionHeader("Nutrition") }
            item {
                SwitchRow(
                    title = "Net carbs",
                    subtitle = "Subtract fibre from total carbs on the dashboard and diary",
                    checked = state.settings.netCarbsMode,
                    onCheckedChange = viewModel::setNetCarbs,
                )
            }
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text("Exercise calories", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "How much of a workout adds back to the daily budget",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        ExerciseCreditMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.settings.exerciseCreditMode == mode,
                                onClick = { viewModel.setExerciseCredit(mode) },
                                label = {
                                    Text(
                                        when (mode) {
                                            ExerciseCreditMode.IGNORE -> "0%"
                                            ExerciseCreditMode.HALF -> "50%"
                                            ExerciseCreditMode.FULL -> "100%"
                                        },
                                    )
                                },
                            )
                        }
                    }
                }
            }
            item {
                ListItem(
                    headlineContent = { Text("Water goal") },
                    supportingContent = {
                        Text("${formatNumber((state.settings.waterGoalMl).toDouble(), 0)} ml per day")
                    },
                    leadingContent = { Icon(Icons.Filled.WaterDrop, contentDescription = null) },
                    modifier = Modifier.clickable { showWaterDialog = true },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Per-meal targets") },
                    supportingContent = {
                        Text(
                            if (state.mealTargets.isEmpty()) "Default 25 / 30 / 35 / 10 split"
                            else state.mealTargets.joinToString(" · ") {
                                "${it.mealName.take(1)} ${formatNumber(it.caloriesKcal, 0)}"
                            },
                        )
                    },
                    modifier = Modifier.clickable { showMealSplit = true },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Weekday calorie cycling") },
                    supportingContent = {
                        Text(
                            if (state.weekdayMultipliers.isEmpty()) "Off — same goal every day"
                            else state.weekdayMultipliers.entries.joinToString(" · ") {
                                "${it.key.name.take(3)} ${formatNumber(it.value, 2)}×"
                            },
                        )
                    },
                    modifier = Modifier.clickable { showWeekday = true },
                )
            }

            item { SectionHeader("Appearance") }
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text("Theme", style = MaterialTheme.typography.titleSmall)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.settings.themeMode == mode,
                                onClick = { viewModel.setTheme(mode) },
                                label = {
                                    Text(
                                        when (mode) {
                                            ThemeMode.SYSTEM -> "System"
                                            ThemeMode.LIGHT -> "Light"
                                            ThemeMode.DARK -> "Dark"
                                            ThemeMode.AMOLED -> "AMOLED"
                                        },
                                    )
                                },
                            )
                        }
                    }
                }
            }
            item {
                SwitchRow(
                    title = "Material You colours",
                    subtitle = "Use the wallpaper palette on Android 12+",
                    checked = state.settings.useDynamicColor,
                    onCheckedChange = viewModel::setDynamicColor,
                )
            }

            item { SectionHeader("About") }
            item {
                ListItem(
                    headlineContent = { Text("VoidFit") },
                    supportingContent = {
                        Text("Offline-first nutrition tracking. Your data stays on this device.")
                    },
                    leadingContent = { Icon(Icons.Filled.Settings, contentDescription = null) },
                )
            }
        }
    }

    if (showWaterDialog) {
        WaterGoalDialog(
            currentMl = state.settings.waterGoalMl,
            onDismiss = { showWaterDialog = false },
            onSave = { ml ->
                showWaterDialog = false
                viewModel.setWaterGoal(ml)
            },
        )
    }

    if (showMealSplit) {
        MealSplitDialog(
            current = state.mealTargets,
            totalKcal = state.targets?.caloriesKcal ?: 0.0,
            onDismiss = { showMealSplit = false },
            onSave = { percentages ->
                showMealSplit = false
                viewModel.saveMealSplit(percentages)
            },
            onReset = {
                showMealSplit = false
                viewModel.resetMealSplit()
            },
        )
    }

    if (showWeekday) {
        WeekdayDialog(
            multipliers = state.weekdayMultipliers,
            onDismiss = { showWeekday = false },
            onSet = viewModel::setWeekdayMultiplier,
            onClear = {
                showWeekday = false
                viewModel.clearWeekdayCycling()
            },
        )
    }
}

@Composable
private fun SectionHeader(text: String) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)) {
        HorizontalDivider()
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun WaterGoalDialog(
    currentMl: Int,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit,
) {
    var text by remember { mutableStateOf(currentMl.toString()) }
    val parsed = text.toIntOrNull()
    val waterError = when {
        text.isBlank() -> null
        parsed == null -> "Enter a number"
        parsed !in 250..8000 -> "Enter 250–8000 ml"
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Daily water goal") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                NumericTextField(
                    value = text,
                    onValueChange = { input -> text = input.filter(Char::isDigit).take(5) },
                    label = "Millilitres",
                    keyboardType = KeyboardType.Number,
                    isError = waterError != null,
                    supportingText = waterError,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1500, 2000, 2500, 3000, 3500).forEach { preset ->
                        FilterChip(
                            selected = text == preset.toString(),
                            onClick = { text = preset.toString() },
                            label = { Text("${preset / 1000.0} L") },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { parsed?.let(onSave) },
                enabled = waterError == null && parsed != null && parsed in 250..8000,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun MealSplitDialog(
    current: List<com.voidstack.fitness.domain.calc.MealTarget>,
    totalKcal: Double,
    onDismiss: () -> Unit,
    onSave: (Map<String, Double>) -> Unit,
    onReset: () -> Unit,
) {
    val defaults = mapOf(
        "Breakfast" to 25.0, "Lunch" to 30.0, "Dinner" to 35.0, "Snacks" to 10.0,
    )
    val starting = remember {
        if (current.isEmpty()) defaults
        else DEFAULT_MEALS.associateWith { meal ->
            val kcal = current.firstOrNull { it.mealName == meal }?.caloriesKcal ?: 0.0
            if (totalKcal > 0) kcal / totalKcal * 100.0 else 0.0
        }
    }
    val values = remember {
        mutableStateMapOf<String, Double>().apply { putAll(starting) }
    }
    val sum = values.values.sum()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Per-meal targets") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Drag to set each meal's share. Totals should reach 100%.",
                    style = MaterialTheme.typography.bodySmall,
                )
                DEFAULT_MEALS.forEach { meal ->
                    val pct = values[meal] ?: 0.0
                    Column {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(meal, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${formatNumber(pct, 0)}% · " +
                                    formatKcal(totalKcal * pct / 100.0),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Slider(
                            value = pct.toFloat(),
                            onValueChange = { values[meal] = it.toDouble() },
                            valueRange = 0f..100f,
                        )
                    }
                }
                Text(
                    "Total ${formatNumber(sum, 0)}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (kotlin.math.abs(sum - 100.0) <= 1.0) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(values) },
                enabled = kotlin.math.abs(sum - 100.0) <= 1.0,
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onReset) { Text("Reset") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WeekdayDialog(
    multipliers: Map<DayOfWeek, Double>,
    onDismiss: () -> Unit,
    onSet: (DayOfWeek, Double) -> Unit,
    onClear: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Weekday cycling") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Scale each weekday's calories. A multiplier of 1.00 leaves the day alone.",
                    style = MaterialTheme.typography.bodySmall,
                )
                DayOfWeek.entries.forEach { day ->
                    val value = multipliers[day] ?: 1.0
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            day.name.lowercase().replaceFirstChar { it.uppercase() }
                                .let { label ->
                                    // Prefer the locale's short name when available.
                                    runCatching {
                                        java.time.DayOfWeek.valueOf(day.name)
                                            .getDisplayName(TextStyle.SHORT, Locale.getDefault())
                                    }.getOrDefault(label)
                                },
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            "${formatNumber(value, 2)}×",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        androidx.compose.material3.OutlinedButton(
                            onClick = {
                                val next = if (value >= 1.5) 0.5 else value + 0.25
                                onSet(day, next)
                            },
                        ) { Text("+") }
                        androidx.compose.material3.TextButton(
                            onClick = {
                                val next = if (value <= 0.5) 1.5 else value - 0.25
                                onSet(day, next)
                            },
                        ) { Text("−") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = { TextButton(onClick = onClear) { Text("Clear all") } },
    )
}
