package com.voidstack.fitness.domain.export

import com.voidstack.fitness.domain.model.Nutrients
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** CSV row models — kept flat so spreadsheet apps read them cleanly. */
data class DiaryCsvRow(
    val date: String,
    val meal: String,
    val foodName: String,
    val brand: String = "",
    val quantity: Double,
    val unit: String,
    val grams: Double,
    val calories: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val fiberG: Double,
    val sugarG: Double,
    val sodiumMg: Double,
    val notes: String = "",
)

data class WeightCsvRow(
    val date: String,
    val weightKg: Double,
    val bodyFatPercent: Double? = null,
    val note: String = "",
)

data class MeasurementCsvRow(
    val date: String,
    val waistCm: Double? = null,
    val neckCm: Double? = null,
    val hipsCm: Double? = null,
    val chestCm: Double? = null,
    val bicepsCm: Double? = null,
    val thighCm: Double? = null,
    val bodyFatPercent: Double? = null,
)

data class ExerciseCsvRow(
    val date: String,
    val name: String,
    val type: String,
    val minutes: Double,
    val calories: Double,
    val notes: String = "",
)

/** Full backup payload. Versioned so imports can migrate. */
@Serializable
data class BackupPayload(
    val schemaVersion: Int = 1,
    val exportedAtEpochMillis: Long,
    val appVersion: String = "",
    val profile: BackupProfile? = null,
    val goals: BackupGoals? = null,
    val diaryEntries: List<BackupDiaryEntry> = emptyList(),
    val waterLogs: List<BackupWaterLog> = emptyList(),
    val weightLogs: List<BackupWeightLog> = emptyList(),
    val measurements: List<BackupMeasurement> = emptyList(),
    val exerciseLogs: List<BackupExerciseLog> = emptyList(),
    val fastingSessions: List<BackupFastingSession> = emptyList(),
    val customFoods: List<BackupFood> = emptyList(),
    val recipes: List<BackupRecipe> = emptyList(),
    val savedMeals: List<BackupSavedMeal> = emptyList(),
    val mealPlans: List<BackupMealPlan> = emptyList(),
    val groceryItems: List<BackupGroceryItem> = emptyList(),
    val settings: Map<String, String> = emptyMap(),
)

@Serializable
data class BackupProfile(
    val sex: String = "UNSPECIFIED",
    val ageYears: Int = 30,
    val heightCm: Double = 170.0,
    val weightKg: Double = 70.0,
    val bodyFatPercent: Double? = null,
    val activityLevel: String = "LIGHTLY_ACTIVE",
    val preferredFormula: String = "MIFFLIN_ST_JEOR",
    val unitSystem: String = "METRIC",
)

@Serializable
data class BackupGoals(
    val goalType: String = "MAINTAIN",
    val weeklyRateKg: Double = 0.0,
    val targetCalories: Double = 2000.0,
    val proteinPct: Double = 30.0,
    val carbsPct: Double = 40.0,
    val fatPct: Double = 30.0,
    val waterGoalMl: Int = 2000,
    val macroMode: String = "PERCENTAGE",
    val netCarbsMode: Boolean = false,
    val exerciseCreditMode: String = "HALF",
    val dayOfWeekCalories: Map<String, Double> = emptyMap(),
    // Optional fields keep a restore faithful without breaking older files.
    val targetWeightKg: Double? = null,
    val targetDateEpochDay: Long? = null,
    val customCalorieTarget: Int? = null,
    val proteinGrams: Double? = null,
    val carbsGrams: Double? = null,
    val fatGrams: Double? = null,
)

@Serializable
data class BackupDiaryEntry(
    val uuid: String,
    val dateEpochDay: Long,
    val meal: String,
    val foodName: String,
    val brand: String? = null,
    val barcode: String? = null,
    val quantity: Double,
    val unit: String,
    val grams: Double,
    val nutrients: Nutrients,
    val loggedAtEpochMillis: Long,
    val notes: String? = null,
)

@Serializable
data class BackupWaterLog(
    val uuid: String,
    val dateEpochDay: Long,
    val millilitres: Int,
    val loggedAtEpochMillis: Long,
)

@Serializable
data class BackupWeightLog(
    val uuid: String,
    val dateEpochDay: Long,
    val weightKg: Double,
    val bodyFatPercent: Double? = null,
    val note: String? = null,
)

@Serializable
data class BackupMeasurement(
    val uuid: String,
    val dateEpochDay: Long,
    val waistCm: Double? = null,
    val neckCm: Double? = null,
    val hipsCm: Double? = null,
    val chestCm: Double? = null,
    val bicepsCm: Double? = null,
    val thighCm: Double? = null,
    val bodyFatPercent: Double? = null,
)

@Serializable
data class BackupExerciseLog(
    val uuid: String,
    val dateEpochDay: Long,
    val name: String,
    val type: String,
    val minutes: Double,
    val caloriesKcal: Double,
    val sets: Int = 0,
    val reps: Int = 0,
    val weightKg: Double = 0.0,
    val notes: String? = null,
)

@Serializable
data class BackupFastingSession(
    val uuid: String,
    val protocolId: String,
    val fastingHours: Double,
    val startEpochMillis: Long,
    val endEpochMillis: Long? = null,
)

@Serializable
data class BackupFood(
    val uuid: String,
    val name: String,
    val brand: String? = null,
    val barcode: String? = null,
    val per100g: Nutrients,
    val servingGrams: Double = 100.0,
    val servingLabel: String = "100 g",
    val category: String? = null,
    val verified: Boolean = false,
)

