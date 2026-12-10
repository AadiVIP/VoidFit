package com.voidstack.fitness.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.LocalDrink
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** One row in the global quick-add sheet. */
private data class QuickAction(
    val label: String,
    val hint: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

/**
 * The global add flow.
 *
 * Every add path in the app lives here, in one sheet, because "how do I log
 * something" should have exactly one answer. The alternatives — search, barcode,
 * label OCR, voice, raw numbers, water, weight — are different *inputs* to the
 * same diary write, so they belong side by side rather than scattered across
 * tabs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickAddSheet(
    onDismiss: () -> Unit,
    onSearch: () -> Unit,
    onScanBarcode: () -> Unit,
    onScanLabel: () -> Unit,
    onVoice: () -> Unit,
    onQuickCalories: () -> Unit,
    onQuickMacros: () -> Unit,
    onAddWater: () -> Unit,
    onLogWeight: () -> Unit,
    onLogExercise: () -> Unit = {},
    onStartFasting: () -> Unit = {},
    /** True only when optional vision AI is configured; the row is hidden otherwise. */
    showMealPhoto: Boolean = false,
    onScanMeal: () -> Unit = {},
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            Text(
                "Add to your day",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )

            val actions = buildList {
                add(QuickAction("Search food", "Offline database + Open Food Facts", Icons.Filled.Search, onSearch))
                add(QuickAction("Scan barcode", "Point at a package", Icons.Filled.CameraAlt, onScanBarcode))
                add(QuickAction("Scan nutrition label", "Reads the table on-device", Icons.Filled.DocumentScanner, onScanLabel))
                if (showMealPhoto) {
                    add(QuickAction("Scan a meal photo", "Optional AI — you review before saving", Icons.Filled.Restaurant, onScanMeal))
                }
                add(QuickAction("Describe a meal", "Voice or text, e.g. \"2 eggs and toast\"", Icons.Filled.Mic, onVoice))
                add(QuickAction("Quick add calories", "Just the number from the menu", Icons.Filled.Tune, onQuickCalories))
                add(QuickAction("Quick add macros", "Protein, carbs and fat in grams", Icons.AutoMirrored.Filled.ArrowForward, onQuickMacros))
                add(QuickAction("Add water", "+250 ml", Icons.Filled.LocalDrink, onAddWater))
                add(QuickAction("Log weight", "Update the trend", Icons.Filled.MonitorWeight, onLogWeight))
                add(QuickAction("Log exercise", "Cardio, strength or steps", Icons.Filled.DirectionsRun, onLogExercise))
                add(QuickAction("Start a fast", "14:10, 16:8, 18:6 or custom", Icons.Filled.Timer, onStartFasting))
            }

            actions.forEachIndexed { index, action ->
                ListItem(
                    headlineContent = { Text(action.label) },
                    supportingContent = { Text(action.hint) },
                    leadingContent = { Icon(action.icon, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth().clickable(onClick = action.onClick),
                )
                if (index != actions.lastIndex) {
                    HorizontalDivider(Modifier.padding(start = 56.dp))
                }
            }
        }
    }
}

/** The bottom bar's floating add button. */
@Composable
fun AddFab(onClick: () -> Unit, modifier: Modifier = Modifier) {
    ExtendedFloatingActionButton(
        onClick = onClick,
        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
        text = { Text("Add") },
        modifier = modifier,
    )
}
