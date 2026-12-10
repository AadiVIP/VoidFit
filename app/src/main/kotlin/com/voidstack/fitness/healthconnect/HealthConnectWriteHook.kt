package com.voidstack.fitness.healthconnect

import com.voidstack.fitness.data.SettingsPreferences
import com.voidstack.fitness.database.dao.DiaryDao
import com.voidstack.fitness.database.dao.TrackingDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fire-and-forget Health Connect writes triggered by local edits.
 *
 * The rule this class exists to enforce: a local Room write must never wait on,
 * or fail because of, Health Connect. Every entry point launches on a private
 * scope, checks the master switch, SDK and permission cheaply, and swallows
 * anything the platform throws.
 *
 * The suspend methods are public so JVM tests can await them directly; the
 * repository-facing methods are the non-blocking wrappers.
 */
@Singleton
class HealthConnectWriteHook @Inject constructor(
    private val gateway: HealthConnectGateway,
    private val preferences: SettingsPreferences,
    private val diaryDao: DiaryDao,
    private val trackingDao: TrackingDao,
) {

    private val zone: ZoneId = ZoneId.systemDefault()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun diaryChanged(ids: List<String>) {
        if (ids.isEmpty()) return
        scope.launch { runCatching { pushDiary(ids) } }
    }

    fun diaryDeleted(ids: List<String>) {
        if (ids.isEmpty()) return
        scope.launch {
            delete(HealthConnectRecordKind.NUTRITION, ids.map { "diary_$it" })
        }
    }

    fun waterChanged(ids: List<String>) {
        if (ids.isEmpty()) return
        scope.launch { runCatching { pushWater(ids) } }
    }

    fun waterDeleted(ids: List<String>) {
        if (ids.isEmpty()) return
        scope.launch {
            delete(HealthConnectRecordKind.HYDRATION, ids.map { "water_$it" })
        }
    }

    fun weightChanged(epochDay: Long) {
        scope.launch { runCatching { pushWeight(epochDay) } }
    }

    fun weightDeleted(ids: List<String>) {
        if (ids.isEmpty()) return
        scope.launch {
            delete(HealthConnectRecordKind.WEIGHT, ids.map { "weight_$it" })
            delete(HealthConnectRecordKind.BODY_FAT, ids.map { "bodyfat_$it" })
        }
    }

    // ----------------------------------------------------------- testable

    suspend fun pushDiary(ids: List<String>) {
        val settings = settings()
        if (!settings.enabled || !settings.syncNutrition) return
        if (!ready(HealthConnectPermissions.NUTRITION_WRITE)) return
        val records = ids.mapNotNull { id ->
            diaryDao.findById(id)?.let { HealthConnectMappers.nutritionRecord(it, zone) }
        }
        if (records.isEmpty()) return
        runCatching { gateway.insertRecords(records) }
    }

    suspend fun pushWater(ids: List<String>) {
        val settings = settings()
        if (!settings.enabled || !settings.syncWater) return
        if (!ready(HealthConnectPermissions.HYDRATION_WRITE)) return
        val records = ids.mapNotNull { id ->
            trackingDao.waterById(id)?.let { HealthConnectMappers.hydrationRecord(it, zone) }
        }
        if (records.isEmpty()) return
        runCatching { gateway.insertRecords(records) }
    }

    suspend fun pushWeight(epochDay: Long) {
        val settings = settings()
        if (!settings.enabled || !settings.syncBody) return
        val log = trackingDao.weightFor(epochDay) ?: return
        val weightRecords = if (ready(HealthConnectPermissions.WEIGHT_WRITE)) {
            listOf(HealthConnectMappers.weightRecord(log, zone))
        } else {
            emptyList()
        }
        val fatRecords = if (ready(HealthConnectPermissions.BODY_FAT_WRITE)) {
            listOfNotNull(HealthConnectMappers.bodyFatRecord(log, zone))
        } else {
            emptyList()
        }
        val records = weightRecords + fatRecords
        if (records.isEmpty()) return
        runCatching { gateway.insertRecords(records) }
    }

    private suspend fun delete(kind: HealthConnectRecordKind, ids: List<String>) {
        if (ids.isEmpty()) return
        val settings = settings()
        if (!settings.enabled) return
        if (!ready(writePermission(kind))) return
        runCatching { gateway.deleteRecords(kind, ids) }
    }

    private suspend fun settings() = preferences.preferences.first().healthConnect

    private suspend fun ready(permission: String): Boolean {
        if (runCatching { gateway.sdkStatus() }.getOrNull() != HealthConnectSdkStatus.AVAILABLE) {
            return false
        }
        return runCatching { permission in gateway.grantedPermissions() }.getOrDefault(false)
    }

    private fun writePermission(kind: HealthConnectRecordKind): String = when (kind) {
        HealthConnectRecordKind.NUTRITION -> HealthConnectPermissions.NUTRITION_WRITE
        HealthConnectRecordKind.HYDRATION -> HealthConnectPermissions.HYDRATION_WRITE
        HealthConnectRecordKind.WEIGHT -> HealthConnectPermissions.WEIGHT_WRITE
        HealthConnectRecordKind.BODY_FAT -> HealthConnectPermissions.BODY_FAT_WRITE
    }
}
