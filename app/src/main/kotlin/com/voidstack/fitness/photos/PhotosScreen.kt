package com.voidstack.fitness.photos

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.ui.components.formatNumber

/**
 * Progress photos.
 *
 * Import goes through the system photo picker, which grants access to exactly
 * the chosen item and needs no media permission. Photos are copied into private
 * storage immediately; deleting the original gallery image later does not break
 * the comparison.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotosScreen(
    onBack: () -> Unit,
    viewModel: PhotosViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri -> uri?.let(viewModel::addPhoto) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Progress photos") },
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Private by design", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Photos are compressed and stored inside the app's private files. " +
                                "They are not uploaded and not included in a backup.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    picker.launch(
                                        PickVisualMediaRequest(
                                            ActivityResultContracts.PickVisualMedia.ImageOnly,
                                        ),
                                    )
                                },
                                enabled = !state.busy,
                            ) {
                                Icon(Icons.Filled.AddAPhoto, contentDescription = null)
                                Spacer(Modifier.size(8.dp))
                                Text("Add photo")
                            }
                            if (state.selected.isNotEmpty()) {
                                OutlinedButton(onClick = viewModel::compare, enabled = state.selected.size == 2) {
                                    Icon(Icons.Filled.Compare, contentDescription = null)
                                    Spacer(Modifier.size(8.dp))
                                    Text("Compare (${state.selected.size}/2)")
                                }
                            }
                        }
                        if (state.selected.isNotEmpty()) {
                            TextButton(onClick = viewModel::clearSelection) { Text("Clear selection") }
                        }
                    }
                }
            }

            if (state.items.isEmpty()) {
                item {
                    Text(
                        "No photos yet. Take one in the same light and pose every few weeks — " +
                            "the scale is a noisy single number, a photo is not.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(state.items, key = { it.photo.id }) { item ->
                    PhotoCard(
                        item = item,
                        selected = item.photo.id in state.selected,
                        onToggle = { viewModel.toggleSelection(item.photo.id) },
                        onDelete = { viewModel.delete(item) },
                    )
                }
            }
        }
    }

    if (state.showCompare && state.comparePair.size == 2) {
        val pair = state.comparePair.sortedBy { it.photo.date }
        Dialog(onDismissRequest = viewModel::closeCompare) {
            Card {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Side by side", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { item ->
                            Column(Modifier.weight(1f)) {
                                Photo(item.file, Modifier.fillMaxWidth().height(260.dp))
                                Text(
                                    "${item.photo.date}",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                item.nearestWeightKg?.let {
                                    Text(
                                        "${formatNumber(it, 1)} kg",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                    val change = pair[1].nearestWeightKg?.let { end ->
                        pair[0].nearestWeightKg?.let { start -> end - start }
                    }
                    change?.let {
                        Text(
                            "Weight change: ${if (it < 0) "−" else "+"}${formatNumber(kotlin.math.abs(it), 1)} kg",
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    TextButton(onClick = viewModel::closeCompare) { Text("Close") }
                }
            }
        }
    }
}

@Composable
private fun PhotoCard(
    item: PhotoItem,
    selected: Boolean,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Photo(item.file, Modifier.size(width = 84.dp, height = 104.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(item.photo.date.toString(), fontWeight = FontWeight.Medium)
                item.nearestWeightKg?.let {
                    Text(
                        "Nearest weigh-in ${formatNumber(it, 1)} kg",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } ?: Text("No weigh-in nearby", style = MaterialTheme.typography.bodySmall)
                item.photo.note?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
            }
            Checkbox(checked = selected, onCheckedChange = { onToggle() })
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete photo")
            }
        }
    }
}

@Composable
private fun Photo(file: java.io.File, modifier: Modifier = Modifier) {
    val bitmap = remember(file.absolutePath, file.lastModified()) {
        if (file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
    }
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Progress photo",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text("Missing", style = MaterialTheme.typography.labelSmall)
        }
    }
}
