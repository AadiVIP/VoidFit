package com.voidstack.fitness.fasting

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.domain.calc.FastingCalculator
import com.voidstack.fitness.domain.calc.FastingProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.Instant
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Fasting CRUD and the food-log guard, against real SQLite.
 *
 * The guard is the part with a UX failure mode that is easy to miss: if the
 * prompt appears after logging food during a fast, the fast must still be
 * running when the user taps "keep fasting", and must actually end when they tap
 * "end now".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FastingRepositoryTest {

    private lateinit var db: VoidFitDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var repository: FastingRepository

    private val base = Instant.parse("2025-01-06T08:00:00Z")
    private val baseMillis = base.toEpochMilliseconds()

    @Before
    fun setUp() {
        db = DatabaseProvider.createInMemory(ApplicationProvider.getApplicationContext())
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        repository = FastingRepository(db.fastingDao(), scope)
    }

    @After
    fun tearDown() = runBlocking {
        // The eager active-session collector must stop before the database
        // closes; otherwise its requery throws on the default dispatcher and
        // poisons the next test in the same JVM.
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancelAndJoin()
        db.close()
    }

    private suspend fun awaitActive() = withTimeout(5_000) {
        repository.active.filterNotNull().first()
    }

    @Test
    fun `start creates an active session with a planned end`() = runBlocking {
        val session = repository.start(FastingProtocol.DEFAULT, baseMillis)

        assertThat(session.protocol).isEqualTo(FastingProtocol.DEFAULT)
        assertThat(session.isActive).isTrue()
        assertThat(session.plannedEnd).isNotNull()
        assertThat(session.plannedEnd!!.toEpochMilliseconds() - baseMillis)
            .isEqualTo(FastingProtocol.DEFAULT.fastingMinutes * 60_000L)

        assertThat(repository.activeSession()!!.id).isEqualTo(session.id)
    }

    @Test
    fun `starting a second fast closes the abandoned one instead of orphaning it`() = runBlocking {
        val first = repository.start(FastingProtocol.PRESETS[0], baseMillis)
        val later = baseMillis + 2 * 60 * 60 * 1_000L
        val second = repository.start(FastingProtocol.PRESETS[2], later)

        val all = repository.allSessions()
        assertThat(all).hasSize(2)
        val closed = all.first { it.id == first.id }
        assertThat(closed.endTime).isNotNull()
        assertThat(closed.endTime!!.toEpochMilliseconds()).isEqualTo(later)
        assertThat(closed.wasBrokenEarly).isTrue() // two hours into a 14-hour goal

        assertThat(repository.activeSession()!!.id).isEqualTo(second.id)
    }

    @Test
    fun `complete marks the session finished and reports true`() = runBlocking {
        repository.start(FastingProtocol.PRESETS[0], baseMillis)
        // 15 hours: past the 14-hour goal, so not "broken early".
        val end = baseMillis + 15 * 60 * 60 * 1_000L

        assertThat(repository.complete(end)).isTrue()

        val session = repository.allSessions().single()
        assertThat(session.endTime).isNotNull()
        assertThat(session.endTime!!.toEpochMilliseconds()).isEqualTo(end)
        assertThat(session.wasBrokenEarly).isFalse()
        assertThat(repository.activeSession()).isNull()
        assertThat(repository.complete(end + 1_000)).isFalse()
    }

    @Test
    fun `cancel deletes without leaving history`() = runBlocking {
        repository.start(FastingProtocol.DEFAULT, baseMillis)

        assertThat(repository.cancel()).isTrue()
        assertThat(repository.cancel()).isFalse()
        assertThat(repository.allSessions()).isEmpty()
        assertThat(repository.activeSession()).isNull()
    }

    @Test
    fun `editing start moves the planned end and rejects an inverted order`() = runBlocking {
        val session = repository.start(FastingProtocol.DEFAULT, baseMillis)
        val newStart = baseMillis - 60 * 60 * 1_000L

        assertThat(repository.updateStart(session.id, newStart)).isTrue()
        val updated = repository.allSessions().single()
        assertThat(updated.startTime.toEpochMilliseconds()).isEqualTo(newStart)
        assertThat(updated.plannedEnd!!.toEpochMilliseconds())
            .isEqualTo(newStart + FastingProtocol.DEFAULT.fastingMinutes * 60_000L)

        // A start after the (future) end is nonsense and must be refused.
        val end = baseMillis + 60 * 60 * 1_000L
        assertThat(repository.updateEnd(session.id, end)).isTrue()
        assertThat(repository.updateStart(session.id, end)).isFalse()
        assertThat(repository.updateStart(session.id, end + 1_000)).isFalse()
    }

    @Test
    fun `editing end rejects an end before the start`() = runBlocking {
        val session = repository.start(FastingProtocol.DEFAULT, baseMillis)
        assertThat(repository.updateEnd(session.id, baseMillis - 1_000)).isFalse()
        assertThat(repository.updateEnd(session.id, baseMillis)).isFalse()
        assertThat(repository.updateEnd(session.id, baseMillis + 60_000)).isTrue()
    }

    @Test
    fun `food log during an active fast raises a prompt with elapsed time`() = runBlocking {
        repository.start(FastingProtocol.DEFAULT, baseMillis)
        awaitActive()

        val logTime = baseMillis + 3 * 60 * 60 * 1_000L
        repository.onFoodLogged(logTime)

        val prompt = repository.prompt.value
        assertThat(prompt).isNotNull()
        assertThat(prompt!!.protocolName).isEqualTo(FastingProtocol.DEFAULT.name)
        assertThat(prompt.elapsedMinutes).isEqualTo(180L)
        assertThat(prompt.startedAtMillis).isEqualTo(baseMillis)

        repository.dismissPrompt()
        assertThat(repository.prompt.value).isNull()
        // Dismissing must not end the fast.
        assertThat(repository.activeSession()).isNotNull()
    }

    @Test
    fun `food log with no active fast never prompts`() = runBlocking {
        repository.onFoodLogged(baseMillis)
        assertThat(repository.prompt.value).isNull()
    }

    @Test
    fun `food logged before the fast started does not prompt`() = runBlocking {
        // The active session is authoritative; a backdated diary edit must not
        // accuse the user of eating during a fast that had not begun.
        repository.start(FastingProtocol.DEFAULT, baseMillis)
        awaitActive()

        repository.onFoodLogged(baseMillis - 60_000)
        assertThat(repository.prompt.value).isNull()
    }

    @Test
    fun `completing clears a pending prompt`() = runBlocking {
        repository.start(FastingProtocol.DEFAULT, baseMillis)
        awaitActive()
        repository.onFoodLogged(baseMillis + 60_000)
        assertThat(repository.prompt.value).isNotNull()

        repository.complete(baseMillis + 90_000)
        assertThat(repository.prompt.value).isNull()
    }

    @Test
    fun `history math uses completed sessions only`() = runBlocking {
        val first = repository.start(FastingProtocol.PRESETS[0], baseMillis)
        repository.complete(baseMillis + 15 * 60 * 60 * 1_000L)

        val second = repository.start(FastingProtocol.PRESETS[1], baseMillis + 24 * 60 * 60 * 1_000L)
        repository.complete(baseMillis + 24 * 60 * 60 * 1_000L + 17 * 60 * 60 * 1_000L)

        repository.start(FastingProtocol.PRESETS[2], baseMillis + 48 * 60 * 60 * 1_000L)

        val sessions = repository.allSessions()
        assertThat(sessions).hasSize(3)
        assertThat(FastingCalculator.longestFastMinutes(sessions)).isEqualTo(17 * 60L)
        assertThat(repository.activeSession()).isNotNull()
        assertThat(repository.allSessions().map { it.id }).contains(first.id)
        assertThat(repository.allSessions().map { it.id }).contains(second.id)
    }
}
