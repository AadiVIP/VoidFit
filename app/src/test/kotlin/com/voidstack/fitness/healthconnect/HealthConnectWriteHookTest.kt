package com.voidstack.fitness.healthconnect

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.data.AppPreferences
import com.voidstack.fitness.data.HealthConnectSettings
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.healthconnect.HealthConnectFixtures.diaryEntry
import com.voidstack.fitness.healthconnect.HealthConnectFixtures.water
import com.voidstack.fitness.healthconnect.HealthConnectFixtures.weightLog
import com.voidstack.fitness.testing.FakeSettingsPreferences
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The non-blocking write path. Every local edit may fire a Health Connect push,
 * so these tests pin the two things that keep that safe: nothing is written
 * unless the user enabled it and granted the permission, and a missing SDK is a
 * silent no-op rather than an exception.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HealthConnectWriteHookTest {

    private lateinit var db: VoidFitDatabase
    private lateinit var gateway: FakeHealthConnectGateway
    private lateinit var preferences: FakeSettingsPreferences
    private lateinit var hook: HealthConnectWriteHook

    @Before
    fun setUp() {
        db = DatabaseProvider.createInMemory(ApplicationProvider.getApplicationContext())
        gateway = FakeHealthConnectGateway()
        preferences = FakeSettingsPreferences(
            AppPreferences(healthConnect = HealthConnectSettings(enabled = true)),
        )
        hook = HealthConnectWriteHook(
            gateway = gateway,
            preferences = preferences,
            diaryDao = db.diaryDao(),
            trackingDao = db.trackingDao(),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `diary edit pushes the mapped record`() = runTest {
        db.diaryDao().upsert(diaryEntry())

        hook.pushDiary(listOf("entry-1"))

        assertThat(gateway.inserted).hasSize(1)
        assertThat(gateway.inserted.single().metadata.clientRecordId).isEqualTo("diary_entry-1")
    }

    @Test
    fun `missing rows are skipped without an empty insert`() = runTest {
        hook.pushDiary(listOf("gone"))

        assertThat(gateway.inserted).isEmpty()
    }

    @Test
    fun `master switch off means no platform call at all`() = runTest {
        preferences.setHealthConnect(HealthConnectSettings(enabled = false))
        db.diaryDao().upsert(diaryEntry())

        hook.pushDiary(listOf("entry-1"))

        assertThat(gateway.inserted).isEmpty()
    }

    @Test
    fun `granular write switch is honoured`() = runTest {
        preferences.setHealthConnect(
            HealthConnectSettings(enabled = true, syncWater = false),
        )
        db.trackingDao().upsertWater(water())

        hook.pushWater(listOf("water-1"))

        assertThat(gateway.inserted).isEmpty()
    }

    @Test
    fun `missing write permission leaves the local write untouched`() = runTest {
        gateway.permissions = emptySet()
        db.diaryDao().upsert(diaryEntry())

        hook.pushDiary(listOf("entry-1"))

        assertThat(gateway.inserted).isEmpty()
        assertThat(db.diaryDao().findById("entry-1")).isNotNull()
    }

    @Test
    fun `sdk outage is swallowed`() = runTest {
        gateway.status = HealthConnectSdkStatus.UNAVAILABLE
        db.diaryDao().upsert(diaryEntry())

        hook.pushDiary(listOf("entry-1"))

        assertThat(gateway.inserted).isEmpty()
    }

    @Test
    fun `weigh-in pushes weight and body fat as separate records`() = runTest {
        db.trackingDao().upsertWeight(weightLog())

        hook.pushWeight(19_875L)

        val ids = gateway.inserted.mapNotNull { it.metadata.clientRecordId }
        assertThat(ids).containsExactly("weight_weight-1", "bodyfat_weight-1")
    }

    @Test
    fun `body fat without a percentage is not fabricated`() = runTest {
        db.trackingDao().upsertWeight(weightLog(bodyFatPercent = null))

        hook.pushWeight(19_875L)

        val ids = gateway.inserted.mapNotNull { it.metadata.clientRecordId }
        assertThat(ids).containsExactly("weight_weight-1")
    }

    @Test
    fun `body fat permission alone still exports body fat`() = runTest {
        gateway.permissions = setOf(HealthConnectPermissions.BODY_FAT_WRITE)
        db.trackingDao().upsertWeight(weightLog())

        hook.pushWeight(19_875L)

        val ids = gateway.inserted.mapNotNull { it.metadata.clientRecordId }
        assertThat(ids).containsExactly("bodyfat_weight-1")
    }
}
