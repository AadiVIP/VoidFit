package com.voidstack.fitness.database.mapper

import com.voidstack.fitness.database.entity.FastingSessionEntity
import com.voidstack.fitness.domain.calc.FastingProtocol
import com.voidstack.fitness.domain.calc.FastingSession
import kotlinx.datetime.Instant

/**
 * Fasting sessions store their protocol inline (id, name, fasting/eating hours)
 * rather than by reference. A user can edit or delete a custom preset later;
 * history must still show the protocol that was actually followed that night.
 */
object FastingMapper {

    fun toEntity(model: FastingSession): FastingSessionEntity = FastingSessionEntity(
        id = model.id,
        protocolId = model.protocol.id,
        protocolName = model.protocol.name,
        fastingHours = model.protocol.fastingHours,
        eatingHours = model.protocol.eatingHours,
        startTime = model.startTime.toEpochMilliseconds(),
        plannedEnd = model.plannedEnd?.toEpochMilliseconds(),
        endTime = model.endTime?.toEpochMilliseconds(),
        wasBrokenEarly = model.wasBrokenEarly,
    )

    fun toModel(entity: FastingSessionEntity): FastingSession = FastingSession(
        id = entity.id,
        protocol = FastingProtocol(
            id = entity.protocolId,
            name = entity.protocolName,
            fastingHours = entity.fastingHours,
            eatingHours = entity.eatingHours,
        ),
        startTime = Instant.fromEpochMilliseconds(entity.startTime),
        endTime = entity.endTime?.let { Instant.fromEpochMilliseconds(it) },
        plannedEnd = entity.plannedEnd?.let { Instant.fromEpochMilliseconds(it) },
        wasBrokenEarly = entity.wasBrokenEarly,
    )
}
