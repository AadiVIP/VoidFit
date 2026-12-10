package com.voidstack.fitness.testing

import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.data.AppPreferences
import com.voidstack.fitness.data.HealthConnectSettings
import com.voidstack.fitness.data.SettingsPreferences
import com.voidstack.fitness.database.mapper.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.atStartOfDayIn

/** A deterministic clock, set to a fixed instant by default. */
class FixedClock(
    var millis: Long = 1_733_011_200_000, // 2024-12-01T00:00:00Z
    var zone: TimeZone = TimeZone.UTC,
) : AppClock {
    override fun nowMillis(): Long = millis
    override fun today(): LocalDate =
        kotlinx.datetime.Instant.fromEpochMilliseconds(millis)
            .toLocalDateTime(zone).date
    override fun zone(): TimeZone = zone
}

/**
 * In-memory [SettingsPreferences].
 *
 * DataStore itself is an implementation detail; the app-level tests care about
 * the behaviour "write a value, read it back", which this fake provides without
 * an Android file system.
 */
class FakeSettingsPreferences(
    initial: AppPreferences = AppPreferences(),
) : SettingsPreferences {

    private val state = MutableStateFlow(initial)
    override val preferences: Flow<AppPreferences> = state

    val current: AppPreferences get() = state.value

    override suspend fun setOnboardingCompleted(completed: Boolean) {
        state.update { it.copy(onboardingCompleted = completed) }
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        state.update { it.copy(themeMode = mode) }
    }

    override suspend fun setDynamicColor(enabled: Boolean) {
        state.update { it.copy(useDynamicColor = enabled) }
    }

    override suspend fun setWeekdayMultipliers(multipliers: Map<DayOfWeek, Double>) {
        state.update { it.copy(weekdayMultipliers = multipliers) }
    }

    override suspend fun bumpProfileRevision() {
        state.update { it.copy(profileRevision = it.profileRevision + 1) }
    }

    override suspend fun setStarterRecipesSeeded(seeded: Boolean) {
        state.update { it.copy(starterRecipesSeeded = seeded) }
    }

    override suspend fun setHealthConnect(settings: HealthConnectSettings) {
        state.update { it.copy(healthConnect = settings) }
    }

    override suspend fun setAi(config: com.voidstack.fitness.domain.ai.AiConfig) {
        state.update { it.copy(ai = config) }
    }
}

/** Epoch millis at local start of day, for diary timestamp assertions. */
fun LocalDate.startMillis(zone: TimeZone = TimeZone.UTC): Long =
    atStartOfDayIn(zone).toEpochMilliseconds()
