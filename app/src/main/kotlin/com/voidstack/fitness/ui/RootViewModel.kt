package com.voidstack.fitness.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.voidstack.fitness.data.SettingsPreferences
import com.voidstack.fitness.data.UserSettingsRepository
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.ui.theme.ThemeMode
import com.voidstack.fitness.ui.theme.ThemePreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the root screen needs to decide which tree to show. */
data class RootState(
    val loaded: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val theme: ThemePreferences = ThemePreferences(),
    val settings: UserSettings = UserSettings.defaults(),
)

@HiltViewModel
class RootViewModel @Inject constructor(
    private val preferences: SettingsPreferences,
    private val settingsRepository: UserSettingsRepository,
) : ViewModel() {

    val state: StateFlow<RootState> = combine(
        preferences.preferences,
        settingsRepository.observe(),
    ) { prefs, settings ->
        RootState(
            loaded = true,
            // DataStore is authoritative for "has onboarding run" because the
            // wizard writes it first; the profile row is the fallback for a
            // database restored from a backup that has the flag set.
            onboardingCompleted = prefs.onboardingCompleted || settings.onboardingCompleted,
            theme = ThemePreferences(
                mode = prefs.themeMode.toThemeMode(),
                useDynamicColor = prefs.useDynamicColor,
            ),
            settings = settings,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = RootState(),
    )

    fun setOnboardingCompleted() {
        viewModelScope.launch {
            preferences.setOnboardingCompleted(true)
            settingsRepository.save(settingsRepository.current().copy(onboardingCompleted = true))
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferences.setThemeMode(mode.toDataThemeMode()) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { preferences.setDynamicColor(enabled) }
    }
}

/** Maps the mapper-layer theme enum onto the UI theme enum. */
fun com.voidstack.fitness.database.mapper.ThemeMode.toThemeMode(): ThemeMode = when (this) {
    com.voidstack.fitness.database.mapper.ThemeMode.SYSTEM -> ThemeMode.SYSTEM
    com.voidstack.fitness.database.mapper.ThemeMode.LIGHT -> ThemeMode.LIGHT
    com.voidstack.fitness.database.mapper.ThemeMode.DARK -> ThemeMode.DARK
    com.voidstack.fitness.database.mapper.ThemeMode.AMOLED -> ThemeMode.AMOLED
}

/** Reverse mapping for persistence. */
fun ThemeMode.toDataThemeMode(): com.voidstack.fitness.database.mapper.ThemeMode = when (this) {
    ThemeMode.SYSTEM -> com.voidstack.fitness.database.mapper.ThemeMode.SYSTEM
    ThemeMode.LIGHT -> com.voidstack.fitness.database.mapper.ThemeMode.LIGHT
    ThemeMode.DARK -> com.voidstack.fitness.database.mapper.ThemeMode.DARK
    ThemeMode.AMOLED -> com.voidstack.fitness.database.mapper.ThemeMode.AMOLED
}

/** Convenience accessor so screens can subscribe to the root state. */
@Composable
fun rememberRootViewModel(): RootViewModel = hiltViewModel()

/** Reads the current root state. */
@Composable
fun rememberRootState(viewModel: RootViewModel = rememberRootViewModel()): RootState {
    val state by viewModel.state.collectAsStateWithLifecycle()
    return state
}

/** Placeholder modifier default, kept so call sites can be uniform. */
internal fun Modifier.rootDefault(): Modifier = this
