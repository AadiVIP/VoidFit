package com.voidstack.fitness.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.catalog.CatalogRepository
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.data.search.FoodSearchRepository
import com.voidstack.fitness.data.search.FoodSearchResult
import com.voidstack.fitness.data.search.SearchOrigin
import com.voidstack.fitness.database.dao.FoodDao
import com.voidstack.fitness.database.mapper.FoodMapper
import com.voidstack.fitness.database.mapper.FoodModel
import com.voidstack.fitness.database.mapper.SavedMealModel
import com.voidstack.fitness.database.mapper.RecipeModel
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.diary.model.Portion
import com.voidstack.fitness.diary.timestampFor
import com.voidstack.fitness.ui.navigation.SearchMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import javax.inject.Inject

/** Search screen state. */
data class SearchState(
    val mode: SearchMode = SearchMode.FOOD,
    val query: String = "",
    val results: List<FoodSearchResult> = emptyList(),
    val recent: List<FoodModel> = emptyList(),
    val frequent: List<FoodModel> = emptyList(),
    val customFoods: List<FoodModel> = emptyList(),
    val savedMeals: List<SavedMealModel> = emptyList(),
    val recipes: List<RecipeModel> = emptyList(),
    val searching: Boolean = false,
    val searchingOnline: Boolean = false,
    val onlineSearched: Boolean = false,
    val message: String? = null,
    val meal: String = "Breakfast",
    val date: LocalDate,
) {
    val hasQuery: Boolean get() = query.isNotBlank()
    val isEmpty: Boolean
        get() = !searching && hasQuery && results.isEmpty()
}

/**
 * Food search.
 *
 * Typing goes through two stages: a local-only query after a short debounce so
 * results appear without any network wait, then — only when the user asks for it
 * — an Open Food Facts sweep that caches what it finds. Search-on-type plus
 * search-on-network in one keystroke stream would make every query feel slow on
 * a mobile connection.
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val searchRepository: FoodSearchRepository,
    private val catalogRepository: CatalogRepository,
    private val diaryRepository: DiaryRepository,
    private val foodDao: FoodDao,
    private val clock: AppClock,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val modeArg: String? = savedStateHandle["mode"]
    private val mealArg: String? = savedStateHandle["meal"]
    private val dateArg: String? = savedStateHandle["date"]

    private val _state = MutableStateFlow(
        SearchState(
            date = dateArg?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?: clock.today(),
            meal = mealArg?.takeIf { it.isNotBlank() } ?: "Breakfast",
            mode = modeArg?.let { name -> SearchMode.entries.firstOrNull { it.name == name } }
                ?: SearchMode.FOOD,
        ),
    )
    val state: StateFlow<SearchState> = _state.asStateFlow()

    private val queryFlow = MutableStateFlow("")

    init {
        loadSidebar()
        viewModelScope.launch {
            queryFlow.debounce(220L).collectLatest { q ->
                if (q.isBlank()) {
                    _state.update { it.copy(results = emptyList(), searching = false) }
                    return@collectLatest
                }
                _state.update { it.copy(searching = true) }
                val results = runCatching { searchRepository.searchLocal(q) }.getOrDefault(emptyList())
                _state.update { it.copy(results = results, searching = false) }
            }
        }
    }

    /** Prefills which meal/date a tapped result should be logged to. */
    fun configure(meal: String?, date: LocalDate?) {
        _state.update {
            it.copy(
                meal = meal?.takeIf { m -> m.isNotBlank() } ?: it.meal,
                date = date ?: it.date,
            )
        }
    }

    fun setMode(mode: SearchMode) = _state.update { it.copy(mode = mode) }

    fun setQuery(query: String) {
        _state.update { it.copy(query = query, onlineSearched = false) }
        queryFlow.value = query
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    /**
     * Runs an online search and merges cached hits into the list.
     *
     * Bounded by a timeout so a slow volunteer-run API cannot leave the button
     * spinning forever; on timeout the local results simply remain.
     */
    fun searchOnline() {
        val q = _state.value.query.trim()
        if (q.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(searchingOnline = true) }
            val results = withTimeoutOrNull(20_000L) {
                runCatching { searchRepository.search(q, allowRemote = true) }.getOrNull()
            }
            _state.update {
                it.copy(
                    searchingOnline = false,
                    onlineSearched = true,
                    results = results ?: it.results,
                    message = when {
                        results == null -> "Online search unavailable"
                        results.none { r -> r.origin == SearchOrigin.REMOTE } -> "No new online results"
                        else -> null
                    },
                )
            }
        }
    }

    /** Loads the tabs that are not query-driven. */
    fun loadSidebar() {
        viewModelScope.launch {
            val recent = runCatching { foodDao.topFoods(30).map(FoodMapper::toModel) }
                .getOrDefault(emptyList())
            _state.update { it.copy(frequent = recent, recent = recent) }
        }
        viewModelScope.launch {
            catalogRepository.observeCustomFoods().collect { list ->
                _state.update { it.copy(customFoods = list) }
            }
        }
        viewModelScope.launch {
            catalogRepository.observeSavedMeals().collect { list ->
                _state.update { it.copy(savedMeals = list) }
            }
        }
        viewModelScope.launch {
            catalogRepository.observeRecipes().collect { list ->
                _state.update { it.copy(recipes = list) }
            }
        }
    }

    /**
     * Quick-logs one serving from the result list without leaving search.
     *
     * The snackbar-style message goes through [SearchState.message] so the row
     * stays on screen — logging three foods in a row should not require three
     * navigations back and forth.
     */
    fun logQuickLog(food: FoodModel) {
        viewModelScope.launch {
            val ok = logOneServing(food)
            _state.update {
                it.copy(
                    message = if (ok) "Logged ${food.name}" else "Could not log ${food.name}",
                )
            }
        }
    }

    /**
     * Logs one serving of a food into the selected meal and date.
     *
     * Returns the entry so the caller can show a confirmation with the calories
     * that were actually recorded.
     */
    suspend fun logOneServing(food: FoodModel): Boolean {
        val current = _state.value
        return runCatching {
            diaryRepository.logFood(
                date = current.date,
                meal = current.meal,
                portion = Portion.oneServing(food.servingGrams),
                food = food,
                timestamp = timestampFor(
                    date = current.date,
                    hour = clock.nowHour(),
                    minute = clock.nowMinute(),
                    zone = clock.zone(),
                ),
            )
            foodDao.incrementPopularity(food.id)
            true
        }.getOrDefault(false)
    }
}

/** Small clock helpers so the search screen stamps a sensible "now" time. */
private fun AppClock.nowHour(): Int =
    kotlinx.datetime.Instant.fromEpochMilliseconds(nowMillis()).toLocalDateTime(zone()).hour

private fun AppClock.nowMinute(): Int =
    kotlinx.datetime.Instant.fromEpochMilliseconds(nowMillis()).toLocalDateTime(zone()).minute
