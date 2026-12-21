package com.voidstack.fitness.healthconnect

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.abs

/** One external workout, ready to be written to `exercise_logs`. */
data class ImportedExercise(
    val recordId: String,
    val sourcePackage: String,
    val name: String,
    val start: Instant,
    val end: Instant,
    val caloriesKcal: Double,
)

data class ImportedSteps(
    val epochDay: Long,
    val steps: Long,
    val sourcePackage: String,
    /** Every contributing external id mapped to its own count, for deletion maths. */
    val recordSteps: Map<String, Long>,
) {
    val recordIds: List<String> get() = recordSteps.keys.toList()
}

data class ImportedWeight(
    val recordId: String,
    val sourcePackage: String,
    val epochDay: Long,
    val timestamp: Instant,
    val weightKg: Double,
    val bodyFatPercent: Double?,
)

data class ImportPlan(
    val exercises: List<ImportedExercise>,
    val steps: List<ImportedSteps>,
    val weights: List<ImportedWeight>,
    val ignoredSelf: Int,
    val ignoredOverlappingCalories: Int,
)

/**
 * Pure deduplication policy for records read from other apps.
 *
 * The rules exist because Health Connect is a shared bus: a watch may write both
 * an exercise session and the active calories for the same run, a phone and a
 * watch may both write steps for the same day, and VoidFit's own writes come back
 * on every read. Importing any of those naively double-counts.
 */
object HealthConnectImportPlanner {

    fun plan(
        exercises: List<ExerciseSessionRecord>,
        activeCalories: List<ActiveCaloriesBurnedRecord>,
        totalCalories: List<TotalCaloriesBurnedRecord>,
        steps: List<StepsRecord>,
        weights: List<WeightRecord>,
        bodyFat: List<BodyFatRecord>,
        selfPackage: String,
        zone: ZoneId = ZoneId.systemDefault(),
    ): ImportPlan {
        var ignoredSelf = 0

        fun <T : Record> external(records: List<T>): List<T> = records.filter { record ->
            val self = HealthConnectMappers.isSelfOrigin(record, selfPackage)
            if (self) ignoredSelf++
            !self
        }

        val ownSessions = external(exercises)
        val ownActive = external(activeCalories)
        val ownTotal = external(totalCalories)
        val ownSteps = external(steps)
        val ownWeights = external(weights)
        val ownBodyFat = external(bodyFat)

        // Attribute each active-calorie record to the session it overlaps most,
        // so one record can never feed two sessions at once.
        val caloriesBySession = mutableMapOf<String, Double>()
        val consumedActive = mutableSetOf<String>()
        ownActive.forEach { active ->
            val best = ownSessions
                .map { session ->
                    session to HealthConnectMappers.overlapMillis(
                        session.startTime,
                        session.endTime,
                        active.startTime,
                        active.endTime,
                    )
                }
                .filter { it.second > 0L }
                .maxByOrNull { it.second }
            if (best != null) {
                val key = externalId(best.first)
                caloriesBySession[key] =
                    (caloriesBySession[key] ?: 0.0) + active.energy.inKilocalories
                consumedActive += externalId(active)
            }
        }

        val importedExercises = ownSessions.map { session ->
            ImportedExercise(
                recordId = externalId(session),
                sourcePackage = origin(session),
                name = session.title?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "Health Connect workout",
                start = session.startTime,
                end = session.endTime,
                caloriesKcal = caloriesBySession[externalId(session)] ?: 0.0,
            )
        }.toMutableList()

        // Standalone active-calorie windows (no workout session) become generic
        // activity rows so their burn still reaches the daily budget.
        ownActive.filter { externalId(it) !in consumedActive }.forEach { active ->
            importedExercises += ImportedExercise(
                recordId = externalId(active),
                sourcePackage = origin(active),
                name = "Active calories",
                start = active.startTime,
                end = active.endTime,
                caloriesKcal = active.energy.inKilocalories,
            )
        }

        // Total calories include basal burn and usually overlap an active record
        // or a session. Import only when nothing else covers the same window.
        var ignoredOverlap = 0
        ownTotal.forEach { total ->
            val overlapsKnown = importedExercises.any { known ->
                HealthConnectMappers.overlapMillis(
                    known.start,
                    known.end,
                    total.startTime,
                    total.endTime,
                ) > 0L
            } || ownActive.any { active ->
                HealthConnectMappers.overlapMillis(
                    active.startTime,
                    active.endTime,
                    total.startTime,
                    total.endTime,
                ) > 0L
            }
            if (overlapsKnown) {
                ignoredOverlap++
            } else {
                importedExercises += ImportedExercise(
                    recordId = externalId(total),
                    sourcePackage = origin(total),
                    name = "Total calories burned",
                    start = total.startTime,
                    end = total.endTime,
                    caloriesKcal = total.energy.inKilocalories,
                )
            }
        }

        return ImportPlan(
            exercises = importedExercises.sortedBy { it.start },
            steps = planSteps(ownSteps, zone),
            weights = planWeights(ownWeights, ownBodyFat, zone),
            ignoredSelf = ignoredSelf,
            ignoredOverlappingCalories = ignoredOverlap,
        )
    }

