package com.voidstack.fitness.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voidstack.fitness.data.search.FoodSearchResult
import com.voidstack.fitness.data.search.SearchOrigin
import com.voidstack.fitness.database.mapper.FoodModel
import com.voidstack.fitness.database.mapper.RecipeModel
import com.voidstack.fitness.database.mapper.SavedMealModel
import com.voidstack.fitness.ui.components.EmptyState
import com.voidstack.fitness.ui.components.formatKcal
import com.voidstack.fitness.ui.components.formatNumber
import com.voidstack.fitness.ui.navigation.SearchMode

/**
 * Food search.
 *
 * Six tabs sit above one search field because the tabs are all "where do I find
 * this food" answers: type it, pick a recent, pick a frequent, pick something I
 * made, pick a saved bundle, pick a recipe. The search field and the offline
 * index do the work; the tabs are lenses on the same corpus.
 */
@Composable
fun SearchScreen(
    onOpenFood: (foodId: String) -> Unit,
    onOpenRecipe: (recipeId: String) -> Unit,
    onOpenSavedMeal: (savedMealId: String) -> Unit,
    onCreateCustomFood: () -> Unit,
    onScanBarcode: () -> Unit,
    onBack: () -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { viewModel.loadSidebar() }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::setQuery,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text("Search foods, brands, barcodes") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (state.searching) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = onScanBarcode) {
                        Icon(Icons.Filled.QrCodeScanner, contentDescription = "Scan barcode")
                    }
                }
            },
            singleLine = true,
        )

        ScrollableTabRow(
            selectedTabIndex = state.mode.ordinal,
            edgePadding = 12.dp,
        ) {
            SearchMode.entries.forEach { mode ->
                Tab(
                    selected = state.mode == mode,
                    onClick = { viewModel.setMode(mode) },
                    text = { Text(tabLabel(mode)) },
                )
            }
        }

        if (state.hasQuery) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (state.searchingOnline) "Searching Open Food Facts…"
                    else "${state.results.size} result(s)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = viewModel::searchOnline,
                    enabled = !state.searchingOnline,
                ) {
                    Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Search online")
                }
            }
        }

        val listModifier = Modifier.fillMaxSize()
        when {
            state.hasQuery -> {
                if (state.isEmpty) {
                    EmptyState(
                        title = "No matches",
                        message = "Try a different spelling, or search Open Food Facts.",
                        modifier = listModifier,
                    )
                } else {
                    LazyColumn(
                        modifier = listModifier,
                        contentPadding = PaddingValues(bottom = 96.dp),
                    ) {
                        items(state.results, key = { it.food.id }) { result ->
                            SearchResultRow(
                                result = result,
                                onClick = { onOpenFood(result.food.id) },
                                onQuickLog = {
                                    viewModel.logQuickLog(result.food)
                                },
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
            state.mode == SearchMode.CUSTOM -> {
                LazyColumn(modifier = listModifier, contentPadding = PaddingValues(bottom = 96.dp)) {
                    items(state.customFoods, key = { it.id }) { food ->
                        FoodRow(food = food, onClick = { onOpenFood(food.id) })
                        HorizontalDivider()
                    }
                    item {
                        TextButton(
                            onClick = onCreateCustomFood,
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                        ) {
                            Icon(Icons.Filled.AddCircle, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Create a custom food")
                        }
                    }
                }
            }
            state.mode == SearchMode.RECIPES -> {
                LazyColumn(modifier = listModifier, contentPadding = PaddingValues(bottom = 96.dp)) {
                    items(state.recipes, key = { it.id }) { recipe ->
                        RecipeRow(recipe = recipe, onClick = { onOpenRecipe(recipe.id) })
                        HorizontalDivider()
                    }
                    if (state.recipes.isEmpty()) {
                        item {
                            EmptyState(
                                title = "No recipes yet",
                                message = "Build a recipe from ingredients and log it in one tap.",
                            )
                        }
                    }
                }
            }
            state.mode == SearchMode.MEALS -> {
                LazyColumn(modifier = listModifier, contentPadding = PaddingValues(bottom = 96.dp)) {
                    items(state.savedMeals, key = { it.id }) { meal ->
                        SavedMealRow(meal = meal, onClick = { onOpenSavedMeal(meal.id) })
                        HorizontalDivider()
                    }
                    if (state.savedMeals.isEmpty()) {
                        item {
                            EmptyState(
                                title = "No saved meals",
                                message = "Save a diary meal to re-log it in one tap.",
                            )
                        }
                    }
                }
            }
            else -> {
                val items = if (state.mode == SearchMode.RECENT) state.recent else state.frequent
                if (items.isEmpty()) {
                    EmptyState(
                        title = if (state.mode == SearchMode.RECENT) "Nothing recent" else "Nothing frequent yet",
                        message = "Foods you log will appear here.",
                        modifier = listModifier,
                    )
                } else {
                    LazyColumn(modifier = listModifier, contentPadding = PaddingValues(bottom = 96.dp)) {
                        items(items, key = { it.id }) { food ->
                            FoodRow(food = food, onClick = { onOpenFood(food.id) })
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

private fun tabLabel(mode: SearchMode): String = when (mode) {
    SearchMode.FOOD -> "Search"
    SearchMode.RECENT -> "Recent"
    SearchMode.FREQUENT -> "Frequent"
    SearchMode.CUSTOM -> "Custom"
    SearchMode.MEALS -> "Meals"
    SearchMode.RECIPES -> "Recipes"
}

@Composable
private fun SearchResultRow(
    result: FoodSearchResult,
    onClick: () -> Unit,
    onQuickLog: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                result.food.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle(result.food),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (result.origin == SearchOrigin.REMOTE) {
            Badge("Online")
        }
        IconButton(onClick = onQuickLog) {
            Icon(Icons.Filled.AddCircle, contentDescription = "Log one serving")
        }
    }
}

@Composable
private fun FoodRow(food: FoodModel, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(food.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                subtitle(food),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (food.isUserCreated) Badge("Mine")
        if (food.isVerified) Icon(Icons.Filled.Star, contentDescription = null, modifier = Modifier.size(14.dp))
    }
}

@Composable
private fun RecipeRow(recipe: RecipeModel, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(recipe.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                "${formatKcal(recipe.perServing.caloriesKcal)} kcal/serving · ${recipe.servings} servings",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(Icons.Filled.History, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun SavedMealRow(meal: SavedMealModel, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(meal.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                "${formatKcal(meal.nutrients.caloriesKcal)} kcal · ${meal.itemCount} items",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Badge(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier
            .background(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(6.dp),
            )
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
    Spacer(Modifier.width(8.dp))
}

private fun subtitle(food: FoodModel): String = buildString {
    food.brand?.takeIf { it.isNotBlank() }?.let { append(it).append(" · ") }
    append("${formatKcal(food.per100g.caloriesKcal)} kcal / 100 g")
    if (food.servingGrams > 0 && food.servingGrams != 100.0) {
        append(" · ${formatNumber(food.servingGrams, 0)} g serving")
    }
}
