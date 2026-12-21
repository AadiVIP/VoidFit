@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.voidstack.fitness.onboarding

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.health.connect.client.PermissionController
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.healthconnect.HealthConnectPermissions
import com.voidstack.fitness.domain.calc.ExerciseCreditMode
import com.voidstack.fitness.domain.calc.MacroSplit
import com.voidstack.fitness.domain.calc.SafetyWarning
import com.voidstack.fitness.domain.calc.WeeklyRate
import com.voidstack.fitness.domain.model.ActivityLevel
import com.voidstack.fitness.domain.model.BmrFormula
import com.voidstack.fitness.domain.model.GoalType
import com.voidstack.fitness.domain.model.Sex
import com.voidstack.fitness.ui.components.NumericTextField
import com.voidstack.fitness.ui.components.formatNumber
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The first-run wizard.
 *
 * Six short steps rather than one long form: each screen asks for one kind of
 * information, the goal step shows the computed target live so the user sees the
 * consequence of their choices immediately, and the review step is the only
 * place they commit. Nothing is written to the database until [finish].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    onCancel: (() -> Unit)? = null,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val completed by viewModel.completed.collectAsStateWithLifecycle()

    androidx.compose.runtime.LaunchedEffect(completed) {
        if (completed) onFinished()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stepTitle(state.step)) },
                navigationIcon = {
                    when {
                        state.step != OnboardingStep.WELCOME -> {
                            IconButtonBack { viewModel.back() }
                        }
                        onCancel != null -> {
                            TextButton(onClick = onCancel) { Text("Cancel") }
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column(modifier = Modifier.padding(16.dp)) {
                state.error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (state.step != OnboardingStep.WELCOME) {
                        OutlinedButton(
                            onClick = { viewModel.back() },
                            modifier = Modifier.weight(1f),
                        ) { Text("Back") }
                    }
                    Button(
                        onClick = {
                            if (state.step == OnboardingStep.REVIEW) viewModel.finish()
                            else viewModel.next()
                        },
                        modifier = Modifier.weight(2f),
                        enabled = state.canAdvance() && !state.saving,
                    ) {
                        Text(
                            when (state.step) {
                                OnboardingStep.REVIEW -> if (state.saving) "Saving…" else "Start tracking"
                                else -> "Continue"
                            },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            LinearProgressIndicator(
                progress = { (state.step.index + 1).toFloat() / OnboardingStep.count },
                modifier = Modifier.fillMaxWidth(),
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (state.step) {
                    OnboardingStep.WELCOME -> WelcomeStep()
                    OnboardingStep.ABOUT_YOU -> AboutYouStep(state, viewModel)
                    OnboardingStep.ACTIVITY -> ActivityStep(state, viewModel)
                    OnboardingStep.GOAL -> GoalStep(state, viewModel)
                    OnboardingStep.MACROS -> MacroStep(state, viewModel)
                    OnboardingStep.REVIEW -> ReviewStep(state, viewModel)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

private fun stepTitle(step: OnboardingStep): String = when (step) {
    OnboardingStep.WELCOME -> "VoidFit"
    OnboardingStep.ABOUT_YOU -> "About you"
    OnboardingStep.ACTIVITY -> "Activity"
    OnboardingStep.GOAL -> "Your goal"
    OnboardingStep.MACROS -> "Macros"
    OnboardingStep.REVIEW -> "Review"
}

@Composable
private fun IconButtonBack(onClick: () -> Unit) {
    androidx.compose.material3.IconButton(onClick = onClick) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
    }
}

@Composable
private fun WelcomeStep() {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = "Everything stays on your device.",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "VoidFit calculates your calorie and macro targets with published equations, " +
                "tracks what you eat, and syncs with Health Connect if you want it to. " +
                "No account, no ads, no subscription.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Next, we'll set up", style = MaterialTheme.typography.titleSmall)
                listOf(
                    "Your body stats and activity level",
                    "A calorie goal with pace and safety checks",
                    "How you want to split protein, carbs and fat",
                ).forEach {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutYouStep(state: OnboardingState, vm: OnboardingViewModel) {
    val healthConnectLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract(),
    ) { granted -> vm.onHealthConnectPermissionsResult(granted) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (state.healthConnectAvailable) {
            HealthConnectImportCard(
                importing = state.healthConnectImporting,
                message = state.healthConnectMessage,
                onImport = {
                    if (!state.healthConnectImporting) {
                        healthConnectLauncher.launch(
                            setOf(
                                HealthConnectPermissions.READ_WEIGHT,
                                HealthConnectPermissions.READ_BODY_FAT,
                                HealthConnectPermissions.READ_HEIGHT,
                            ),
                        )
                    }
                },
            )
        }

        SectionLabel("Biological sex", "Used only for BMR equations.")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            Sex.entries.forEachIndexed { index, sex ->
                SegmentedButton(
                    selected = state.sex == sex,
                    onClick = { vm.setSex(sex) },
                    shape = SegmentedButtonDefaults.itemShape(index, Sex.entries.size),
                ) { Text(sex.label()) }
            }
        }

        NumericTextField(
            label = "Age",
            value = state.ageInput,
            suffix = "years",
            keyboardType = KeyboardType.Number,
            isError = state.ageError != null,
            supportingText = state.ageError,
            onValueChange = vm::setAgeInput,
            modifier = Modifier.fillMaxWidth(),
        )

        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(
                com.voidstack.fitness.domain.model.UnitSystem.METRIC to "Metric",
                com.voidstack.fitness.domain.model.UnitSystem.IMPERIAL to "Imperial",
            ).forEachIndexed { index, (system, label) ->
                SegmentedButton(
                    selected = state.unitSystem == system,
                    onClick = { vm.setUnitSystem(system) },
                    shape = SegmentedButtonDefaults.itemShape(index, 2),
                ) { Text(label) }
            }
        }

        // Independent height unit chip: a kg user can still type ft + in.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Height unit",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            FilterChip(
                selected = state.heightUnit == HeightUnit.CM,
                onClick = { vm.setHeightUnit(HeightUnit.CM) },
                label = { Text("cm") },
            )
            FilterChip(
                selected = state.heightUnit == HeightUnit.FT_IN,
                onClick = { vm.setHeightUnit(HeightUnit.FT_IN) },
                label = { Text("ft·in") },
            )
        }
        if (state.heightUnit == HeightUnit.CM) {
            NumericTextField(
                label = "Height",
                value = state.heightCmInput,
                suffix = "cm",
                isError = state.heightError != null,
                supportingText = state.heightError,
                onValueChange = vm::setHeightCmInput,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumericTextField(
                    label = "Feet",
                    value = state.heightFeetInput,
                    suffix = "ft",
                    keyboardType = KeyboardType.Number,
                    isError = state.heightFeetError != null,
                    supportingText = state.heightFeetError,
                    onValueChange = vm::setHeightFeetInput,
                    modifier = Modifier.weight(1f),
                )
                NumericTextField(
                    label = "Inches",
                    value = state.heightInchesInput,
                    suffix = "in",
                    isError = state.heightInchesError != null || state.heightTotalError != null,
                    supportingText = state.heightInchesError ?: state.heightTotalError,
                    onValueChange = vm::setHeightInchesInput,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Independent weight unit chip.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Weight unit",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            FilterChip(
                selected = state.weightUnit == WeightUnit.KG,
                onClick = { vm.setWeightUnit(WeightUnit.KG) },
                label = { Text("kg") },
            )
            FilterChip(
                selected = state.weightUnit == WeightUnit.LB,
                onClick = { vm.setWeightUnit(WeightUnit.LB) },
                label = { Text("lb") },
            )
        }
        NumericTextField(
            label = "Weight",
            value = state.weightInput,
            suffix = if (state.weightUnit == WeightUnit.LB) "lb" else "kg",
            isError = state.weightError != null,
            supportingText = state.weightError,
            onValueChange = vm::setWeightInput,
            modifier = Modifier.fillMaxWidth(),
        )

        NumericTextField(
            label = "Body fat % (optional)",
            value = state.bodyFatInput,
            suffix = "%",
            isError = state.bodyFatError != null,
            supportingText = state.bodyFatError,
            onValueChange = vm::setBodyFatInput,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = "Body fat unlocks the Katch-McArdle equation, which is more accurate when " +
                "you know your lean mass.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SectionLabel("BMR formula")
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BmrFormula.entries.forEach { formula ->
                FormulaRow(
                    formula = formula,
                    selected = state.formula == formula,
                    enabled = formula != BmrFormula.KATCH_MCARDLE || state.katchMcArdleUnlocked,
                    onClick = { vm.setFormula(formula) },
                )
            }
        }
        if (state.ageYears?.let { it < 18 } == true) {
            InfoNote(
                "Under 18, the Schofield paediatric equation is used automatically, " +
                    "and weight-loss targets are not generated.",
                critical = true,
            )
        }
    }
}

@Composable
private fun HealthConnectImportCard(
    importing: Boolean,
    message: String?,
    onImport: () -> Unit,
) {
    Card(
        onClick = onImport,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.MonitorWeight, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Import from Health Connect",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Auto-fill weight, body fat & height from your smart scale",
                    style = MaterialTheme.typography.bodySmall,
                )
                message?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            if (importing) {
                LinearProgressIndicator(modifier = Modifier.width(40.dp))
            }
        }
    }
}

@Composable
private fun FormulaRow(
    formula: BmrFormula,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = {
            Column {
                Text(formula.label())
                Text(
                    formula.blurb(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ActivityStep(state: OnboardingState, vm: OnboardingViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "How active is a typical day, excluding deliberate exercise?",
            style = MaterialTheme.typography.bodyLarge,
        )
        ActivityLevel.entries.forEach { level ->
            Card(
                onClick = { vm.setActivity(level) },
                colors = CardDefaults.cardColors(
                    containerColor = if (state.activityLevel == level) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(level.label, style = MaterialTheme.typography.titleSmall)
                        Text(
                            level.description(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text("×${level.multiplier}", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun GoalStep(state: OnboardingState, vm: OnboardingViewModel) {
    val preview = vm.preview()
    val plan = preview.plan
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(
                GoalType.LOSE to "Lose",
                GoalType.MAINTAIN to "Maintain",
                GoalType.GAIN to "Gain",
            ).forEachIndexed { index, (type, label) ->
                SegmentedButton(
                    selected = state.goalType == type,
                    onClick = { vm.setGoalType(type) },
                    shape = SegmentedButtonDefaults.itemShape(index, 3),
                ) { Text(label) }
            }
        }

        if (state.goalType != GoalType.MAINTAIN) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Set a target weight and date", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.weight(1f))
                Switch(checked = state.useTargetDate, onCheckedChange = vm::setUseTargetDate)
            }
            if (state.useTargetDate) {
                NumericTextField(
                    label = "Target weight",
                    value = state.targetWeightInput,
                    suffix = if (state.weightUnit == WeightUnit.LB) "lb" else "kg",
                    isError = state.targetWeightError != null,
                    supportingText = state.targetWeightError,
                    onValueChange = vm::setTargetWeightInput,
                    modifier = Modifier.fillMaxWidth(),
                )
                DateField(
                    label = "Target date",
                    date = state.targetDate,
                    onPick = { vm.setTargetDate(it) },
                )
            } else {
                SectionLabel("Pace")
                val presets = if (state.goalType == GoalType.LOSE) {
                    WeeklyRate.PRESETS_LOSS
                } else {
                    WeeklyRate.PRESETS_GAIN
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.forEach { rate ->
                        FilterChip(
                            selected = abs(state.weeklyRateKg - rate.kgPerWeek) < 0.001,
                            onClick = { vm.setWeeklyRate(rate.kgPerWeek) },
                            label = { Text("${formatNumber(abs(rate.kgPerWeek), 2)} kg/wk") },
                        )
                    }
                }
            }
        }

        NumericTextField(
            label = "Or set calories manually (optional)",
            value = state.customCaloriesInput,
            suffix = "kcal",
            keyboardType = KeyboardType.Number,
            isError = state.customCaloriesError != null,
            supportingText = state.customCaloriesError,
            onValueChange = vm::setCustomCaloriesInput,
            modifier = Modifier.fillMaxWidth(),
        )

        PlanSummaryCard(plan)
    }
}

@Composable
private fun PlanSummaryCard(plan: com.voidstack.fitness.domain.calc.GoalPlan) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Metric("BMR", "${plan.bmrKcal.roundToInt()} kcal")
                Metric("TDEE", "${plan.tdeeKcal.roundToInt()} kcal")
                Metric("Daily target", "${plan.targetKcalRounded} kcal", emphasise = true)
            }
            val weekly = plan.expectedWeeklyChangeKg
            if (abs(weekly) > 0.01) {
                Text(
                    "That's about ${formatNumber(abs(weekly), 2)} kg/week " +
                        if (weekly < 0) "loss." else "gain.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            plan.projectedDate?.let {
                Text(
                    "Goal date around ${it}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
    plan.warnings.forEach { warning ->
        InfoNote(warning.message, critical = warning.severity != SafetyWarning.Severity.INFO)
    }
}

@Composable
private fun Metric(label: String, value: String, emphasise: Boolean = false) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Text(
            value,
            style = if (emphasise) MaterialTheme.typography.titleMedium
            else MaterialTheme.typography.titleSmall,
            fontWeight = if (emphasise) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

@Composable
private fun MacroStep(state: OnboardingState, vm: OnboardingViewModel) {
    val preview = vm.preview()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(
                com.voidstack.fitness.domain.calc.MacroMode.PERCENTAGE to "Percentages",
                com.voidstack.fitness.domain.calc.MacroMode.GRAMS to "Exact grams",
            ).forEachIndexed { index, (mode, label) ->
                SegmentedButton(
                    selected = state.macroMode == mode,
                    onClick = { vm.setMacroMode(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index, 2),
                ) { Text(label) }
            }
        }

        if (state.macroMode == com.voidstack.fitness.domain.calc.MacroMode.PERCENTAGE) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PresetChip("Balanced", MacroSplit.BALANCED, state, vm)
                PresetChip("High protein", MacroSplit.HIGH_PROTEIN, state, vm)
                PresetChip("Low carb", MacroSplit.LOW_CARB, state, vm)
                PresetChip("Keto", MacroSplit.KETO, state, vm)
            }
            MacroSlider("Protein", state.proteinPct, MacroAxis.PROTEIN, vm)
            MacroSlider("Carbs", state.carbsPct, MacroAxis.CARBS, vm)
            MacroSlider("Fat", state.fatPct, MacroAxis.FAT, vm)
            Text(
                "Total: ${formatNumber(state.percentSum, 0)}%",
                style = MaterialTheme.typography.labelMedium,
                color = if (abs(state.percentSum - 100.0) < 0.5) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        } else {
            NumericTextField(
                label = "Protein",
                value = state.proteinGramsInput,
                suffix = "g",
                isError = state.proteinGramsError != null,
                supportingText = state.proteinGramsError,
                onValueChange = vm::setProteinGramsInput,
                modifier = Modifier.fillMaxWidth(),
            )
            NumericTextField(
                label = "Carbs",
                value = state.carbsGramsInput,
                suffix = "g",
                isError = state.carbsGramsError != null,
                supportingText = state.carbsGramsError,
                onValueChange = vm::setCarbsGramsInput,
                modifier = Modifier.fillMaxWidth(),
            )
            NumericTextField(
                label = "Fat",
                value = state.fatGramsInput,
                suffix = "g",
                isError = state.fatGramsError != null,
                supportingText = state.fatGramsError,
                onValueChange = vm::setFatGramsInput,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Daily targets", style = MaterialTheme.typography.titleSmall)
                val m = preview.macros
                Text("Protein ${formatNumber(m.proteinG)} g · Carbs ${formatNumber(m.carbsG)} g · Fat ${formatNumber(m.fatG)} g")
                Text(
                    "≈ ${formatNumber(m.caloriesKcal)} kcal from macros",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Track net carbs", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Count carbs minus fibre and sugar alcohols.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = state.netCarbsMode, onCheckedChange = vm::setNetCarbs)
        }

        SectionLabel("Exercise calories")
        ExerciseCreditMode.entries.forEach { mode ->
            FilterChip(
                selected = state.exerciseCreditMode == mode,
                onClick = { vm.setExerciseCredit(mode) },
                label = { Text(mode.label) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun PresetChip(
    label: String,
    split: MacroSplit,
    state: OnboardingState,
    vm: OnboardingViewModel,
) {
    val selected = abs(state.proteinPct - split.protein * 100) < 0.6 &&
        abs(state.carbsPct - split.carbs * 100) < 0.6
    FilterChip(selected = selected, onClick = { vm.applySplit(split) }, label = { Text(label) })
}

@Composable
private fun MacroSlider(
    label: String,
    value: Double,
    axis: MacroAxis,
    vm: OnboardingViewModel,
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text("${formatNumber(value, 0)}%", style = MaterialTheme.typography.labelLarge)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { vm.setMacroPercent(axis, it.toDouble()) },
            valueRange = 0f..100f,
        )
    }
}

@Composable
private fun ReviewStep(state: OnboardingState, vm: OnboardingViewModel) {
    val preview = vm.preview()
    val plan = preview.plan
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Daily calorie goal", style = MaterialTheme.typography.labelLarge)
                Text(
                    "${plan.targetKcalRounded} kcal",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "BMR ${plan.bmrKcal.roundToInt()} · TDEE ${plan.tdeeKcal.roundToInt()} · " +
                        "${preview.formulaUsed.label()}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        SummaryRow("BMI", "${formatNumber(preview.bmi, 1)} (${preview.bmiLabel})")
        SummaryRow(
            "Macros",
            "P ${formatNumber(preview.macros.proteinG)}g · " +
                "C ${formatNumber(preview.macros.carbsG)}g · " +
                "F ${formatNumber(preview.macros.fatG)}g",
        )
        SummaryRow("Goal", state.goalType.label() + " (" + com.voidstack.fitness.domain.calc.GoalCalculator.paceLabel(state.weeklyRateKg) + ")")
        SummaryRow("Activity", state.activityLevel.label)
        SummaryRow("Water goal", "${state.waterGoalMl} ml")
        SummaryRow("Net carbs", if (state.netCarbsMode) "On" else "Off")

        plan.warnings.forEach { warning ->
            InfoNote(warning.message, critical = warning.severity != SafetyWarning.Severity.INFO)
        }

        if (state.macroMode == com.voidstack.fitness.domain.calc.MacroMode.GRAMS) {
            Text(
                "You entered macros by grams; your calorie goal stays ${plan.targetKcalRounded} kcal " +
                    "and the gram splits are shown for reference.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        AssistChip(onClick = { vm.goTo(OnboardingStep.ABOUT_YOU) }, label = { Text("Edit details") })
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SectionLabel(title: String, subtitle: String? = null) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        subtitle?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun InfoNote(text: String, critical: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = if (critical) Icons.Filled.Warning else Icons.Filled.Info,
            contentDescription = null,
            tint = if (critical) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (critical) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DateField(
    label: String,
    date: kotlinx.datetime.LocalDate?,
    onPick: (kotlinx.datetime.LocalDate) -> Unit,
) {
    var showPicker by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    OutlinedButton(onClick = { showPicker = true }, modifier = Modifier.fillMaxWidth()) {
        Text(date?.toString() ?: label)
    }
    if (showPicker) {
        val pickerState = androidx.compose.material3.rememberDatePickerState()
        androidx.compose.material3.DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        onPick(millis.toUtcLocalDate())
                    }
                    showPicker = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text("Cancel") }
            },
        ) {
            androidx.compose.material3.DatePicker(state = pickerState)
        }
    }
}

/** DatePicker reports UTC midnight millis; read it back as a calendar date. */
internal fun Long.toUtcLocalDate(): kotlinx.datetime.LocalDate =
    kotlinx.datetime.Instant.fromEpochMilliseconds(this)
        .toLocalDateTime(kotlinx.datetime.TimeZone.UTC)
        .date
// ------------------------------------------------------------------ labels

internal fun Sex.label(): String = when (this) {
    Sex.MALE -> "Male"
    Sex.FEMALE -> "Female"
    Sex.UNSPECIFIED -> "Not specified"
}

internal fun GoalType.label(): String = when (this) {
    GoalType.LOSE -> "Lose weight"
    GoalType.MAINTAIN -> "Maintain weight"
    GoalType.GAIN -> "Gain weight"
}

internal fun BmrFormula.label(): String = when (this) {
    BmrFormula.MIFFLIN_ST_JEOR -> "Mifflin-St Jeor"
    BmrFormula.KATCH_MCARDLE -> "Katch-McArdle"
    BmrFormula.SCHOFIELD -> "Schofield (under 18)"
    BmrFormula.HARRIS_BENEDICT_REVISED -> "Harris-Benedict (revised)"
}

internal fun BmrFormula.blurb(): String = when (this) {
    BmrFormula.MIFFLIN_ST_JEOR -> "Best default for most adults."
    BmrFormula.KATCH_MCARDLE -> "Needs body fat %. Most accurate with lean mass."
    BmrFormula.SCHOFIELD -> "Paediatric standard, applied automatically under 18."
    BmrFormula.HARRIS_BENEDICT_REVISED -> "Legacy equation, slightly higher estimates."
}

internal fun ActivityLevel.description(): String = when (this) {
    ActivityLevel.SEDENTARY -> "Desk job, little walking."
    ActivityLevel.LIGHTLY_ACTIVE -> "Light exercise 1–3 days a week."
    ActivityLevel.MODERATELY_ACTIVE -> "Moderate exercise 3–5 days a week."
    ActivityLevel.VERY_ACTIVE -> "Hard exercise 6–7 days a week."
    ActivityLevel.EXTRA_ACTIVE -> "Physical job or twice-daily training."
}

// Kept so label helpers stay close to the UI that uses them.
