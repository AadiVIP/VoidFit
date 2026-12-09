package com.voidstack.fitness.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.domain.export.DataExporter
import javax.inject.Inject
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel

@HiltViewModel
class BackupFileNamesViewModel @Inject constructor(private val clock: AppClock) : ViewModel() {
    val backupName: String get() = DataExporter.backupFilename(clock.nowMillis())
    val csvName: String get() = "voidfit-export-${clock.nowMillis()}.zip"
}

/**
 * Export and restore.
 *
 * Both directions use the Storage Access Framework, so the app never asks for a
 * storage permission. The JSON backup is the source of truth; the zip is for
 * spreadsheets and is explicitly labelled read-only.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(
    onBack: () -> Unit,
    viewModel: BackupViewModel = hiltViewModel(),
    names: BackupFileNamesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message, state.error) {
        val text = state.message ?: state.error ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        viewModel.consumeMessage()
    }

    val jsonExport = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> uri?.let(viewModel::exportJson) }

    val zipExport = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri -> uri?.let(viewModel::exportCsv) }

    val importFile = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri?.let { viewModel.prepareImport(it, it.lastPathSegment ?: "backup.json") }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Backup & export") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Everything stays on this device", fontWeight = FontWeight.SemiBold)
                    Text(
                        "The backup is a plain JSON file containing your profile, goals, " +
                            "custom foods, recipes, saved meals, diary, water, exercise, weight, " +
                            "measurements, fasting history, meal plans and shopping list. " +
                            "Progress photos are deliberately excluded.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            if (state.busy) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.size(12.dp))
                    Text("Working…", style = MaterialTheme.typography.bodyMedium)
                }
            }

            Text("Export", style = MaterialTheme.typography.titleMedium)
            Button(
                onClick = { jsonExport.launch(names.backupName) },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.FileDownload, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Full backup (JSON)")
            }
            OutlinedButton(
                onClick = { zipExport.launch(names.csvName) },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Archive, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Spreadsheet archive (CSV zip)")
            }
            Text(
                "The zip contains diary.csv, exercise.csv, weight.csv and measurements.csv.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider()

            Text("Import", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(
                onClick = { importFile.launch(arrayOf("application/json", "text/plain", "*/*")) },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.FileUpload, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Choose a backup file")
            }
            Text(
                "The file is fully validated before anything is written. " +
                    "If a single row is invalid, your current data is left untouched.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            state.lastResult?.let { result ->
                Card(colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                )) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Last import", fontWeight = FontWeight.SemiBold)
                        Text(
                            "${result.mode.name.lowercase().replaceFirstChar { it.uppercase() }} · " +
                                "${result.diaryEntries} diary, ${result.weights} weights, " +
                                "${result.exercises} workouts, ${result.recipes} recipes",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }

    state.pendingImport?.let { pending ->
        AlertDialog(
            onDismissRequest = viewModel::cancelImport,
            title = { Text("Import backup?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(pending.fileName, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "${pending.diaryEntries} diary entries · ${pending.weights} weigh-ins · " +
                            "${pending.exercises} workouts · ${pending.customFoods} custom foods · " +
                            "${pending.recipes} recipes · ${pending.fastingSessions} fasts",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Merge keeps what you have and adds or overwrites rows that share an id. " +
                            "Replace deletes all current diary, exercise, weight, measurement, " +
                            "fasting, recipe, saved-meal and plan data first.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.confirmImport(RestoreMode.MERGE) }, enabled = !state.busy) {
                    Text("Merge")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.confirmImport(RestoreMode.REPLACE) },
                    enabled = !state.busy,
                ) {
                    Text("Replace", color = MaterialTheme.colorScheme.error)
                }
            },
        )
    }
}
