package com.voidstack.fitness.photos

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.database.mapper.ProgressPhotoModel
import com.voidstack.fitness.database.mapper.WeightLogModel
import com.voidstack.fitness.tracking.TrackingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** A photo with the weigh-in it should be compared against. */
data class PhotoItem(
    val photo: ProgressPhotoModel,
    val nearestWeightKg: Double?,
    val file: java.io.File,
)

data class PhotosState(
    val items: List<PhotoItem> = emptyList(),
    val selected: List<String> = emptyList(),
    val busy: Boolean = false,
    val showCompare: Boolean = false,
    val message: String? = null,
) {
    val comparePair: List<PhotoItem>
        get() = selected.mapNotNull { id -> items.firstOrNull { it.photo.id == id } }
            .take(2)
}

/**
 * Progress photos and the comparison selection.
 *
 * Selecting a third photo drops the oldest selection instead of refusing the
 * tap: comparison is a two-slot tool, and silently doing nothing feels broken.
 */
@HiltViewModel
class PhotosViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val trackingRepository: TrackingRepository,
    private val clock: AppClock,
) : ViewModel() {

    private val selected = MutableStateFlow<List<String>>(emptyList())
    private val busy = MutableStateFlow(false)
    private val messages = MutableStateFlow<String?>(null)
    private val comparing = MutableStateFlow(false)

    val state: StateFlow<PhotosState> = combine(
        combine(
            trackingRepository.observePhotos(),
            trackingRepository.observeAllWeights(),
        ) { photos, weights -> photos to weights },
        selected,
        busy,
        messages,
        comparing,
    ) { (photos, weights), chosen, isBusy, message, showCompare ->
        val sorted = photos.sortedByDescending { it.date }
        PhotosState(
            items = sorted.map { photo ->
                PhotoItem(
                    photo = photo,
                    nearestWeightKg = photo.weightKg ?: nearestWeight(weights, photo),
                    file = PhotoStore.file(context, photo.filePath),
                )
            },
            selected = chosen,
            busy = isBusy,
            showCompare = showCompare,
            message = message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PhotosState(),
    )

    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val referenced = trackingRepository.photoPaths().toSet()
                PhotoStore.prune(context, referenced)
            }
        }
    }

    private fun nearestWeight(weights: List<WeightLogModel>, photo: ProgressPhotoModel): Double? =
        weights.filter { it.date <= photo.date }.maxByOrNull { it.date }?.weightKg
            ?: weights.minByOrNull { kotlin.math.abs(it.date.toEpochDays() - photo.date.toEpochDays()) }
                ?.weightKg

    fun addPhoto(uri: Uri) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            val result = runCatching {
                val fileName = withContext(Dispatchers.IO) { PhotoStore.save(context, uri) }
                val date = clock.today()
                val weight = withContext(Dispatchers.IO) {
                    trackingRepository.weights().filter { it.date <= date }
                        .maxByOrNull { it.date }?.weightKg
                }
                trackingRepository.logPhoto(
                    date = date,
                    takenAt = clock.nowMillis(),
                    filePath = fileName,
                    weightKg = weight,
                    now = clock.nowMillis(),
                )
            }
            busy.value = false
            messages.value = result.fold(
                onSuccess = { "Photo added" },
                onFailure = { it.message ?: "Could not save the photo" },
            )
        }
    }

    fun delete(item: PhotoItem) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            // Database first: if the file delete fails, prune() removes the
            // orphan later. The reverse order can leave a row pointing at a
            // missing file, which no later pass can repair.
            trackingRepository.deletePhoto(item.photo.id)
            withContext(Dispatchers.IO) {
                PhotoStore.delete(context, item.photo.filePath)
            }
            selected.update { it - item.photo.id }
            busy.value = false
            messages.value = "Photo deleted"
        }
    }

    fun toggleSelection(id: String) {
        selected.update { current ->
            when {
                id in current -> current - id
                current.size >= 2 -> listOf(current.last(), id)
                else -> current + id
            }
        }
    }

    fun compare() {
        if (selected.value.size == 2) comparing.value = true
    }

    fun closeCompare() {
        comparing.value = false
    }

    fun clearSelection() = selected.update { emptyList() }

    fun consumeMessage() = messages.update { null }
}
