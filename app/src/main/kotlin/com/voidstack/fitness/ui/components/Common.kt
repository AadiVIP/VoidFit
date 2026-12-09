package com.voidstack.fitness.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Formats a double without a trailing ".0". */
fun formatNumber(value: Double, decimals: Int = 0): String {
    if (value.isNaN() || value.isInfinite()) return "—"
    return if (decimals <= 0) value.roundToInt().toString()
    else String.format("%.${decimals}f", value)
}

/** Compact calorie display: 1,234 with a thousands separator. */
fun formatKcal(value: Double): String {
    val rounded = value.roundToInt()
    return if (rounded >= 1000) String.format("%,d", rounded) else rounded.toString()
}

/** Sign-aware delta: "+0.4 kg", "−1.2 kg". */
fun formatSigned(value: Double, unit: String = "", decimals: Int = 1): String {
    val sign = if (value > 0) "+" else if (value < 0) "\u2212" else ""
    val abs = kotlin.math.abs(value)
    return "$sign${formatNumber(abs, decimals)}$unit"
}

/** A labelled progress bar used by the macro rows and meal headers. */
@Composable
fun NutrientBar(
    label: String,
    value: Double,
    target: Double,
    unit: String = "g",
    color: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier,
) {
    androidx.compose.foundation.layout.Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = if (target > 0) {
                    "${formatNumber(value)} / ${formatNumber(target)} $unit"
                } else {
                    "${formatNumber(value)} $unit"
                },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        androidx.compose.material3.LinearProgressIndicator(
            progress = {
                if (target <= 0.0) 0f
                else (value / target).coerceIn(0.0, 1.0).toFloat()
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }
}

/** Small "no data yet" block shared by the empty states. */
@Composable
fun EmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        icon?.let {
            androidx.compose.foundation.layout.Box(modifier = Modifier.size(48.dp)) { it() }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