    /**
     * Steps are the one metric the platform duplicates freely: a phone and a
     * watch often both record the same walk. Summing sources inflates the day,
     * so pick the source with the greatest daily total and ignore the rest.
     */
    private fun planSteps(records: List<StepsRecord>, zone: ZoneId): List<ImportedSteps> {
        if (records.isEmpty()) return emptyList()
        val bySourceAndDay = records.groupBy { record ->
            origin(record) to epochDay(record.startTime, record.startZoneOffset, zone)
        }
        return bySourceAndDay.entries
            .map { (key, rows) ->
                ImportedSteps(
                    epochDay = key.second,
                    steps = rows.sumOf { it.count },
                    sourcePackage = key.first,
                    recordSteps = rows.associate { externalId(it) to it.count },
                )
            }
            .groupBy { it.epochDay }
            .map { (day, candidates) ->
                candidates.maxWith(
                    compareBy<ImportedSteps> { it.steps }
                        .thenByDescending { it.sourcePackage },
                ).copy(epochDay = day)
            }
            .sortedBy { it.epochDay }
    }

    private fun planWeights(
        weights: List<WeightRecord>,
        bodyFat: List<BodyFatRecord>,
        zone: ZoneId,
    ): List<ImportedWeight> {
        if (weights.isEmpty()) return emptyList()
        return weights
            .groupBy { epochDay(it.time, it.zoneOffset, zone) }
            .map { (day, rows) ->
                val latest = rows.maxWith(
                    compareBy<WeightRecord> { it.time }
                        .thenBy { externalId(it) },
                )
                ImportedWeight(
                    recordId = externalId(latest),
                    sourcePackage = origin(latest),
                    epochDay = day,
                    timestamp = latest.time,
                    weightKg = latest.weight.inKilograms,
                    bodyFatPercent = pairedBodyFat(latest, bodyFat, zone)?.percentage?.value,
                )
            }
            .sortedBy { it.epochDay }
    }

    /**
     * Latest weight record paired with its body-fat reading, if any.
     *
     * Shares [pairedBodyFat] with the sync importer, so the onboarding auto-fill
     * applies the same-day + 12-hour pairing window the Phase 6 pull uses.
     * Returns null when there is no weight record at all.
     */
    fun latestWeightWithBodyFat(
        weights: List<WeightRecord>,
        bodyFat: List<BodyFatRecord>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): ImportedWeight? {
        if (weights.isEmpty()) return null
        val latest = weights.maxWith(
            compareBy<WeightRecord> { it.time }.thenBy { externalId(it) },
        )
        return ImportedWeight(
            recordId = externalId(latest),
            sourcePackage = origin(latest),
            epochDay = epochDay(latest.time, latest.zoneOffset, zone),
            timestamp = latest.time,
            weightKg = latest.weight.inKilograms,
            bodyFatPercent = pairedBodyFat(latest, bodyFat, zone)?.percentage?.value,
        )
    }

    /** Phase 6 pairing rule: same local day and within twelve hours. */
    private fun pairedBodyFat(
        weight: WeightRecord,
        bodyFat: List<BodyFatRecord>,
        zone: ZoneId,
    ): BodyFatRecord? {
        val day = epochDay(weight.time, weight.zoneOffset, zone)
        return bodyFat
            .filter { fat ->
                val fatDay = epochDay(fat.time, fat.zoneOffset, zone)
                fatDay == day &&
                    abs(fat.time.toEpochMilli() - weight.time.toEpochMilli()) <=
                    BODY_FAT_WINDOW_MILLIS
            }
            .maxByOrNull { it.time }
    }

    fun epochDay(time: Instant, offset: ZoneOffset?, zone: ZoneId): Long {
        val effective = offset ?: zone.rules.getOffset(time)
        return time.atOffset(effective).toLocalDate().toEpochDay()
    }

    /**
     * Health Connect's stable record id, falling back to the writer's client id
     * for records that predate id exposure.
     */
    fun externalId(record: Record): String {
        val metadata = record.metadata
        return metadata.id.ifBlank {
            metadata.clientRecordId?.takeIf { it.isNotBlank() } ?: "unknown"
        }
    }

    private fun origin(record: Record): String = record.metadata.dataOrigin.packageName

    private const val BODY_FAT_WINDOW_MILLIS = 12 * 60 * 60 * 1000L
}
