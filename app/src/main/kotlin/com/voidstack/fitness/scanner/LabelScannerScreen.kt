package com.voidstack.fitness.scanner

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.ui.components.formatKcal
import com.voidstack.fitness.ui.components.formatNumber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * Nutrition label OCR capture.
 *
 * The flow is deliberately two-stage: capture → review. The user sees the parsed
 * numbers and the raw OCR text before anything is written to the database, and
 * "Use these values" hands off to the custom-food form still in edit mode. A
 * misread decimal point is the expected failure mode of OCR, so the review step
 * is the feature, not a formality.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabelScannerScreen(
    onBack: () -> Unit,
    onUseValues: (prefill: String) -> Unit,
    viewModel: LabelScanViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> hasPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }

    LaunchedEffect(hasPermission) {
        if (!hasPermission) return@LaunchedEffect
        val provider = withContext(Dispatchers.IO) {
            runCatching { ProcessCameraProvider.getInstance(context).get() }.getOrNull()
        } ?: return@LaunchedEffect
        val preview = Preview.Builder().build().also {
            it.surfaceProvider = previewView.surfaceProvider
        }
        val capture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .build()
        runCatching {
            provider.unbindAll()
            provider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                preview,
                capture,
            )
            imageCapture = capture
        }.onFailure { Log.e("LabelScanner", "Camera bind failed", it) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Scan nutrition label") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.fillMaxSize()) {
                if (state.parsed != null) {
                    ParsedReview(
                        state = state,
                        onRetake = viewModel::reset,
                        onUse = { prefill -> onUseValues(prefill.encode()) },
                        onRetryWithVision = viewModel::retryWithVision,
                        modifier = Modifier.weight(1f),
                    )
                } else if (!hasPermission) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Filled.DocumentScanner, contentDescription = null, modifier = Modifier.size(56.dp))
                        Spacer(Modifier.height(16.dp))
                        Text("Camera access needed", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "The label is read on this device. Nothing is uploaded.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                        Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                            Text("Allow camera")
                        }
                    }
                } else {
                    AndroidView(
                        factory = { previewView },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Button(
                            onClick = {
                                val capture = imageCapture ?: return@Button
                                capture.takePicture(
                                    ContextCompat.getMainExecutor(context),
                                    object : ImageCapture.OnImageCapturedCallback() {
                                        override fun onCaptureSuccess(image: ImageProxy) {
                                            val bitmap = image.toRotatedBitmap()
                                            image.close()
                                            if (bitmap != null) viewModel.recognize(bitmap)
                                        }

                                        override fun onError(exception: ImageCaptureException) {
                                            Log.e("LabelScanner", "Capture failed", exception)
                                        }
                                    },
                                )
                            },
                            enabled = !state.reading,
                        ) {
                            if (state.reading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(Modifier.width(10.dp))
                                Text("Reading…")
                            } else {
                                Icon(Icons.Filled.DocumentScanner, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Capture label")
                            }
                        }
                    }
                    Text(
                        "Fill the frame with the nutrition table.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    )
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                ProcessCameraProvider.getInstance(context).get().unbindAll()
            }
        }
    }
}

/** Rotates the captured frame into the display orientation ML Kit expects. */
private fun ImageProxy.toRotatedBitmap(): Bitmap? {
    val buffer = planes.firstOrNull()?.buffer ?: return null
    val bytes = ByteArray(buffer.remaining())
    buffer.get(bytes)
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    val rotation = imageInfo.rotationDegrees
    if (rotation == 0) return bitmap
    val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}

@Composable
private fun ParsedReview(
    state: LabelScanState,
    onRetake: () -> Unit,
    onUse: (com.voidstack.fitness.catalog.prefill.LabelPrefill) -> Unit,
    onRetryWithVision: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val parsed = state.parsed ?: return
    val prefill = state.prefill
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (state.ready) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.errorContainer,
            ),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    when {
                        !state.ready -> "Could not read the table"
                        state.readByAi -> "Read by the vision model"
                        else -> "Found a nutrition table"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Confidence ${formatNumber(parsed.confidence * 100, 0)}% · " +
                        "${parsed.foundFields.size} fields recognised",
                    style = MaterialTheme.typography.bodySmall,
                )
                parsed.servingSizeGrams?.let { grams ->
                    Text(
                        "Serving size ${formatNumber(grams, 0)} g" +
                            parsed.servingSizeRaw?.let { " ($it)" }.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        // The AI retry is offered only when the deterministic read came up short,
        // and it is always labelled as optional. ML Kit stays the default path.
        if (state.canTryVision && !state.ready) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Try a vision model",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "Send this one photo to the AI provider you configured to re-read the " +
                            "table. The result still opens the same editable form — nothing is saved.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(
                        onClick = onRetryWithVision,
                        enabled = !state.visionReading,
                    ) {
                        if (state.visionReading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Asking the model…")
                        } else {
                            Text("Parse with Vision AI")
                        }
                    }
                    state.visionNotice?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        parsed.warnings.forEach { warning ->
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    Icons.Filled.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(warning, style = MaterialTheme.typography.bodySmall)
            }
        }

        val per100 = parsed.nutrientsPer100g
        if (per100 != null) {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Per 100 g", style = MaterialTheme.typography.titleSmall)
                    Text("${formatKcal(per100.caloriesKcal)} kcal")
                    Text(
                        "P ${formatNumber(per100.proteinG, 1)} · C ${formatNumber(per100.carbsG, 1)} · " +
                            "F ${formatNumber(per100.fatG, 1)}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        Text("Raw text read from the label", style = MaterialTheme.typography.titleSmall)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Text(
                state.rawText.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(12.dp),
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = onRetake) { Text("Retake") }
            Button(
                onClick = { prefill?.let(onUse) },
                enabled = prefill != null,
                modifier = Modifier.weight(1f),
            ) { Text("Use these values") }
        }
    }
}
