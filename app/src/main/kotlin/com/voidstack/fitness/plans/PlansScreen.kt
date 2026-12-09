package com.voidstack.fitness.plans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.ui.components.EmptyState
import com.voidstack.fitness.ui.components.formatKcal
import com.voidstack.fitness.ui.components.formatNumber

/**
 * Plans.
 *
 * The weekly planner lands in a later phase; the library it builds from is ready
 * now, so the tab shows what the user can already assemble and says plainly what
 * is still coming.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlansScreen(
    onOpenSavedMeals: () -> Unit,
    onOpenRecipes: () -> Unit,
    viewModel: PlansViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(topBar = { TopAppBar(title = { Text("Plans") }) }) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Build once, log all week",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Saved meals and recipes are the building blocks of the weekly " +
                                "planner. Assemble them now; scheduling arrives with Phase 4.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LibraryTile(
                        title = "Saved meals",
                        count = state.savedMeals.size,
                        icon = { Icon(Icons.Filled.Restaurant, contentDescription = null) },
                        onClick = onOpenSavedMeals,
                        modifier = Modifier.weight(1f),
                    )
                    LibraryTile(
                        title = "Recipes",
                        count = state.recipes.size,
                        icon = { Icon(Icons.Filled.MenuBook, contentDescription = null) },
                        onClick = onOpenRecipes,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            item {
                Text("Saved meals", style = MaterialTheme.typography.titleMedium)
            }
            if (state.savedMeals.isEmpty()) {
                item {
                    EmptyState(
                        title = "Nothing saved yet",
                        message = "Open the diary, tap a meal's menu and save it as a template.",
                    )
                }
            } else {
                items(state.savedMeals, key = { it.id }) { meal ->
                    LibraryRow(
                        name = meal.name,
                        detail = "${formatKcal(meal.nutrients.caloriesKcal)} kcal · " +
                            "${meal.itemCount} item(s)",                        onClick = onOpenSavedMeals,
                    )
                }
            }

            item {
                Text("Recipes", style = MaterialTheme.typography.titleMedium)
            }
            if (state.recipes.isEmpty()) {
                item {
                    EmptyState(
                        title = "No recipes yet",
                        message = "A recipe tracks ingredients and cooked yield, then logs per serving.",
                    )
                }
            } else {
                items(state.recipes, key = { it.id }) { recipe ->
                    LibraryRow(
                        name = recipe.name,
                        detail = "${formatNumber(recipe.servings.toDouble(), 1)} serving(s) · " +
                            "${formatKcal(recipe.perServing.caloriesKcal)} kcal each",
                        onClick = onOpenRecipes,
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryTile(
    title: String,
    count: Int,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                icon()
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Text(
                "$count",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun LibraryRow(name: String, detail: String, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
