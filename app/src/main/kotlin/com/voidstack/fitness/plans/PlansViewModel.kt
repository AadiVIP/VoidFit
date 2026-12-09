package com.voidstack.fitness.plans

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.catalog.CatalogRepository
import com.voidstack.fitness.database.mapper.RecipeModel
import com.voidstack.fitness.database.mapper.SavedMealModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Plans-tab state: the reusable things a week is built from. */
data class PlansState(
    val savedMeals: List<SavedMealModel> = emptyList(),
    val recipes: List<RecipeModel> = emptyList(),
    val loading: Boolean = true,
)

/**
 * Plans landing.
 *
 * The weekly planner itself arrives in a later phase; what exists today is the
 * library it will draw from. Showing those two collections here — instead of an
 * empty "coming soon" screen — means the tab already earns its place in the
 * bottom bar and nothing is a dead end.
 */
@HiltViewModel
class PlansViewModel @Inject constructor(
    catalogRepository: CatalogRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(PlansState())
    val state: StateFlow<PlansState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            catalogRepository.observeSavedMeals().collect { meals ->
                _state.update { it.copy(savedMeals = meals, loading = false) }
            }
        }
        viewModelScope.launch {
            catalogRepository.observeRecipes().collect { recipes ->
                _state.update { it.copy(recipes = recipes, loading = false) }
            }
        }
    }
}
