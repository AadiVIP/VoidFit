@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.voidstack.fitness.voicelog

import android.content.Intent
import android.content.pm.PackageManager
import android.Manifest
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.goals.DEFAULT_MEALS
import com.voidstack.fitness.ui.components.formatKcal
import com.voidstack.fitness.ui.components.formatNumber

/**
 * Voice / text quick log.
 *
 * Uses the platform speech recogniser through the standard intent rather than a
 * bundled model: no download, no second speech engine, and it works with
 * whatever offline language packs the device already has. Typing is always
 * available as the fallback, and both paths feed the same parser.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceLogScreen(
    onBack: () -> Unit,
    onLogged: () -> Unit,
    viewModel: VoiceLogViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val spoken = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
        if (!spoken.isNullOrBlank()) {
            viewModel.setInput(spoken)
            viewModel.parse()
        }
    }

    val launchRecognizer: () -> Unit = {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(RecognizerIntent.EXTRA_PROMPT, "What did you eat?")
        }
        runCatching { speechLauncher.launch(intent) }
            .onFailure { viewModel.setMicrophoneAvailable(false) }
    }

    val microphonePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) launchRecognizer() else viewModel.setPermissionDenied()
    }

    LaunchedEffect(state.saved) {
        if (state.saved) onLogged()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Quick log") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        bottomBar = {
            if (state.mentions.isNotEmpty()) {
                Column(Modifier.padding(16.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Total", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${formatKcal(state.totalCalories)} kcal",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Button(
                        onClick = viewModel::log,
                        enabled = state.readyToSave && !state.saving,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (state.saving) "Logging…" else "Log to ${state.meal}")
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = state.input,
                    onValueChange = viewModel::setInput,
                    label = { Text("Say or type what you ate") },
                    placeholder = { Text("200g rice and 2 eggs") },
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = viewModel::parse) {
                    Icon(Icons.Filled.Send, contentDescription = "Parse")
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            launchRecognizer()
                        } else {
                            microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    enabled = state.microphoneAvailable,
                ) {
                    Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Speak")
                }
                if (!state.microphoneAvailable) {
                    Text(
                        "No speech recogniser on this device — type instead.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                }
            }

            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            state.notice?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (state.aiAvailable) {
                Text(
                    if (state.aiUsed) "Parsed with optional AI — every row still matched locally."
                    else "Optional AI is on. If it cannot help, the offline parser takes over.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (state.resolving) {
                Text("Matching against your food database…", style = MaterialTheme.typography.bodySmall)
            }

            state.mentions.forEachIndexed { index, mention ->
                MentionCard(
                    index = index,
                    mention = mention,
                    onToggle = { viewModel.toggleInclude(index) },
                    onSelect = { candidate -> viewModel.selectCandidate(index, candidate) },
                    onGrams = { grams -> viewModel.setGrams(index, grams) },
                )
            }

            if (state.mentions.isNotEmpty()) {
                Text("Meal", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DEFAULT_MEALS.forEach { meal ->
                        FilterChip(
                            selected = state.meal == meal,
                            onClick = { viewModel.setMeal(meal) },
                            label = { Text(meal) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MentionCard(
    index: Int,
    mention: ResolvedMention,
    onToggle: () -> Unit,
    onSelect: (Int) -> Unit,
    onGrams: (Double) -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (mention.include) MaterialTheme.colorScheme.surfaceVariant
            else MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "\"${mention.mention.rawText}\"",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        buildString {
                            append("${formatNumber(mention.grams, 0)} g")
                            mention.mention.displayQuantity.takeIf { it.isNotBlank() }?.let {
                                append(" · asked for ")
                                append(it)
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "${formatKcal(mention.calories)} kcal",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Switch(checked = mention.include, onCheckedChange = { onToggle() })
            }

            if (mention.candidates.isEmpty()) {
                if (mention.usingEstimate) {
                    com.voidstack.fitness.ai.EstimatedBadge(
                        kcalPer100g = mention.estimate?.caloriesKcal ?: 0.0,
                    )
                } else {
                    Text(
                        "No local match. Search for it instead.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    mention.candidates.take(3).forEachIndexed { candidateIndex, food ->
                        FilterChip(
                            selected = mention.selectedIndex == candidateIndex,
                            onClick = { onSelect(candidateIndex) },
                            label = {
                                Text(
                                    food.name.take(28),
                                    maxLines = 1,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                    }
                }
            }

            if (mention.saveable) {
                OutlinedTextField(
                    value = formatNumber(mention.grams, 0),
                    onValueChange = { input -> input.toDoubleOrNull()?.let(onGrams) },
                    label = { Text("Grams") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
