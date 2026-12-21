package com.voidstack.fitness.healthconnect

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import java.time.Instant

/** Scriptable gateway: every SDK touchpoint the manager uses is observable. */
class FakeHealthConnectGateway : HealthConnectGateway {

    var status: HealthConnectSdkStatus = HealthConnectSdkStatus.AVAILABLE
    var permissions: Set<String> =
        HealthConnectPermissions.ALL_PERMISSIONS + HealthConnectPermissions.BACKGROUND_READ

    var exercises: List<ExerciseSessionRecord> = emptyList()
    var activeCalories: List<ActiveCaloriesBurnedRecord> = emptyList()
    var totalCalories: List<TotalCaloriesBurnedRecord> = emptyList()
    var steps: List<StepsRecord> = emptyList()
    var weights: List<WeightRecord> = emptyList()
    var bodyFat: List<BodyFatRecord> = emptyList()
    var heights: List<HeightRecord> = emptyList()

    /** Pages returned by [changes], in order, per group. */
    val pages: MutableMap<HealthChangeGroup, ArrayDeque<HealthChangePage>> = mutableMapOf()
    val initialTokens: MutableMap<HealthChangeGroup, String> = mutableMapOf(
        HealthChangeGroup.FITNESS to "fresh-fitness-token",
        HealthChangeGroup.BODY to "fresh-body-token",
    )

    val inserted: MutableList<Record> = mutableListOf()
    val deletions: MutableList<Pair<HealthConnectRecordKind, List<String>>> = mutableListOf()
    val changeCalls: MutableList<Pair<HealthChangeGroup, String>> = mutableListOf()
    val tokenRequests: MutableList<HealthChangeGroup> = mutableListOf()
    var readCalls = 0
        private set

    var throwOnInsert: Throwable? = null
    var throwOnRead: Throwable? = null
    var throwOnChanges: Throwable? = null

    fun enqueue(group: HealthChangeGroup, vararg page: HealthChangePage) {
        pages.getOrPut(group) { ArrayDeque() }.addAll(page)
    }

    override suspend fun sdkStatus(): HealthConnectSdkStatus = status

    override suspend fun grantedPermissions(): Set<String> = permissions

    override suspend fun insertRecords(records: List<Record>): List<String> {
        throwOnInsert?.let { throw it }
        inserted += records
        return records.mapIndexed { index, _ -> "id-$index" }
    }

    override suspend fun deleteRecords(
        kind: HealthConnectRecordKind,
        clientRecordIds: List<String>,
    ) {
        deletions += kind to clientRecordIds
    }

    override suspend fun readExercises(
        from: Instant,
        to: Instant,
    ): List<ExerciseSessionRecord> {
        readCalls++
        throwOnRead?.let { throw it }
        return exercises
    }

    override suspend fun readActiveCalories(
        from: Instant,
        to: Instant,
    ): List<ActiveCaloriesBurnedRecord> {
        readCalls++
        throwOnRead?.let { throw it }
        return activeCalories
    }

    override suspend fun readTotalCalories(
        from: Instant,
        to: Instant,
    ): List<TotalCaloriesBurnedRecord> {
        readCalls++
        throwOnRead?.let { throw it }
        return totalCalories
    }

    override suspend fun readSteps(from: Instant, to: Instant): List<StepsRecord> {
        readCalls++
        throwOnRead?.let { throw it }
        return steps
    }

    override suspend fun readWeights(from: Instant, to: Instant): List<WeightRecord> {
        readCalls++
        throwOnRead?.let { throw it }
        return weights
    }

    override suspend fun readBodyFat(from: Instant, to: Instant): List<BodyFatRecord> {
        readCalls++
        throwOnRead?.let { throw it }
        return bodyFat
    }

    override suspend fun readLatestHeight(): Double? {
        readCalls++
        throwOnRead?.let { throw it }
        return heights.maxByOrNull { it.time }?.height?.inMeters?.times(100.0)
    }

    override suspend fun readLatestBodyMetrics(): LatestBodyMetrics {
        readCalls++
        throwOnRead?.let { throw it }
        val latest = HealthConnectImportPlanner.latestWeightWithBodyFat(weights, bodyFat)
        return LatestBodyMetrics(
            weightKg = latest?.weightKg,
            bodyFatPercent = latest?.bodyFatPercent,
            heightCm = heights.maxByOrNull { it.time }?.height?.inMeters?.times(100.0),
        )
    }

    override suspend fun initialChangeToken(
        group: HealthChangeGroup,
        permissions: Set<String>,
    ): String? {
        tokenRequests += group
        return initialTokens[group]
    }

    override suspend fun changes(
        token: String,
        group: HealthChangeGroup,
    ): HealthChangePage {
        changeCalls += group to token
        throwOnChanges?.let { throw it }
        val queue = pages[group] ?: return HealthChangePage(emptyList(), token, false)
        return queue.removeFirstOrNull() ?: HealthChangePage(emptyList(), token, false)
    }
}
