package com.voidstack.fitness.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.voidstack.fitness.database.mapper.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.DayOfWeek

/**
 * UI/preference state that is *not* part of the profile row.
 *
 * Two things live here on purpose:
 *
 *  - **Onboarding completion.** It must be readable before the database is
 *    open, so the very first frame can decide between the wizard and the
 *    dashboard without a flash of the wrong screen. DataStore answers that in
 *    microseconds; a Room query would need the whole DB warm.
 *  - **Per-weekday calorie cycling.** MyFitnessPal's cycling is a property of a
 *    weekday (every Monday, not one Monday), so it cannot live in
 *    `day_goal_overrides`, which is keyed by a specific date.
 */
data class AppPreferences(
    val onboardingCompleted: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useDynamicColor: Boolean = true,
    /**
     * Calorie multiplier per weekday, keyed by [DayOfWeek]. Empty means "no
     * cycling" — the base goal applies to every day.
     */
    val weekdayMultipliers: Map<DayOfWeek, Double> = emptyMap(),
    /** Bumped when the user re-runs onboarding from More → Profile. */
    val profileRevision: Int = 0,
    /** True once the built-in starter recipe library has been inserted. */
    val starterRecipesSeeded: Boolean = false,
)

/** Storage seam so ViewModels can be tested against a fake, not DataStore. */
interface SettingsPreferences {
    val preferences: Flow<AppPreferences>
    suspend fun setOnboardingCompleted(completed: Boolean)
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setDynamicColor(enabled: Boolean)
    suspend fun setWeekdayMultipliers(multipliers: Map<DayOfWeek, Double>)
    suspend fun bumpProfileRevision()
    suspend fun setStarterRecipesSeeded(seeded: Boolean)
}

private val Context.preferenceStore: DataStore<Preferences> by preferencesDataStore(
    name = "voidfit_preferences",
)

/**
 * DataStore-backed implementation.
 *
 * The weekday map is serialised as seven fixed-order numbers rather than JSON:
 * the wire format then cannot drift, and a corrupt value decodes to "no cycling"
 * instead of an exception at startup.
 */
class DataStorePreferences(context: Context) : SettingsPreferences {

    private val store = context.applicationContext.preferenceStore

    override val preferences: Flow<AppPreferences> =
        store.data.map { prefs ->
            AppPreferences(
                onboardingCompleted = prefs[KEY_ONBOARDED] ?: false,
                themeMode = prefs[KEY_THEME]?.let { name ->
                    ThemeMode.entries.firstOrNull { it.name == name }
                } ?: ThemeMode.SYSTEM,
                useDynamicColor = prefs[KEY_DYNAMIC] ?: true,
                weekdayMultipliers = decodeMultipliers(prefs[KEY_WEEKDAY]),
                profileRevision = prefs[KEY_REVISION]?.toIntOrNull() ?: 0,
                starterRecipesSeeded = prefs[KEY_STARTER_RECIPES] ?: false,
            )
        }

    override suspend fun setOnboardingCompleted(completed: Boolean) {
        store.edit { it[KEY_ONBOARDED] = completed }
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        store.edit { it[KEY_THEME] = mode.name }
    }

    override suspend fun setDynamicColor(enabled: Boolean) {
        store.edit { it[KEY_DYNAMIC] = enabled }
    }

    override suspend fun setWeekdayMultipliers(multipliers: Map<DayOfWeek, Double>) {
        store.edit { it[KEY_WEEKDAY] = encodeMultipliers(multipliers) }
    }

    override suspend fun bumpProfileRevision() {
        store.edit { prefs ->
            val current = prefs[KEY_REVISION]?.toIntOrNull() ?: 0
            prefs[KEY_REVISION] = (current + 1).toString()
        }
    }

    override suspend fun setStarterRecipesSeeded(seeded: Boolean) {
        store.edit { it[KEY_STARTER_RECIPES] = seeded }
    }

    private fun encodeMultipliers(multipliers: Map<DayOfWeek, Double>): String =
        DayOfWeek.entries.joinToString(",") { day ->
            val value = multipliers[day] ?: 1.0
            if (value == value.toInt().toDouble()) value.toInt().toString()
            else "%.3f".format(value)
        }

    private fun decodeMultipliers(raw: String?): Map<DayOfWeek, Double> {
        if (raw.isNullOrBlank()) return emptyMap()
        val parts = raw.split(',')
        if (parts.size != DayOfWeek.entries.size) return emptyMap()
        val parsed = parts.map { it.trim().toDoubleOrNull() ?: return emptyMap() }
        // All-ones is the identity; storing it would make every day look cycled.
        if (parsed.all { it == 1.0 }) return emptyMap()
        return DayOfWeek.entries.zip(parsed).toMap()
    }

    private companion object {
        val KEY_ONBOARDED = booleanPreferencesKey("onboarding_completed")
        val KEY_THEME = stringPreferencesKey("theme_mode")
        val KEY_DYNAMIC = booleanPreferencesKey("dynamic_color")
        val KEY_WEEKDAY = stringPreferencesKey("weekday_multipliers")
        val KEY_REVISION = stringPreferencesKey("profile_revision")
        val KEY_STARTER_RECIPES = booleanPreferencesKey("starter_recipes_seeded")
    }
}
