package com.voidstack.fitness.fasting

import com.voidstack.fitness.data.Ids
import com.voidstack.fitness.database.dao.FastingDao
import com.voidstack.fitness.database.mapper.FastingMapper
import com.voidstack.fitness.diary.FoodLogListener
import com.voidstack.fitness.domain.calc.FastingCalculator
import com.voidstack.fitness.domain.calc.FastingProtocol
import com.voidstack.fitness.domain.calc.FastingSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.Instant

/** The in-app confirmation offered after logging food during a fast. */
data class ActiveFastPrompt(
    val sessionId: String,
    val protocolName: String,
    val elapsedMinutes: Long,
    val startedAtMillis: Long,
)

/**
 * Fasting sessions and the food-log guard.
 *
 * [active] is eagerly collected on an app-level scope so a log action can assert
 * synchronously whether a fast is running. That matters: popping a confirmation
 * after the coroutine that wrote the diary row has returned is exactly when the
 * user still expects the app to notice.
 */
class FastingRepository(
    private val fastingDao: FastingDao,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : FoodLogListener {

    val active: StateFlow<FastingSession?> =
        fastingDao.observeActiveSession()
            .map { it?.let(FastingMapper::toModel) }
            .stateIn(scope, SharingStarted.Eagerly, null)

    val history: Flow<List<FastingSession>> =
        fastingDao.observeRecentSessions(500)
            .map { rows -> rows.map(FastingMapper::toModel) }

    private val _prompt = MutableStateFlow<ActiveFastPrompt?>(null)
    val prompt: StateFlow<ActiveFastPrompt?> = _prompt.asStateFlow()

    suspend fun activeSession(): FastingSession? =
        fastingDao.activeSession()?.let(FastingMapper::toModel)

    suspend fun start(
        protocol: FastingProtocol,
        nowMillis: Long,
    ): FastingSession {
        val now = Instant.fromEpochMilliseconds(nowMillis)
        // One open session at a time: an abandoned timer must not make the next
        // start silently fail on the reader that picks "the latest open row".
        fastingDao.activeSession()?.let { old ->
            val closed = FastingMapper.toModel(old)
            fastingDao.upsert(
                FastingMapper.toEntity(FastingCalculator.finish(closed, now)),
            )
        }
        val session = FastingCalculator.start(protocol, now, Ids.newId())
        fastingDao.upsert(FastingMapper.toEntity(session))
        return session
    }

    /** Marks the active fast complete at [nowMillis]. Returns false with no active fast. */
    suspend fun complete(nowMillis: Long): Boolean {
        val entity = fastingDao.activeSession() ?: return false
        val finished = FastingCalculator.finish(
            FastingMapper.toModel(entity),
            Instant.fromEpochMilliseconds(nowMillis),
        )
        fastingDao.upsert(FastingMapper.toEntity(finished))
        _prompt.value = null
        return true
    }

    /** Discards the active session without recording it in history. */
    suspend fun cancel(): Boolean {
        val entity = fastingDao.activeSession() ?: return false
        fastingDao.delete(entity.id)
        _prompt.value = null
        return true
    }

    suspend fun updateStart(sessionId: String, startMillis: Long): Boolean {
        val entity = fastingDao.findById(sessionId) ?: return false
        val model = FastingMapper.toModel(entity)
        val end = model.endTime?.toEpochMilliseconds()
        if (end != null && startMillis >= end) return false
        val updated = model.copy(
            startTime = Instant.fromEpochMilliseconds(startMillis),
            plannedEnd = Instant.fromEpochMilliseconds(
                startMillis + model.protocol.fastingMinutes * 60_000L,
            ),
        )
        fastingDao.upsert(FastingMapper.toEntity(updated))
        return true
    }

    suspend fun updateEnd(sessionId: String, endMillis: Long): Boolean {
        val entity = fastingDao.findById(sessionId) ?: return false
        val model = FastingMapper.toModel(entity)
        if (endMillis <= model.startTime.toEpochMilliseconds()) return false
        val updated = model.copy(endTime = Instant.fromEpochMilliseconds(endMillis))
        fastingDao.upsert(FastingMapper.toEntity(updated))
        return true
    }

    suspend fun deleteHistory(sessionId: String) = fastingDao.delete(sessionId)

    suspend fun allSessions(): List<FastingSession> =
        fastingDao.allSessions().map(FastingMapper::toModel)

    /**
     * Called after every successful food log. Shows the guard only when the log
     * belongs to the currently open fast.
     */
    override fun onFoodLogged(nowMillis: Long) {
        val session = active.value ?: return
        if (!FastingCalculator.shouldWarnOnFoodLog(
                session,
                Instant.fromEpochMilliseconds(nowMillis),
            )
        ) {
            return
        }
        val state = FastingCalculator.currentState(
            session,
            Instant.fromEpochMilliseconds(nowMillis),
        )
        _prompt.value = ActiveFastPrompt(
            sessionId = session.id,
            protocolName = session.protocol.name,
            elapsedMinutes = state.elapsedMinutes,
            startedAtMillis = session.startTime.toEpochMilliseconds(),
        )
    }

    fun dismissPrompt() {
        _prompt.value = null
    }
}
