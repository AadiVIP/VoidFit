package com.voidstack.fitness.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.domain.ai.AiProviderPreset

/**
 * AI settings: the only screen that configures the optional layer.
 *
 * Design intent is *reassurance through honesty*. The master switch says "off by
 * default", the key field says where the key is stored, and the screen lists what
 * each toggle unlocks — because a user who does not trust what "AI enabled" sends
 * will never find out that the app works perfectly without it.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiSettingsScreen(
    onBack: () -> Unit,
    viewModel: AiSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var keyDraft by remember { mutableStateOf("") }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AI features") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                        Icon(
                            Icons.Filled.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                "Optional, and off by default",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "Every feature in VoidFit works without this. Turning AI on " +
                                    "only unlocks shortcuts: describing a meal, photographing " +
                                    "a plate, re-reading a crumpled label and asking a coach " +
                                    "questions. Your diary, food database and math never " +
                                    "leave the device either way.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            item {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Enable optional AI features", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (state.enabled) "On — requests go only to the provider you chose"
                            else "Off — no AI code path runs, no network calls",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = state.enabled, onCheckedChange = viewModel::setEnabled)
                }
            }

            item { HorizontalDivider() }

            item {
                Text("Provider", style = MaterialTheme.typography.titleSmall)
                Text(
                    "A preset fills in the base URL and suggested model ids. Every field " +
                        "stays editable, so any OpenAI-compatible server works.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AiProviderPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = state.presetId == preset.id,
                            onClick = { viewModel.applyPreset(preset) },
                            label = { Text(preset.label.split(" (").first()) },
                        )
                    }
                }
            }

            state.preset?.let { preset ->
                item {
                    Text(
                        preset.hint,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                OutlinedTextField(
                    value = state.baseUrl,
                    onValueChange = viewModel::setBaseUrl,
                    label = { Text("Base URL") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("The /v1 root, without /chat/completions") },
                )
            }

            item {
                OutlinedTextField(
                    value = if (state.apiKeyPresent && state.pendingKey.isEmpty()) {
                        state.apiKeyMask
                    } else {
                        keyDraft.ifEmpty { state.pendingKey }
                    },
                    onValueChange = { input ->
                        keyDraft = input
                        viewModel.setPendingKey(input)
                    },
                    label = { Text("API key") },
                    singleLine = true,
                    visualTransformation = if (state.showKey) VisualTransformation.None
                    else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        IconButton(onClick = viewModel::toggleShowKey) {
                            Icon(
                                if (state.showKey) Icons.Filled.VisibilityOff
                                else Icons.Filled.Visibility,
                                contentDescription = if (state.showKey) "Hide key" else "Show key",
                            )
                        }
                    },
                    supportingText = {
                        Text(
                            if (state.apiKeyPresent) {
                                "Stored encrypted with the Android Keystore. Never exported, " +
                                    "never logged, never in a backup."
                            } else if (state.localServer) {
                                "Local server — a key is optional."
                            } else {
                                "Needed for hosted providers. Stored encrypted on this device."
                            },
                        )
                    },
                )
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.saveKey(); keyDraft = "" },
                        enabled = state.pendingKey.isNotBlank(),
                    ) { Text("Save key") }
                    if (state.apiKeyPresent) {
                        OutlinedButton(
                            onClick = { viewModel.clearKey(); keyDraft = "" },
                        ) { Text("Clear key") }
                    }
                    OutlinedButton(onClick = viewModel::saveFields) { Text("Save fields") }
                }
            }

            item { HorizontalDivider() }

            item {
                OutlinedTextField(
                    value = state.textModel,
                    onValueChange = viewModel::setTextModel,
                    label = { Text("Text model id") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Used for describing meals and the coach chat") },
                )
            }

            item {
                OutlinedTextField(
                    value = state.visionModel,
                    onValueChange = viewModel::setVisionModel,
                    label = { Text("Vision model id") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    supportingText = {
                        Text("Used for meal photos and label re-reading. Leave blank to hide those.")
                    },
                )
            }

            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = viewModel::testConnection,
                        enabled = state.canTest && !state.probe.running,
                    ) {
                        if (state.probe.running) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Testing…")
                        } else {
                            Text("Test connection")
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    if (!state.canTest) {
                        Text(
                            "Add a key to test",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (!state.probe.running && state.probe.statusLine.isNotBlank()) {
                item {
                    ProbeCard(state.probe)
                }
            }

            item { HorizontalDivider() }

            item {
                Text("What turning this on unlocks", style = MaterialTheme.typography.titleSmall)
            }
            item {
                UnlockRow(
                    "Describe a meal in words",
                    "Typed or spoken text becomes editable food rows, still matched against " +
                        "your local database first.",
                )
            }
            item {
                UnlockRow(
                    "Photograph a meal",
                    if (state.visionReady) "Visible now — a photo becomes a reviewable list of foods."
                    else "Add a vision model id above to enable this.",
                )
            }
            item {
                UnlockRow(
                    "Re-read a hard label",
                    "When on-device OCR fails on a curved packet, ask the vision model — the " +
                        "result still opens the same editable form.",
                )
            }
            item {
                UnlockRow(
                    "Ask a nutrition coach",
                    "Chat about your last 14 days. The summary is numbers only — no keys, " +
                        "no identifiers.",
                )
            }

            item { HorizontalDivider() }

            item {
                Text(
                    "When AI is off, all four features fall back to their deterministic " +
                        "equivalents: the regex meal parser, on-device label OCR and the " +
                        "rule-based insight cards.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun UnlockRow(title: String, body: String) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Text(
            body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ProbeCard(probe: ConnectionProbe) {
    val container = if (probe.success) MaterialTheme.colorScheme.primaryContainer
    else MaterialTheme.colorScheme.errorContainer
    Card(colors = CardDefaults.cardColors(containerColor = container)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Icon(
                if (probe.success) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                contentDescription = null,
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    probe.statusLine,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                if (probe.success) {
                    Text(
                        "The key, the base URL and the model id all work.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                probe.detail?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}
