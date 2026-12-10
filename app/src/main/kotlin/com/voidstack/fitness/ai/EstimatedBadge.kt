package com.voidstack.fitness.ai

import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.voidstack.fitness.ui.components.formatNumber

/**
 * The "this number is a guess" badge.
 *
 * Shared by every review surface so the same phrase appears in the same colour
 * everywhere. Making it one composable rather than a copy-pasted chip is
 * deliberate: consistency is the *safety* feature here — a user should recognise
 * an AI estimate instantly, on any screen, without reading carefully.
 */
@Composable
fun EstimatedBadge(kcalPer100g: Double) {
    AssistChip(
        onClick = { },
        label = {
            Text(
                "Estimated by AI · ${formatNumber(kcalPer100g, 0)} kcal per 100 g",
                style = MaterialTheme.typography.labelSmall,
            )
        },
        colors = AssistChipDefaults.assistChipColors(
            labelColor = MaterialTheme.colorScheme.onTertiaryContainer,
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        ),
    )
}
