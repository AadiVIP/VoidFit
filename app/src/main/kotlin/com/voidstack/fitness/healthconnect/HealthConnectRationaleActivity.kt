package com.voidstack.fitness.healthconnect

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.voidstack.fitness.ui.theme.VoidFitTheme

/**
 * Required by Health Connect: the `ACTION_SHOW_PERMISSIONS_RATIONALE` target.
 *
 * This is the privacy policy the system links to before the permission sheet.
 * It has to answer three questions plainly: what is read, what is written, and
 * where the data goes. For VoidFit the last answer is "nowhere" — the entire
 * sync runs against the local Health Connect provider.
 */
class HealthConnectRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            VoidFitTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .windowInsetsPadding(WindowInsets.safeDrawing)
                            .padding(horizontal = 24.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.HealthAndSafety,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp),
                            )
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(
                                    "Health Connect",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "VoidFit sync policy",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        Text(
                            "VoidFit can move nutrition and body data between its own " +
                                "database and Android Health Connect. Sync is opt-in, and " +
                                "every direction has its own switch in More → Health Connect.",
                            style = MaterialTheme.typography.bodyLarge,
                        )

                        PolicyCard(
                            title = "What VoidFit writes",
                            icon = Icons.Filled.Sync,
                            lines = listOf(
                                "Individual diary entries: food name, meal type, calories, " +
                                    "macros and the micronutrients you logged.",
                                "Water entries, weigh-ins, body-fat percentage, your profile " +
                                    "height and your calculated basal metabolic rate.",
                                "Each record carries a stable client id, so editing a meal " +
                                    "updates the existing Health Connect record rather than " +
                                    "creating a duplicate.",
                            ),
                        )

                        PolicyCard(
                            title = "What VoidFit reads",
                            icon = Icons.Filled.CheckCircle,
                            lines = listOf(
                                "Workout sessions, active and total calories burned, and " +
                                    "daily steps from other apps and wearables.",
                                "Weight and body-fat records from a smart scale, when you " +
                                    "enable that import.",
                                "Only the record types you enable are requested. Records " +
                                    "that VoidFit wrote itself are ignored on import, so " +
                                    "your own meals and weigh-ins are never counted twice.",
                            ),
                        )

                        PolicyCard(
                            title = "Where the data goes",
                            icon = Icons.Filled.Lock,
                            lines = listOf(
                                "Nowhere. VoidFit has no sync server and does not upload " +
                                    "Health Connect data.",
                                "Reads and writes happen through the Health Connect provider " +
                                    "on this device. Backups are files you create yourself.",
                                "The optional background permission only lets the periodic " +
                                    "worker read new records while the app is closed. Without " +
                                    "it, sync runs when you open the app or tap Sync Now.",
                            ),
                        )

                        HorizontalDivider()

                        Text(
                            "You stay in control",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Turning the master switch off stops background work " +
                                "immediately. You can revoke any individual permission from " +
                                "the Health Connect app at any time, and deleting a local row " +
                                "asks Health Connect to delete the record VoidFit wrote for it.",
                            style = MaterialTheme.typography.bodyMedium,
                        )

                        Text(
                            "VoidFit's nutrition database and diary stay on this device. " +
                                "Health Connect is a bridge between apps on the same phone, " +
                                "not a cloud account.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        Button(
                            onClick = { finish() },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Done")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PolicyCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    lines: List<String>,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            lines.forEach { line ->
                Row {
                    Text("•", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        line,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}
