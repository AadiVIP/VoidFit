package com.voidstack.fitness.data

import com.voidstack.fitness.database.dao.ProfileDao
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.database.mapper.UserSettingsMapper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import java.util.UUID
import kotlinx.datetime.Instant

/**
 * A clock seam.
 *
 * Every screen that shows "today" needs one, and a test that asserts on relative
 * dates cannot use the wall clock. Keeping it an interface means the date logic
 * is exercised deterministically instead of being run against whatever day the
 * CI machine happens to be on.
 */
interface AppClock {
    fun nowMillis(): Long
    fun today(): LocalDate
    fun zone(): TimeZone
}

class SystemAppClock : AppClock {
    override fun nowMillis(): Long = System.currentTimeMillis()

    override fun today(): LocalDate =
        Instant.fromEpochMilliseconds(nowMillis())
            .toLocalDateTime(zone())
            .date

    override fun zone(): TimeZone = TimeZone.currentSystemDefault()
}

/** Single source of new row ids. */
object Ids {
    fun newId(): String = UUID.randomUUID().toString()
}

/**
 * Reads and writes the single profile row.
 *
 * [observe] never emits null: before onboarding has written a row the app still
 * needs a coherent set of defaults to render the wizard's initial values, so a
 * missing row maps to [UserSettings.defaults] rather than to nothing.
 */
class UserSettingsRepository(
    private val profileDao: ProfileDao,
) {

    fun observe(): Flow<UserSettings> = profileDao.observe().map { entity ->
        entity?.let(UserSettingsMapper::toSettings) ?: UserSettings.defaults()
    }

    suspend fun current(): UserSettings =
        profileDao.get()?.let(UserSettingsMapper::toSettings) ?: UserSettings.defaults()

    /**
     * Persists the whole settings object.
     *
     * `created_at` is preserved across edits: it records when the user profile
     * was first created, which the export and Health Connect bookkeeping rely on.
     */
    suspend fun save(settings: UserSettings, now: Long = System.currentTimeMillis()) {
        val createdAt = profileDao.get()?.createdAt?.takeIf { it > 0L } ?: now
        profileDao.upsert(
            UserSettingsMapper.toEntity(settings = settings, now = now, createdAt = createdAt),
        )
    }

    /** Writes onboarding completion and the profile in one transaction-ish step. */
    suspend fun completeOnboarding(settings: UserSettings, now: Long = System.currentTimeMillis()) {
        save(settings.copy(onboardingCompleted = true), now)
    }
}
