package com.voidstack.fitness.plans

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Grocery list screen state. */
data class GroceryUiState(
    val loading: Boolean = true,
    val busy: Boolean = false,
    val items: List<GroceryEntry> = emptyList(),
    val message: String? = null,
    val editing: GroceryEntry? = null,
    val confirmingRebuild: Boolean = false,
) {
    val checkedCount: Int get() = items.count { it.checked }
    val progress: Float get() = if (items.isEmpty()) 0f else checkedCount.toFloat() / items.size
    val hasChecked: Boolean get() = checkedCount > 0
    val manualCount: Int get() = items.count { it.manual }

    /** Aisle order comes from the repository rows; this preserves it. */
    val grouped: List<Pair<String, List<GroceryEntry>>>
        get() = items.groupBy { it.aisle }.map { (aisle, rows) -> aisle to rows }
}

/**
 * Owns the shopping list.
 *
 * Generation is deliberately manual: the planner can rebuild the generated rows
 * whenever it wants, but the user decides when the visible list is replaced.
 * Manual rows live with `plan_id = null` and are never touched unless the user
 * explicitly chooses to clear them.
 */
@HiltViewModel
class GroceryListViewModel @Inject constructor(
    private val repository: GroceryListRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(GroceryUiState())
    val state: StateFlow<GroceryUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            repository.observeItems().collect { items ->
                _state.update { it.copy(items = items, loading = false) }
            }
        }
    }

    fun toggle(id: String, checked: Boolean) {
        viewModelScope.launch { repository.setChecked(id, checked) }
    }

    fun clearChecked() {
        viewModelScope.launch {
            repository.clearChecked()
            _state.update { it.copy(message = "Cleared the checked items.") }
        }
    }

    fun addManual(name: String, quantity: String) {
        viewModelScope.launch {
            val added = repository.addManual(
                name = name,
                display = quantity.trim().ifBlank { "1 item" },
            )
            _state.update {
                it.copy(
                    message = if (added == null) "Enter an item name." else "Added ${added.name}.",
                )
            }
        }
    }

    fun beginEdit(item: GroceryEntry) = _state.update { it.copy(editing = item) }

    fun cancelEdit() = _state.update { it.copy(editing = null) }

    fun saveEdit(id: String, name: String, quantity: String) {
        viewModelScope.launch {
            val ok = repository.updateManual(id, name, quantity)
            _state.update {
                it.copy(
                    editing = null,
                    message = if (ok) "Item updated." else "Enter an item name.",
                )
            }
        }
    }

    fun delete(item: GroceryEntry) {
        viewModelScope.launch {
            repository.delete(item.id)
            _state.update {
                it.copy(
                    editing = null,
                    message = "Removed ${item.name}.",
                )
            }
        }
    }

    fun requestRebuild() = _state.update { it.copy(confirmingRebuild = true) }

    fun dismissRebuild() = _state.update { it.copy(confirmingRebuild = false) }

    /** Rebuild derived rows, keeping manual items. */
    fun rebuildKeepingManual() {
        rebuild(keepManual = true)
        _state.update { it.copy(confirmingRebuild = false) }
    }

    /** Rebuild and remove everything, including manual items. */
    fun rebuildClearingManual() {
        rebuild(keepManual = false)
        _state.update { it.copy(confirmingRebuild = false) }
    }

    private fun rebuild(keepManual: Boolean) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = null) }
            val result = runCatching {
                repository.rebuildFromLatestPlan(keepManual = keepManual)
            }.getOrNull()
            _state.update {
                it.copy(
                    busy = false,
                    message = if (result == null) {
                        "Could not rebuild the grocery list."
                    } else {
                        repository.describe(result)
                    },
                )
            }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }
}
