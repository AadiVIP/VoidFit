package com.voidstack.fitness.fasting

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The app-level food-log guard.
 *
 * Kept separate from [FastingViewModel] because it must exist while no fasting
 * screen is on the back stack: logging lunch from search is exactly when the
 * prompt matters.
 */
@HiltViewModel
class FastPromptViewModel @Inject constructor(
    private val repository: FastingRepository,
) : ViewModel() {

    val prompt: StateFlow<ActiveFastPrompt?> = repository.prompt

    fun endFastNow() {
        viewModelScope.launch {
            repository.complete(System.currentTimeMillis())
            repository.dismissPrompt()
        }
    }

    fun keepFasting() = repository.dismissPrompt()
}
