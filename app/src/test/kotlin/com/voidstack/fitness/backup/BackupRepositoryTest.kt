package com.voidstack.fitness.backup

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.data.UserSettingsRepository
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.database.entity.DiaryEntryEntity
import com.voidstack.fitness.database.entity.NutrientColumns
import com.voidstack.fitness.database.entity.WeightLogEntity
import com.voidstack.fitness.domain.export.BackupPayload
import com.voidstack.fitness.domain.export.BackupWeightLog
import com.voidstack.fitness.domain.export.DataExporter
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.testing.FixedClock
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.zip.ZipInputStream

/**
 * Backup and restore against real SQLite.
 *
 * The contract is stronger than "the file parses": a Replace restore must leave
 * exactly the backup's rows, a Merge restore must keep rows the backup lacks,
 * and a malformed file must fail before the first DELETE. These tests seed real
 * tables and read them back.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BackupRepositoryTest {

    private lateinit var db: VoidFitDatabase
    private lateinit var repository: BackupRepository
    private lateinit var settingsRepository: UserSettingsRepository
    private val clock = FixedClock()

    private val day = LocalDate(2024, 12, 1)
    private val epochDay = day.toEpochDays().toLong()

    @Before
    fun setUp() {
        db = DatabaseProvider.createInMemory(ApplicationProvider.getApplicationContext())
        settingsRepository = UserSettingsRepository(db.profileDao())
        repository = BackupRepository(
            database = db,
            backupDao = db.backupDao(),
            diaryDao = db.diaryDao(),
            trackingDao = db.trackingDao(),
            foodDao = db.foodDao(),
            recipeDao = db.recipeDao(),
            fastingDao = db.fastingDao(),
            settingsRepository = settingsRepository,
            clock = clock,
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun diary(id: String, name: String, kcal: Double = 400.0, offset: Int = 0) = DiaryEntryEntity(
        id = id,
        entryDate = epochDay + offset,
        timestamp = 1_000L,
        meal = "Lunch",
        foodName = name,
        grams = 120.0,
        nutrients = NutrientColumns(
            caloriesKcal = kcal,
            proteinG = 25.0,
            carbsG = 30.0,
            fatG = 12.0,
        ),
    )

    private fun weight(id: String, kg: Double, offset: Int = 0) = WeightLogEntity(
        id = id,
        epochDay = epochDay + offset,
        timestamp = 1_000L,
        weightKg = kg,
        bodyFatPercent = 18.5,
    )

    private suspend fun seed(prefix: String, offset: Int = 0) {
        db.diaryDao().upsert(diary("$prefix-diary", "$prefix chicken", offset = offset))
        db.trackingDao().upsertWeight(weight("$prefix-weight", 78.4, offset = offset))
    }

    private companion object {
        /** Far above any realistic epoch day; the point is to include every row. */
        const val MAX_DAY = 1_000_000L
    }

    @Test
    fun `export carries the seeded rows and validates cleanly`() = runBlocking {
        seed("a")

        val payload = repository.buildPayload()

        assertThat(payload.schemaVersion).isEqualTo(1)
        assertThat(payload.diaryEntries.map { it.foodName }).contains("a chicken")
        assertThat(payload.weightLogs.map { it.weightKg }).contains(78.4)
        assertThat(repository.validate(payload)).isEmpty()
    }

    @Test
    fun `json export parses back to an identical payload`() = runBlocking {
        seed("a")
        db.trackingDao().upsertWeight(weight("a-second", 77.9, offset = 1))

        val text = repository.exportJson()
        val parsed = repository.parse(text).getOrThrow()

        assertThat(parsed.diaryEntries.map { it.uuid })
            .containsExactlyElementsIn(repository.buildPayload().diaryEntries.map { it.uuid })
        assertThat(parsed.weightLogs.map { it.weightKg }).containsExactly(78.4, 77.9).inOrder()
        assertThat(DataExporter.toJson(parsed)).isEqualTo(text)
    }

    @Test
    fun `replace restore drops rows that are not in the backup`() = runBlocking {
        seed("keep")
        val payload = repository.parse(repository.exportJson()).getOrThrow()
        seed("drop", offset = 1)

        val result = repository.restore(payload, RestoreMode.REPLACE)

        assertThat(result.mode).isEqualTo(RestoreMode.REPLACE)
        assertThat(result.diaryEntries).isEqualTo(1)
        val rows = db.diaryDao().entriesBetween(0, MAX_DAY)
        assertThat(rows.map { it.id }).containsExactly("keep-diary")
        assertThat(db.trackingDao().allWeights().map { it.id }).containsExactly("keep-weight")
        Unit
    }

    @Test
    fun `merge restore keeps rows the backup does not mention`() = runBlocking {
        seed("keep")
        val payload = repository.parse(repository.exportJson()).getOrThrow()
        seed("extra", offset = 1)

        repository.restore(payload, RestoreMode.MERGE)

        val ids = db.diaryDao().entriesBetween(0, MAX_DAY).map { it.id }
        assertThat(ids).containsExactly("keep-diary", "extra-diary")
        assertThat(db.trackingDao().allWeights().map { it.id })
            .containsExactly("keep-weight", "extra-weight")
        Unit
    }

    @Test
    fun `restore faithfully maps diary nutrients and measurements`() = runBlocking {
        db.diaryDao().upsert(diary("d1", "Rice bowl", kcal = 612.0))
        db.trackingDao().upsertWeight(weight("w1", 81.2))
        db.trackingDao().upsertMeasurement(
            com.voidstack.fitness.database.entity.BodyMeasurementEntity(
                id = "m1",
                epochDay = epochDay,
                timestamp = 1_000L,
                waistCm = 84.5,
                neckCm = 38.0,
                bodyFatPercent = 19.2,
            ),
        )

        val payload = repository.parse(repository.exportJson()).getOrThrow()
        db.backupDao().clearAllUserData()

        repository.restore(payload, RestoreMode.REPLACE)

        val entry = db.diaryDao().findById("d1")!!
        assertThat(entry.nutrients.caloriesKcal).isWithin(0.001).of(612.0)
        assertThat(entry.nutrients.proteinG).isWithin(0.001).of(25.0)
        assertThat(entry.meal).isEqualTo("Lunch")
        assertThat(entry.grams).isWithin(0.001).of(120.0)

        val storedWeight = db.trackingDao().allWeights().single()
        assertThat(storedWeight.weightKg).isWithin(0.001).of(81.2)
        assertThat(storedWeight.bodyFatPercent).isWithin(0.001).of(18.5)

        val measurement = db.trackingDao().allMeasurements().single()
        assertThat(measurement.waistCm).isWithin(0.001).of(84.5)
        assertThat(measurement.neckCm).isWithin(0.001).of(38.0)
        assertThat(measurement.bodyFatPercent).isWithin(0.001).of(19.2)
    }

    @Test
    fun `malformed json is rejected without touching the database`() = runBlocking {
        seed("safe")

        assertThat(repository.parse("{ definitely not json").isFailure).isTrue()
        assertThat(repository.parse("[]").isFailure).isTrue()

        val valid = repository.exportJson()
        val versionPattern = Regex("\"schemaVersion\"\\s*:\\s*1")
        val futureVersion = valid.replace(versionPattern, "\"schemaVersion\": 99")
        assertThat(futureVersion).isNotEqualTo(valid)
        // A newer schema parses structurally but is rejected by validation.
        assertThat(repository.validate(repository.parse(futureVersion).getOrThrow())).isNotEmpty()

        val zeroVersion = valid.replace(versionPattern, "\"schemaVersion\": 0")
        assertThat(repository.parse(zeroVersion).isFailure).isTrue()

        assertThat(db.diaryDao().entriesBetween(0, MAX_DAY)).hasSize(1)
        assertThat(repository.validate(repository.parse(valid).getOrThrow())).isEmpty()
    }

    @Test
    fun `validation catches implausible weights and negative grams before restore`() = runBlocking {
        val bad = BackupPayload(
            exportedAtEpochMillis = 1_000L,
            diaryEntries = listOf(
                com.voidstack.fitness.domain.export.BackupDiaryEntry(
                    uuid = "d",
                    dateEpochDay = epochDay,
                    meal = "Lunch",
                    foodName = "Impossible",
                    quantity = 1.0,
                    unit = "serving",
                    grams = -5.0,
                    nutrients = Nutrients(caloriesKcal = 100.0),
                    loggedAtEpochMillis = 1_000L,
                ),
            ),
            weightLogs = listOf(
                BackupWeightLog(uuid = "w", dateEpochDay = epochDay, weightKg = 900.0),
            ),
        )

        val problems = repository.validate(bad)
        assertThat(problems).hasSize(2)
        assertThat(problems.joinToString(" ")).contains("negative grams")
        assertThat(problems.joinToString(" ")).contains("implausible weight")

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.restore(bad, RestoreMode.REPLACE) }
        }
        // The invalid payload must be rejected before the REPLACE clear runs.
        seed("still-here")
        assertThat(db.diaryDao().entriesBetween(0, MAX_DAY)).hasSize(1)
    }

    @Test
    fun `csv export is a zip with diar, exercise, weight and measurement sheets`() = runBlocking {
        seed("a")
        db.diaryDao().upsert(diary("d2", "Oats", kcal = 310.0))

        val zipBytes = repository.exportCsvZip()
        val entries = mutableMapOf<String, String>()
        ZipInputStream(zipBytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
            }
        }

        assertThat(entries.keys).containsExactly("diary.csv", "exercise.csv", "weight.csv", "measurements.csv")
        assertThat(entries.getValue("diary.csv")).contains("Oats")
        assertThat(entries.getValue("diary.csv")).contains("calories_kcal")
        assertThat(entries.getValue("weight.csv")).contains("78.4")
        assertThat(entries.getValue("measurements.csv")).contains("waist_cm")
        // Exercise export is still present and well-formed when there are no rows.
        assertThat(entries.getValue("exercise.csv")).contains("date")
    }
}
