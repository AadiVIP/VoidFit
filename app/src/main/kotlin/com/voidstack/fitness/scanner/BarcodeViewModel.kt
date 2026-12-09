package com.voidstack.fitness.scanner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.off.OffRepository
import com.voidstack.fitness.database.dao.FoodDao
import com.voidstack.fitness.database.mapper.FoodMapper
import com.voidstack.fitness.database.mapper.FoodModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

/** Where a resolved barcode came from. */
enum class BarcodeSource { LOCAL, OPEN_FOOD_FACTS, USER_FOOD, UNKNOWN }

/** Barcode scan screen state. */
data class BarcodeState(
    val scanning: Boolean = true,
    val resolving: Boolean = false,
    val lastCode: String? = null,
    val found: FoodModel? = null,
    val source: BarcodeSource = BarcodeSource.UNKNOWN,
    val error: String? = null,
    val notFoundCode: String? = null,
    val allowOnline: Boolean = true,
) {
    /** True when the camera should keep looking for a frame. */
    val shouldScan: Boolean get() = scanning && !resolving && found == null
}

/**
 * Barcode resolution.
 *
 * The camera is a *producer* of barcode strings; everything else here is pure
 * logic, which is what makes this class testable in a JVM test with a fake
 * [FoodDao] and a fake [OffRepository]. Order of resolution is deliberate:
 *
 *  1. Local `foods` row — instant, works in a shop basement with no signal.
 *  2. Open Food Facts — only if the local table has never seen this barcode.
 *
 * A code that resolves through step 2 is cached by [OffRepository] before it is
 * returned, so scanning the same product twice is a local read the second time.
 */
@HiltViewModel
class BarcodeViewModel @Inject constructor(
    private val foodDao: FoodDao,
    private val offRepository: OffRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(BarcodeState())
    val state: StateFlow<BarcodeState> = _state.asStateFlow()

    /** Guards against the camera firing the same frame dozens of times. */
    private var handledCode: String? = null

    fun onCodeDetected(raw: String) {
        val code = raw.trim()
        if (code.isEmpty()) return
        if (code == handledCode) return
        handledCode = code
        resolve(code)
    }

    fun resolve(code: String) {
        if (_state.value.resolving) return
        _state.update {
            it.copy(
                resolving = true,
                lastCode = code,
                error = null,
                notFoundCode = null,
                found = null,
                source = BarcodeSource.UNKNOWN,
            )
        }
        viewModelScope.launch {
            try {
                val result = resolveBarcode(
                    code = code,
                    lookupLocal = { foodDao.findByBarcode(it) },
                    lookupRemote = { barcode -> offRepository.lookupBarcode(barcode) },
                    allowOnline = _state.value.allowOnline,
                )
                _state.update {
                    when {
                        result == null -> it.copy(
                            resolving = false,
                            notFoundCode = code,
                            error = "No product matches $code",
                        )
                        else -> it.copy(
                            resolving = false,
                            found = result,
                            source = classify(result),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(resolving = false, error = e.message ?: "Lookup failed")
                }
            }
        }
    }

    /** Re-arms the scanner so the user can scan something else. */
    fun reset() {
        handledCode = null
        _state.update {
            BarcodeState(
                scanning = true,
                allowOnline = it.allowOnline,
            )
        }
    }

    fun setAllowOnline(enabled: Boolean) = _state.update { it.copy(allowOnline = enabled) }

    fun stopCamera() = _state.update { it.copy(scanning = false) }

    private fun classify(food: FoodModel): BarcodeSource = when {
        food.isUserCreated -> BarcodeSource.USER_FOOD
        food.source.equals("OPEN_FOOD_FACTS", ignoreCase = true) -> BarcodeSource.OPEN_FOOD_FACTS
        else -> BarcodeSource.LOCAL
    }

    companion object {

        /**
         * Pure resolution pipeline, extracted so tests can drive it directly.
         *
         * @param lookupLocal returns the local row for a barcode, if any.
         * @param lookupRemote returns the remote product, caching it as a side
         *   effect of asking; only called when the local table misses.
         */
        suspend fun resolveBarcode(
            code: String,
            lookupLocal: suspend (String) -> com.voidstack.fitness.database.entity.FoodEntity?,
            lookupRemote: suspend (String) -> FoodModel?,
            allowOnline: Boolean = true,
        ): FoodModel? {
            val trimmed = code.trim()
            if (trimmed.isEmpty()) return null
            lookupLocal(trimmed)?.let { return FoodMapper.toModel(it) }
            if (!allowOnline) return null
            return lookupRemote(trimmed)
        }
    }
}
