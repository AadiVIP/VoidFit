package com.voidstack.fitness.backup

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.domain.export.BackupPayload
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** A parsed file waiting for the user to choose Replace or Merge. */
data class PendingImport(
    val fileName: String,
    val payload: BackupPayload,
    val diaryEntries: Int,
    val weights: Int,
    val exercises: Int,
    val recipes: Int,
    val customFoods: Int,
    val fastingSessions: Int,
    val warnings: List<String>,
)

data class BackupState(
    val busy: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    val pendingImport: PendingImport? = null,
    val lastResult: RestoreResult? = null,
)

/** SAF plumbing and import confirmation. */
@HiltViewModel
class BackupViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: BackupRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(BackupState())
    val state: StateFlow<BackupState> = _state.asStateFlow()

    fun exportJson(uri: Uri) = write(uri, "Backup exported") { repository.exportJson().toByteArray() }

    fun exportCsv(uri: Uri) = write(uri, "CSV archive exported") { repository.exportCsvZip() }

    private fun write(uri: Uri, success: String, content: suspend () -> ByteArray) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, message = null, error = null) }
        viewModelScope.launch {
            val result = runCatching {
                val bytes = withContext(Dispatchers.IO) { content() }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        ?: error("Could not open the selected file")
                }
            }
            _state.update {
                it.copy(
                    busy = false,
                    message = if (result.isSuccess) success else null,
                    error = result.exceptionOrNull()?.message,
                )
            }
        }
    }

    fun prepareImport(uri: Uri, fileName: String) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, message = null, error = null, pendingImport = null) }
        viewModelScope.launch {
            val result = runCatching {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("Could not open the selected file")
                }
                val payload = repository.parse(text).getOrThrow()
                val problems = repository.validate(payload)
                require(problems.isEmpty()) { problems.joinToString(" ") }
                PendingImport(
                    fileName = fileName,
                    payload = payload,
                    diaryEntries = payload.diaryEntries.size,
                    weights = payload.weightLogs.size,
                    exercises = payload.exerciseLogs.size,
                    recipes = payload.recipes.size,
                    customFoods = payload.customFoods.size,
                    fastingSessions = payload.fastingSessions.size,
                    warnings = problems,
                )
            }
            _state.update {
                it.copy(
                    busy = false,
                    pendingImport = result.getOrNull(),
                    error = result.exceptionOrNull()?.message,
                )
            }
        }
    }

    fun confirmImport(mode: RestoreMode) {
        val pending = _state.value.pendingImport ?: return
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, message = null, error = null) }
        viewModelScope.launch {
            val result = runCatching { repository.restore(pending.payload, mode) }
            _state.update {
                it.copy(
                    busy = false,
                    pendingImport = null,
                    lastResult = result.getOrNull(),
                    message = result.getOrNull()?.let { restored ->
                        val verb = if (mode == RestoreMode.REPLACE) "Restored" else "Merged"
                        "$verb ${restored.diaryEntries} diary entries"
                    },
                    error = result.exceptionOrNull()?.message,
                )
            }
        }
    }

    fun cancelImport() = _state.update { it.copy(pendingImport = null) }

    fun consumeMessage() = _state.update { it.copy(message = null, error = null) }
}
