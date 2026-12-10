package com.voidstack.fitness.healthconnect

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat
import java.util.Date

/**
 * The one place Health Connect is explained, configured and triggered.
 *
 * The screen is deliberately honest about state: the SDK can be missing or
 * outdated, permissions can be partially granted, and a background worker can be
 * refused while a foreground sync still works. Each of those is a visible state,
 * not an error to discover later from missing data.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HealthConnectSyncScreen(
    onBack: () -> Unit,
    viewModel: HealthConnectSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract(),
    ) { granted -> viewModel.onPermissionsResult(granted) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    fun openUrl(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openRationale() {
        val intent = Intent(ACTION_SHOW_PERMISSIONS_RATIONALE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure { openUrl("https://support.google.com/android/answer/12201234") }
    }

    fun openHealthConnectSettings() {
        val intent = Intent(ACTION_HEALTH_CONNECT_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            openUrl(HEALTH_CONNECT_STORE)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Health Connect") },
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
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SdkBanner(
                    state = state,
                    onUpdate = { openUrl(HEALTH_CONNECT_STORE) },
                    onOpenSettings = ::openHealthConnectSettings,
                    onRequestPermissions = {
                        permissionLauncher.launch(
                            HealthConnectPermissions.ALL_PERMISSIONS +
                                HealthConnectPermissions.BACKGROUND_READ,
                        )
                    },
                )
            }

            item {
                MasterCard(
                    enabled = state.settings.enabled,
                    onEnabledChange = viewModel::setEnabled,
                )
            }

            item {
                PermissionsCard(
                    state = state,
                    onRequestPermissions = {
                        permissionLauncher.launch(
                            HealthConnectPermissions.ALL_PERMISSIONS +
                                HealthConnectPermissions.BACKGROUND_READ,
                        )
                    },
                    onOpenRationale = ::openRationale,
                )
            }

            item {
                SyncCard(
                    state = state,
                    onSyncNow = viewModel::syncNow,
                )
            }

            item {
                TogglesCard(
                    state = state,
                    onNutrition = viewModel::setNutrition,
                    onWater = viewModel::setWater,
                    onBody = viewModel::setBody,
                    onWorkouts = viewModel::setWorkouts,
                    onSteps = viewModel::setSteps,
                    onScale = viewModel::setScale,
                    onBackground = viewModel::setBackgroundSync,
                )
            }

            item { DiagnosticsCard(state) }

            item {
                Text(
                    "VoidFit talks to Health Connect on this device. Nothing is " +
                        "uploaded to a server, and records written by VoidFit are ignored " +
                        "when importing so you never double-count your own meals.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
                )
            }
        }
    }
}

@Composable
private fun SdkBanner(
    state: HealthConnectState,
    onUpdate: () -> Unit,
    onOpenSettings: () -> Unit,
    onRequestPermissions: () -> Unit,
) {
    val status = state.sdkStatus
    val (container, content) = when (status) {
        null -> MaterialTheme.colorScheme.surfaceVariant to
            MaterialTheme.colorScheme.onSurfaceVariant
        HealthConnectSdkStatus.AVAILABLE -> MaterialTheme.colorScheme.primaryContainer to
            MaterialTheme.colorScheme.onPrimaryContainer
        HealthConnectSdkStatus.UPDATE_REQUIRED -> MaterialTheme.colorScheme.errorContainer to
            MaterialTheme.colorScheme.onErrorContainer
        HealthConnectSdkStatus.UNAVAILABLE -> MaterialTheme.colorScheme.surfaceVariant to
            MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                when (status) {
                    null -> CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = content,
                    )
                    HealthConnectSdkStatus.AVAILABLE ->
                        Icon(Icons.Filled.CheckCircle, contentDescription = null)
                    HealthConnectSdkStatus.UPDATE_REQUIRED ->
                        Icon(Icons.Filled.WarningAmber, contentDescription = null)
                    HealthConnectSdkStatus.UNAVAILABLE ->
                        Icon(Icons.Filled.ErrorOutline, contentDescription = null)
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = when (status) {
                        null -> "Checking Health Connect…"
                        HealthConnectSdkStatus.AVAILABLE -> "Health Connect is available"
                        HealthConnectSdkStatus.UPDATE_REQUIRED -> "Health Connect needs an update"
                        HealthConnectSdkStatus.UNAVAILABLE -> "Health Connect is not available"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = when (status) {
                    null -> "Reading the on-device SDK status."
                    HealthConnectSdkStatus.AVAILABLE ->
                        "${state.grantedCount} of ${state.permissionCount} permissions granted. " +
                            "Background access is ${if (HealthConnectPermissions.BACKGROUND_READ in state.granted) "on" else "off"}."
                    HealthConnectSdkStatus.UPDATE_REQUIRED ->
                        "Update the Health Connect app from the Play Store, then come back."
                    HealthConnectSdkStatus.UNAVAILABLE ->
                        "This device does not expose Health Connect. On Android 13 and " +
                            "below it has to be installed from the Play Store; on Android 14 " +
                            "and newer it is part of the system."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            when (status) {
                HealthConnectSdkStatus.UPDATE_REQUIRED -> Button(onClick = onUpdate) {
                    Text("Update Health Connect")
                }
                HealthConnectSdkStatus.AVAILABLE -> Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!state.hasAnyPermission || state.grantedCount < state.permissionCount) {
                        Button(onClick = onRequestPermissions) { Text("Grant permissions") }
                    }
                    OutlinedButton(onClick = onOpenSettings) { Text("Open Health Connect") }
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun MasterCard(enabled: Boolean, onEnabledChange: (Boolean) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        ListItem(
            leadingContent = {
                Icon(
                    Icons.Filled.HealthAndSafety,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            headlineContent = { Text("Sync with Health Connect") },
            supportingContent = {
                Text("Meals, water, body metrics and workouts stay on this device.")
            },
            trailingContent = {
                Switch(checked = enabled, onCheckedChange = onEnabledChange)
            },
        )
    }
}

@Composable
private fun PermissionsCard(
    state: HealthConnectState,
    onRequestPermissions: () -> Unit,
    onOpenRationale: () -> Unit,
) {
    data class Group(
        val title: String,
        val detail: String,
        val icon: ImageVector,
        val permissions: Set<String>,
    )

    val groups = listOf(
        Group(
            title = "Nutrition",
            detail = "Individual foods, calories and micronutrients",
            icon = Icons.Filled.Restaurant,
            permissions = setOf(
                HealthConnectPermissions.READ_NUTRITION,
                HealthConnectPermissions.NUTRITION_WRITE,
            ),
        ),
        Group(
            title = "Hydration",
            detail = "Water entries",
            icon = Icons.Filled.WaterDrop,
            permissions = setOf(
                HealthConnectPermissions.READ_HYDRATION,
                HealthConnectPermissions.HYDRATION_WRITE,
            ),
        ),
        Group(
            title = "Weight & body fat",
            detail = "Weigh-ins and smart-scale body composition",
            icon = Icons.Filled.MonitorWeight,
            permissions = setOf(
                HealthConnectPermissions.READ_WEIGHT,
                HealthConnectPermissions.WEIGHT_WRITE,
                HealthConnectPermissions.READ_BODY_FAT,
                HealthConnectPermissions.BODY_FAT_WRITE,
            ),
        ),
        Group(
            title = "Height & basal metabolism",
            detail = "Profile height and calculated BMR",
            icon = Icons.Filled.Straighten,
            permissions = setOf(
                HealthConnectPermissions.READ_HEIGHT,
                HealthConnectPermissions.HEIGHT_WRITE,
                HealthConnectPermissions.READ_BMR,
                HealthConnectPermissions.BMR_WRITE,
            ),
        ),
        Group(
            title = "Workouts & calories burned",
            detail = "Exercise sessions, active and total calories",
            icon = Icons.Filled.DirectionsRun,
            permissions = setOf(
                HealthConnectPermissions.READ_EXERCISE,
                HealthConnectPermissions.READ_ACTIVE_CALORIES,
                HealthConnectPermissions.READ_TOTAL_CALORIES,
            ),
        ),
        Group(
            title = "Steps",
            detail = "Daily step records, deduplicated across sources",
            icon = Icons.Filled.Favorite,
            permissions = setOf(HealthConnectPermissions.READ_STEPS),
        ),
        Group(
            title = "Background reads",
            detail = "Optional: keep imports fresh while the app is closed",
            icon = Icons.Filled.Sync,
            permissions = setOf(HealthConnectPermissions.BACKGROUND_READ),
        ),
    )

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("Permissions", style = MaterialTheme.typography.titleMedium)
                Text(
                    "VoidFit only asks for the record types listed below. Each grant " +
                        "can be revoked in Health Connect at any time.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider()
            groups.forEach { group ->
                val granted = group.permissions.count { it in state.granted }
                val complete = granted == group.permissions.size
                ListItem(
                    leadingContent = { Icon(group.icon, contentDescription = null) },
                    headlineContent = { Text(group.title) },
                    supportingContent = {
                        Text(
                            if (complete) group.detail
                            else "${group.detail} · $granted/${group.permissions.size} granted",
                        )
                    },
                    trailingContent = {
                        if (complete) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = "Granted",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            Text(
                                "$granted/${group.permissions.size}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                )
            }
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onOpenRationale) {
                    Icon(
                        Icons.Filled.PrivacyTip,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Privacy rationale")
                }
                Button(
                    onClick = onRequestPermissions,
                    enabled = state.sdkAvailable,
                ) {
                    Text(if (state.hasAnyPermission) "Manage" else "Grant")
                }
            }
        }
    }
}

@Composable
private fun SyncCard(state: HealthConnectState, onSyncNow: () -> Unit) {
    val formatter = remember {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Sync, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Sync now", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                text = if (state.syncing) {
                    "Pushing local edits and reading Health Connect changes…"
                } else {
                    "Writes are deterministic, so repeating a sync updates records " +
                        "instead of duplicating them."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.syncing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Button(
                onClick = onSyncNow,
                enabled = state.settings.enabled && state.sdkAvailable && !state.syncing,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (state.syncing) "Syncing…" else "Sync Now")
            }
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Counter("Pushed", state.lastPushed)
                Counter("Imported", state.lastImported)
                Counter("Deletions", state.lastDeleted)
            }
            Text(
                text = state.lastSyncAt?.let {
                    "Last sync: ${formatter.format(Date(it))}"
                } ?: "Never synced.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.errorText?.let { error ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(Icons.Filled.ErrorOutline, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun Counter(label: String, value: Int) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value.toString(),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TogglesCard(
    state: HealthConnectState,
    onNutrition: (Boolean) -> Unit,
    onWater: (Boolean) -> Unit,
    onBody: (Boolean) -> Unit,
    onWorkouts: (Boolean) -> Unit,
    onSteps: (Boolean) -> Unit,
    onScale: (Boolean) -> Unit,
    onBackground: (Boolean) -> Unit,
) {
    val enabled = state.settings.enabled
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Text("What to sync", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Read and write choices are separate. Turning one off leaves the " +
                        "other direction untouched.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider()
            ToggleRow(
                title = "Meals",
                subtitle = "Write diary entries and read nutrition records",
                checked = state.settings.syncNutrition,
                enabled = enabled,
                onCheckedChange = onNutrition,
            )
            ToggleRow(
                title = "Water",
                subtitle = "Write hydration records",
                checked = state.settings.syncWater,
                enabled = enabled,
                onCheckedChange = onWater,
            )
            ToggleRow(
                title = "Weight, body fat, height & BMR",
                subtitle = "Write body metrics from weigh-ins and your profile",
                checked = state.settings.syncBody,
                enabled = enabled,
                onCheckedChange = onBody,
            )
            ToggleRow(
                title = "Workouts & active calories",
                subtitle = "Read exercise sessions and calorie burns from other apps",
                checked = state.settings.importWorkouts,
                enabled = enabled,
                onCheckedChange = onWorkouts,
            )
            ToggleRow(
                title = "Steps",
                subtitle = "Read daily steps and keep the strongest source per day",
                checked = state.settings.importSteps,
                enabled = enabled,
                onCheckedChange = onSteps,
            )
            ToggleRow(
                title = "Smart-scale weight",
                subtitle = "Import weight and body-fat records from a scale",
                checked = state.settings.importScale,
                enabled = enabled,
                onCheckedChange = onScale,
            )
            ToggleRow(
                title = "Background sync",
                subtitle = "Every 6 hours when the device is not low on battery",
                checked = state.settings.backgroundSync,
                enabled = enabled,
                onCheckedChange = onBackground,
            )
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = {
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
            )
        },
    )
}

@Composable
private fun DiagnosticsCard(state: HealthConnectState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Diagnostics", style = MaterialTheme.typography.titleMedium)
            DiagnosticLine(
                "SDK",
                when (state.sdkStatus) {
                    null -> "Checking…"
                    HealthConnectSdkStatus.AVAILABLE -> "Available"
                    HealthConnectSdkStatus.UPDATE_REQUIRED -> "Provider update required"
                    HealthConnectSdkStatus.UNAVAILABLE -> "Unavailable"
                },
            )
            DiagnosticLine("Permissions", "${state.grantedCount}/${state.permissionCount}")
            DiagnosticLine(
                "Background read",
                if (HealthConnectPermissions.BACKGROUND_READ in state.granted) "Granted" else "Not granted",
            )
            state.report?.let { report ->
                DiagnosticLine("Ignored own records", report.ignoredSelf.toString())
                DiagnosticLine("Overlapping calorie windows", report.ignoredOverlap.toString())
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Delta tokens are stored in the local database so a sync only " +
                    "reads what changed. An expired token falls back to a 30-day rescan.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DiagnosticLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
        )
    }
}

private const val ACTION_SHOW_PERMISSIONS_RATIONALE =
    "androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE"
private const val ACTION_HEALTH_CONNECT_SETTINGS = "androidx.health.ACTION_HEALTH_CONNECT_SETTINGS"
private const val HEALTH_CONNECT_STORE =
    "https://play.google.com/store/apps/details?id=com.google.android.apps.healthdata"