@Serializable
data class BackupRecipe(
    val uuid: String,
    val name: String,
    val servings: Int,
    val cookedYieldGrams: Double? = null,
    val ingredients: List<BackupRecipeIngredient> = emptyList(),
    val notes: String = "",
    val perServing: Nutrients = Nutrients.EMPTY,
    val rawTotalGrams: Double = 0.0,
    val servingGrams: Double = 0.0,
    val prepMinutes: Int = 0,
    val mealSlots: String = "LUNCH,DINNER",
)

@Serializable
data class BackupRecipeIngredient(
    val name: String,
    val amount: Double,
    val unit: String,
    val grams: Double,
    val foodUuid: String? = null,
    val caloriesPer100g: Double = 0.0,
)

@Serializable
data class BackupSavedMeal(
    val uuid: String,
    val name: String,
    val entries: List<BackupDiaryEntry> = emptyList(),
)

@Serializable
data class BackupMealPlan(
    val uuid: String,
    val name: String,
    val startEpochDay: Long,
    val endEpochDay: Long,
    val entries: List<BackupPlanEntry> = emptyList(),
    /** Raw PlanDay JSON, preserved verbatim so a restored plan keeps its meals. */
    val planJson: String = "",
    val diet: String = "OMNIVORE",
    val notes: String = "",
)

@Serializable
data class BackupPlanEntry(
    val dayEpochDay: Long,
    val slot: String,
    val recipeUuid: String? = null,
    val foodUuid: String? = null,
    val name: String,
    val servings: Double,
)

@Serializable
data class BackupGroceryItem(
    val name: String,
    val aisle: String,
    val totalGrams: Double,
    val display: String,
    val checked: Boolean = false,
)

/**
 * Deterministic CSV/JSON export. No dependency on Android types so it is fully
 * unit-testable and reusable by the share-sheet layer.
 */
object DataExporter {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    // ---------- CSV ----------

    fun diaryCsv(rows: List<DiaryCsvRow>): String {
        val header = listOf(
            "date", "meal", "food_name", "brand", "quantity", "unit", "grams",
            "calories_kcal", "protein_g", "carbs_g", "fat_g", "fiber_g", "sugar_g",
            "sodium_mg", "notes",
        )
        return buildString {
            appendLine(header.joinToString(","))
            rows.forEach { r ->
                appendLine(
                    listOf(
                        r.date, r.meal, r.foodName, r.brand, num(r.quantity), r.unit,
                        num(r.grams), num(r.calories), num(r.proteinG), num(r.carbsG),
                        num(r.fatG), num(r.fiberG), num(r.sugarG), num(r.sodiumMg), r.notes,
                    ).joinToString(",") { escapeCsv(it) },
                )
            }
        }
    }

    fun weightCsv(rows: List<WeightCsvRow>): String {
        val header = listOf("date", "weight_kg", "body_fat_pct", "note")
        return buildString {
            appendLine(header.joinToString(","))
            rows.forEach { r ->
                appendLine(
                    listOf(r.date, num(r.weightKg), r.bodyFatPercent?.let { num(it) } ?: "", r.note)
                        .joinToString(",") { escapeCsv(it) },
                )
            }
        }
    }

    fun measurementsCsv(rows: List<MeasurementCsvRow>): String {
        val header = listOf(
            "date", "waist_cm", "neck_cm", "hips_cm", "chest_cm", "biceps_cm",
            "thigh_cm", "body_fat_pct",
        )
        return buildString {
            appendLine(header.joinToString(","))
            rows.forEach { r ->
                appendLine(
                    listOf(
                        r.date, opt(r.waistCm), opt(r.neckCm), opt(r.hipsCm), opt(r.chestCm),
                        opt(r.bicepsCm), opt(r.thighCm), opt(r.bodyFatPercent),
                    ).joinToString(",") { escapeCsv(it) },
                )
            }
        }
    }

    fun exerciseCsv(rows: List<ExerciseCsvRow>): String {
        val header = listOf("date", "name", "type", "minutes", "calories_kcal", "notes")
        return buildString {
            appendLine(header.joinToString(","))
            rows.forEach { r ->
                appendLine(
                    listOf(r.date, r.name, r.type, num(r.minutes), num(r.calories), r.notes)
                        .joinToString(",") { escapeCsv(it) },
                )
            }
        }
    }

    private fun num(d: Double): String =
        if (d == d.toLong().toDouble()) d.toLong().toString()
        else "%.2f".format(d)

    private fun opt(d: Double?): String = d?.let { num(it) } ?: ""

    private fun escapeCsv(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' }) "\"${s.replace("\"", "\"\"")}\"" else s

    // ---------- JSON ----------

    fun toJson(payload: BackupPayload): String = json.encodeToString(payload)

    fun fromJson(text: String): Result<BackupPayload> = runCatching {
        val payload = json.decodeFromString<BackupPayload>(text)
        require(payload.schemaVersion >= 1) { "Unsupported backup schema version" }
        payload
    }

    /** Validates an import before it touches the database. */
    fun validateBackup(payload: BackupPayload): List<String> {
        val problems = mutableListOf<String>()
        if (payload.schemaVersion > 1) {
            problems += "Backup was written by a newer app version (schema ${payload.schemaVersion})."
        }
        payload.diaryEntries.forEach { e ->
            if (e.dateEpochDay <= 0) problems += "Diary entry ${e.uuid} has an invalid date."
            if (e.grams < 0) problems += "Diary entry ${e.uuid} has negative grams."
        }
        payload.weightLogs.forEach { w ->
            if (w.weightKg <= 0 || w.weightKg > 700) {
                problems += "Weight log ${w.uuid} has an implausible weight (${w.weightKg} kg)."
            }
        }
        return problems
    }

    /** Stable filename for a backup. */
    fun backupFilename(epochMillis: Long): String = "voidfit-backup-$epochMillis.json"
}
