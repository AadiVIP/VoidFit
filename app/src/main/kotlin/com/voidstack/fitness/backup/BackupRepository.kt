package com.voidstack.fitness.backup

import androidx.room.withTransaction
import com.voidstack.fitness.data.UserSettingsRepository
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.database.dao.BackupDao
import com.voidstack.fitness.database.dao.DiaryDao
import com.voidstack.fitness.database.dao.FastingDao
import com.voidstack.fitness.database.dao.FoodDao
import com.voidstack.fitness.database.dao.RecipeDao
import com.voidstack.fitness.database.dao.TrackingDao
import com.voidstack.fitness.database.entity.BodyMeasurementEntity
import com.voidstack.fitness.database.entity.DiaryEntryEntity
import com.voidstack.fitness.database.entity.ExerciseLogEntity
import com.voidstack.fitness.database.entity.FastingSessionEntity
import com.voidstack.fitness.database.entity.FoodEntity
import com.voidstack.fitness.database.entity.GroceryItemEntity
import com.voidstack.fitness.database.entity.MealPlanEntity
import com.voidstack.fitness.database.entity.NutrientColumns
import com.voidstack.fitness.database.entity.RecipeEntity
import com.voidstack.fitness.database.entity.RecipeIngredientEntity
import com.voidstack.fitness.database.entity.SavedMealEntity
import com.voidstack.fitness.database.entity.SavedMealItemEntity
import com.voidstack.fitness.database.entity.WaterLogEntity
import com.voidstack.fitness.database.entity.WeightLogEntity
import com.voidstack.fitness.database.mapper.FastingMapper
import com.voidstack.fitness.database.mapper.FoodMapper
import com.voidstack.fitness.database.entity.FoodSource
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.domain.calc.ExerciseCreditMode
import com.voidstack.fitness.domain.calc.FastingProtocol
import com.voidstack.fitness.domain.calc.MacroMode
import com.voidstack.fitness.domain.calc.MacroSplit
import com.voidstack.fitness.domain.export.BackupDiaryEntry
import com.voidstack.fitness.domain.export.BackupExerciseLog
import com.voidstack.fitness.domain.export.BackupFastingSession
import com.voidstack.fitness.domain.export.BackupFood
import com.voidstack.fitness.domain.export.BackupGoals
import com.voidstack.fitness.domain.export.BackupGroceryItem
import com.voidstack.fitness.domain.export.BackupMeasurement
import com.voidstack.fitness.domain.export.BackupMealPlan
import com.voidstack.fitness.domain.export.BackupPayload
import com.voidstack.fitness.domain.export.BackupProfile
import com.voidstack.fitness.domain.export.BackupRecipe
import com.voidstack.fitness.domain.export.BackupRecipeIngredient
import com.voidstack.fitness.domain.export.BackupSavedMeal
import com.voidstack.fitness.domain.export.BackupWaterLog
import com.voidstack.fitness.domain.export.BackupWeightLog
import com.voidstack.fitness.domain.export.DataExporter
import com.voidstack.fitness.domain.export.DiaryCsvRow
import com.voidstack.fitness.domain.export.ExerciseCsvRow
import com.voidstack.fitness.domain.export.MeasurementCsvRow
import com.voidstack.fitness.domain.export.WeightCsvRow
import com.voidstack.fitness.domain.model.ActivityLevel
import com.voidstack.fitness.domain.model.BmrFormula
import com.voidstack.fitness.domain.model.GoalType
import com.voidstack.fitness.domain.model.Sex
import com.voidstack.fitness.domain.model.UnitSystem
import kotlinx.datetime.LocalDate
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject

/** How an import treats data that already exists. */
enum class RestoreMode { REPLACE, MERGE }

/** Outcome summary shown after an import. */
data class RestoreResult(
    val mode: RestoreMode,
    val diaryEntries: Int,
    val weights: Int,
    val exercises: Int,
    val foods: Int,
    val recipes: Int,
    val fastingSessions: Int,
)

/**
 * Backup, restore and CSV export.
 *
 * Export reads every user-authored table and writes one versioned JSON payload.
 * Import validates the whole payload first, then applies it inside a single
 * database transaction: a disk-full or a malformed later row rolls back the
 * clear, so "Replace" can never leave an empty diary behind.
 */
class BackupRepository @Inject constructor(
    private val database: VoidFitDatabase,
    private val backupDao: BackupDao,
    private val diaryDao: DiaryDao,
    private val trackingDao: TrackingDao,
    private val foodDao: FoodDao,
    private val recipeDao: RecipeDao,
    private val fastingDao: FastingDao,
    private val settingsRepository: UserSettingsRepository,
    private val clock: com.voidstack.fitness.data.AppClock,
) {

    // ------------------------------------------------------------- export

    suspend fun buildPayload(): BackupPayload {
        val settings = settingsRepository.current()
        val recipes = recipeDao.allRecipes()
        val ingredients = recipeDao.allRecipeIngredients().groupBy { it.recipeId }
        val savedMeals = recipeDao.allSavedMeals()
        val savedItems = recipeDao.allSavedMealItems().groupBy { it.savedMealId }

        return BackupPayload(
            schemaVersion = 1,
            exportedAtEpochMillis = clock.nowMillis(),
            appVersion = "1.0",
            profile = BackupProfile(
                sex = settings.profile.sex.name,
                ageYears = settings.profile.ageYears,
                heightCm = settings.profile.heightCm,
                weightKg = settings.profile.weightKg,
                bodyFatPercent = settings.profile.bodyFatPercent,
                activityLevel = settings.profile.activityLevel.name,
                preferredFormula = settings.profile.preferredFormula.name,
                unitSystem = settings.profile.unitSystem.name,
            ),
            goals = BackupGoals(
                goalType = settings.goalType.name,
                weeklyRateKg = settings.weeklyRateKg,
                targetCalories = settings.customCalorieTarget?.toDouble() ?: 0.0,
                proteinPct = settings.macroSplit.protein * 100.0,
                carbsPct = settings.macroSplit.carbs * 100.0,
                fatPct = settings.macroSplit.fat * 100.0,
                waterGoalMl = settings.waterGoalMl,
                macroMode = settings.macroMode.name,
                netCarbsMode = settings.netCarbsMode,
                exerciseCreditMode = settings.exerciseCreditMode.name,
                targetWeightKg = settings.targetWeightKg,
                targetDateEpochDay = settings.targetDate?.toEpochDays()?.toLong(),
                customCalorieTarget = settings.customCalorieTarget,
                proteinGrams = settings.proteinGrams,
                carbsGrams = settings.carbsGrams,
                fatGrams = settings.fatGrams,
            ),
            diaryEntries = diaryDao.entriesBetween(0, MAX_DAY).map(::toBackupDiary),
            waterLogs = trackingDao.allWaterLogs().map { entity ->
                BackupWaterLog(
                    uuid = entity.id,
                    dateEpochDay = entity.epochDay,
                    millilitres = entity.amountMl,
                    loggedAtEpochMillis = entity.timestamp,
                )
            },
            weightLogs = trackingDao.allWeights().map { entity ->
                BackupWeightLog(
                    uuid = entity.id,
                    dateEpochDay = entity.epochDay,
                    weightKg = entity.weightKg,
                    bodyFatPercent = entity.bodyFatPercent,
                    note = entity.note,
                )
            },
            measurements = trackingDao.allMeasurements().map { entity ->
                BackupMeasurement(
                    uuid = entity.id,
                    dateEpochDay = entity.epochDay,
                    waistCm = entity.waistCm,
                    neckCm = entity.neckCm,
                    hipsCm = entity.hipsCm,
                    chestCm = entity.chestCm,
                    bicepsCm = entity.bicepsCm,
                    thighCm = entity.thighsCm,
                    bodyFatPercent = entity.bodyFatPercent,
                )
            },
            exerciseLogs = trackingDao.allExerciseLogs().map { entity ->
                BackupExerciseLog(
                    uuid = entity.id,
                    dateEpochDay = entity.epochDay,
                    name = entity.name,
                    type = entity.type,
                    minutes = entity.minutes,
                    caloriesKcal = entity.caloriesKcal,
                    notes = entity.notes,
                )
            },
            fastingSessions = fastingDao.allSessions().map { entity ->
                BackupFastingSession(
                    uuid = entity.id,
                    protocolId = entity.protocolId,
                    fastingHours = entity.fastingHours,
                    startEpochMillis = entity.startTime,
                    endEpochMillis = entity.endTime,
                )
            },
            customFoods = foodDao.allUserFoods().map { entity ->
                BackupFood(
                    uuid = entity.id,
                    name = entity.name,
                    brand = entity.brand,
                    barcode = entity.barcode,
                    per100g = entity.nutrients.toDomain(),
                    servingGrams = entity.servingGrams,
                    servingLabel = entity.servingDescription,
                    category = entity.category,
                    verified = entity.isVerified,
                )
            },
            recipes = recipes.map { recipe ->
                BackupRecipe(
                    uuid = recipe.id,
                    name = recipe.name,
                    servings = recipe.servings,
                    cookedYieldGrams = recipe.cookedYieldGrams,
                    ingredients = ingredients[recipe.id].orEmpty().map { ingredient ->
                        BackupRecipeIngredient(
                            name = ingredient.name,
                            amount = ingredient.amount,
                            unit = ingredient.unit,
                            grams = ingredient.gramsResolved,
                            foodUuid = ingredient.foodId,
                        )
                    },
                    notes = recipe.description.orEmpty(),
                    perServing = recipe.perServing.toDomain(),
                    rawTotalGrams = recipe.rawTotalGrams,
                    servingGrams = recipe.servingGrams,
                    prepMinutes = recipe.prepMinutes,
                    mealSlots = recipe.mealSlots,
                )
            },
            savedMeals = savedMeals.map { meal ->
                BackupSavedMeal(
                    uuid = meal.id,
                    name = meal.name,
                    entries = savedItems[meal.id].orEmpty().map { item ->
                        BackupDiaryEntry(
                            uuid = item.id,
                            dateEpochDay = 0,
                            meal = "",
                            foodName = item.foodName,
                            quantity = item.quantity,
                            unit = item.unit,
                            grams = item.grams,
                            nutrients = item.nutrients.toDomain(),
                            loggedAtEpochMillis = meal.createdAt,
                        )
                    },
                )
            },
            mealPlans = recipeDao.allPlans().map { plan ->
                BackupMealPlan(
                    uuid = plan.id,
                    name = plan.name,
                    startEpochDay = plan.startEpochDay,
                    endEpochDay = plan.startEpochDay + plan.days - 1,
                    planJson = plan.planJson,
                    diet = plan.diet,
                    notes = plan.notes,
                )
            },
            groceryItems = recipeDao.allGroceryItems().map { item ->
                BackupGroceryItem(
                    name = item.name,
                    aisle = item.aisle,
                    totalGrams = item.totalGrams,
                    display = item.display,
                    checked = item.isChecked,
                )
            },
        )
    }

    suspend fun exportJson(): String = DataExporter.toJson(buildPayload())

    /**
     * Twelve CSV files in one ZIP.
     *
     * SAF hands back one document at a time; making the user pick four
     * destinations for one export is hostile. A zip keeps the CSVs individually
     * openable while needing a single dialog.
     */
    suspend fun exportCsvZip(): ByteArray {
        val payload = buildPayload()
        val diary = payload.diaryEntries.map { entry ->
            val date = LocalDate.fromEpochDays(entry.dateEpochDay.toInt()).toString()
            DiaryCsvRow(
                date = date,
                meal = entry.meal,
                foodName = entry.foodName,
                brand = entry.brand.orEmpty(),
                quantity = entry.quantity,
                unit = entry.unit,
                grams = entry.grams,
                calories = entry.nutrients.caloriesKcal,
                proteinG = entry.nutrients.proteinG,
                carbsG = entry.nutrients.carbsG,
                fatG = entry.nutrients.fatG,
                fiberG = entry.nutrients.fiberG,
                sugarG = entry.nutrients.sugarG,
                sodiumMg = entry.nutrients.sodiumMg,
                notes = entry.notes.orEmpty(),
            )
        }
        val weights = payload.weightLogs.map { log ->
            WeightCsvRow(
                date = LocalDate.fromEpochDays(log.dateEpochDay.toInt()).toString(),
                weightKg = log.weightKg,
                bodyFatPercent = log.bodyFatPercent,
                note = log.note.orEmpty(),
            )
        }
        val measurements = payload.measurements.map { m ->
            MeasurementCsvRow(
                date = LocalDate.fromEpochDays(m.dateEpochDay.toInt()).toString(),
                waistCm = m.waistCm,
                neckCm = m.neckCm,
                hipsCm = m.hipsCm,
                chestCm = m.chestCm,
                bicepsCm = m.bicepsCm,
                thighCm = m.thighCm,
                bodyFatPercent = m.bodyFatPercent,
            )
        }
        val exercises = payload.exerciseLogs.map { e ->
            ExerciseCsvRow(
                date = LocalDate.fromEpochDays(e.dateEpochDay.toInt()).toString(),
                name = e.name,
                type = e.type,
                minutes = e.minutes,
                calories = e.caloriesKcal,
                notes = e.notes.orEmpty(),
            )
        }

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("diary.csv", DataExporter.diaryCsv(diary))
            put("exercise.csv", DataExporter.exerciseCsv(exercises))
            put("weight.csv", DataExporter.weightCsv(weights))
            put("measurements.csv", DataExporter.measurementsCsv(measurements))
        }
        return out.toByteArray()
    }

    // ------------------------------------------------------------- import

    fun parse(text: String): Result<BackupPayload> = DataExporter.fromJson(text)

    fun validate(payload: BackupPayload): List<String> = DataExporter.validateBackup(payload)

    suspend fun restore(payload: BackupPayload, mode: RestoreMode): RestoreResult {
        val problems = validate(payload)
        require(problems.isEmpty()) { problems.first() }

        var counts = RestoreResult(mode, 0, 0, 0, 0, 0, 0)
        database.withTransaction {
            if (mode == RestoreMode.REPLACE) backupDao.clearAllUserData()

            applyProfile(payload)
            payload.customFoods.forEach { foodDao.upsert(it.toEntity()) }
            restoreRecipes(payload.recipes)
            restoreSavedMeals(payload.savedMeals)
            restoreDiary(payload.diaryEntries)
            restoreWater(payload.waterLogs)
            restoreWeights(payload.weightLogs)
            restoreMeasurements(payload.measurements)
            restoreExercise(payload.exerciseLogs)
            restoreFasting(payload.fastingSessions)
            restorePlans(payload.mealPlans)
            restoreGrocery(payload.groceryItems)

            counts = RestoreResult(
                mode = mode,
                diaryEntries = payload.diaryEntries.size,
                weights = payload.weightLogs.size,
                exercises = payload.exerciseLogs.size,
                foods = payload.customFoods.size,
                recipes = payload.recipes.size,
                fastingSessions = payload.fastingSessions.size,
            )
        }
        return counts
    }

    private suspend fun applyProfile(payload: BackupPayload) {
        val current = settingsRepository.current()
        val profile = payload.profile
        val goals = payload.goals
        val updated = if (profile == null && goals == null) {
            current.copy(onboardingCompleted = true)
        } else {
            current.copy(
                profile = current.profile.copy(
                    sex = profile?.sex?.let { enumOr(it, Sex.UNSPECIFIED) } ?: current.profile.sex,
                    ageYears = profile?.ageYears ?: current.profile.ageYears,
                    heightCm = profile?.heightCm ?: current.profile.heightCm,
                    weightKg = profile?.weightKg ?: current.profile.weightKg,
                    bodyFatPercent = profile?.bodyFatPercent ?: current.profile.bodyFatPercent,
                    activityLevel = profile?.activityLevel?.let {
                        enumOr(it, ActivityLevel.LIGHTLY_ACTIVE)
                    } ?: current.profile.activityLevel,
                    preferredFormula = profile?.preferredFormula?.let {
                        enumOr(it, BmrFormula.MIFFLIN_ST_JEOR)
                    } ?: current.profile.preferredFormula,
                    unitSystem = profile?.unitSystem?.let {
                        enumOr(it, UnitSystem.METRIC)
                    } ?: current.profile.unitSystem,
                ),
                goalType = goals?.goalType?.let { enumOr(it, GoalType.MAINTAIN) } ?: current.goalType,
                weeklyRateKg = goals?.weeklyRateKg ?: current.weeklyRateKg,
                targetWeightKg = goals?.targetWeightKg ?: current.targetWeightKg,
                targetDate = goals?.targetDateEpochDay?.let { LocalDate.fromEpochDays(it.toInt()) }
                    ?: current.targetDate,
                customCalorieTarget = goals?.customCalorieTarget ?: current.customCalorieTarget,
                macroMode = goals?.macroMode?.let { enumOr(it, MacroMode.PERCENTAGE) }
                    ?: current.macroMode,
                macroSplit = goals?.let {
                    MacroSplit(
                        protein = (it.proteinPct / 100.0).coerceIn(0.0, 1.0),
                        carbs = (it.carbsPct / 100.0).coerceIn(0.0, 1.0),
                        fat = (it.fatPct / 100.0).coerceIn(0.0, 1.0),
                    )
                } ?: current.macroSplit,
                proteinGrams = goals?.proteinGrams ?: current.proteinGrams,
                carbsGrams = goals?.carbsGrams ?: current.carbsGrams,
                fatGrams = goals?.fatGrams ?: current.fatGrams,
                netCarbsMode = goals?.netCarbsMode ?: current.netCarbsMode,
                exerciseCreditMode = goals?.exerciseCreditMode?.let {
                    enumOr(it, ExerciseCreditMode.HALF)
                } ?: current.exerciseCreditMode,
                waterGoalMl = goals?.waterGoalMl ?: current.waterGoalMl,
                onboardingCompleted = true,
            )
        }
        settingsRepository.save(updated, clock.nowMillis())
    }

    private suspend fun restoreRecipes(recipes: List<BackupRecipe>) {
        val ingredients = mutableListOf<RecipeIngredientEntity>()
        recipes.forEach { recipe ->
            recipeDao.upsertRecipe(
                RecipeEntity(
                    id = recipe.uuid,
                    name = recipe.name,
                    nameNormalized = FoodMapper.normalizeName(recipe.name),
                    description = recipe.notes.takeIf { it.isNotBlank() },
                    servings = recipe.servings.coerceAtLeast(1),
                    rawTotalGrams = recipe.rawTotalGrams,
                    cookedYieldGrams = recipe.cookedYieldGrams ?: 0.0,
                    servingGrams = recipe.servingGrams,
                    perServing = NutrientColumns.from(recipe.perServing),
                    prepMinutes = recipe.prepMinutes,
                    mealSlots = recipe.mealSlots,
                    isUserCreated = true,
                    createdAt = clock.nowMillis(),
                    updatedAt = clock.nowMillis(),
                ),
            )
            recipe.ingredients.forEachIndexed { index, ingredient ->
                ingredients += RecipeIngredientEntity(
                    id = "${recipe.uuid}_ing_$index",
                    recipeId = recipe.uuid,
                    foodId = ingredient.foodUuid,
                    name = ingredient.name,
                    amount = ingredient.amount,
                    unit = ingredient.unit,
                    gramsResolved = ingredient.grams,
                    position = index,
                )
            }
        }
        if (ingredients.isNotEmpty()) recipeDao.upsertIngredients(ingredients)
    }

    private suspend fun restoreSavedMeals(meals: List<BackupSavedMeal>) {
        val items = mutableListOf<SavedMealItemEntity>()
        meals.forEach { meal ->
            val total = meal.entries.fold(com.voidstack.fitness.domain.model.Nutrients.EMPTY) {
                    acc, entry -> acc + entry.nutrients
            }
            recipeDao.upsertSavedMeal(
                SavedMealEntity(
                    id = meal.uuid,
                    name = meal.name,
                    nameNormalized = FoodMapper.normalizeName(meal.name),
                    totalGrams = meal.entries.sumOf { it.grams },
                    itemCount = meal.entries.size,
                    nutrients = NutrientColumns.from(total),
                    createdAt = clock.nowMillis(),
                    updatedAt = clock.nowMillis(),
                ),
            )
            meal.entries.forEachIndexed { index, entry ->
                items += SavedMealItemEntity(
                    id = entry.uuid,
                    savedMealId = meal.uuid,
                    foodName = entry.foodName,
                    quantity = entry.quantity,
                    unit = entry.unit,
                    grams = entry.grams,
                    position = index,
                    nutrients = NutrientColumns.from(entry.nutrients),
                )
            }
        }
        if (items.isNotEmpty()) recipeDao.upsertSavedMealItems(items)
    }

    private suspend fun restoreDiary(entries: List<BackupDiaryEntry>) {
        if (entries.isEmpty()) return
        diaryDao.upsertAll(entries.map { entry ->
            DiaryEntryEntity(
                id = entry.uuid,
                entryDate = entry.dateEpochDay,
                timestamp = entry.loggedAtEpochMillis,
                meal = entry.meal.ifBlank { "Snacks" },
                mealPosition = DEFAULT_MEALS.indexOf(entry.meal).let { if (it < 0) 99 else it },
                foodId = null,
                foodName = entry.foodName,
                brand = entry.brand,
                quantity = entry.quantity,
                unit = entry.unit,
                grams = entry.grams,
                servings = entry.quantity,
                nutrients = NutrientColumns.from(entry.nutrients),
                source = FoodSource.USER,
                notes = entry.notes,
                createdAt = entry.loggedAtEpochMillis,
                updatedAt = entry.loggedAtEpochMillis,
            )
        })
    }

    private suspend fun restoreWater(logs: List<BackupWaterLog>) {
        logs.forEach { log ->
            trackingDao.upsertWater(
                WaterLogEntity(
                    id = log.uuid,
                    epochDay = log.dateEpochDay,
                    timestamp = log.loggedAtEpochMillis,
                    amountMl = log.millilitres,
                ),
            )
        }
    }

    private suspend fun restoreWeights(logs: List<BackupWeightLog>) {
        logs.forEach { log ->
            trackingDao.upsertWeight(
                WeightLogEntity(
                    id = log.uuid,
                    epochDay = log.dateEpochDay,
                    timestamp = log.dateEpochDay * 86_400_000L,
                    weightKg = log.weightKg,
                    bodyFatPercent = log.bodyFatPercent,
                    note = log.note,
                    createdAt = clock.nowMillis(),
                ),
            )
        }
    }

    private suspend fun restoreMeasurements(rows: List<BackupMeasurement>) {
        rows.forEach { m ->
            trackingDao.upsertMeasurement(
                BodyMeasurementEntity(
                    id = m.uuid,
                    epochDay = m.dateEpochDay,
                    timestamp = m.dateEpochDay * 86_400_000L,
                    neckCm = m.neckCm,
                    chestCm = m.chestCm,
                    waistCm = m.waistCm,
                    hipsCm = m.hipsCm,
                    bicepsCm = m.bicepsCm,
                    thighsCm = m.thighCm,
                    bodyFatPercent = m.bodyFatPercent,
                ),
            )
        }
    }

    private suspend fun restoreExercise(rows: List<BackupExerciseLog>) {
        rows.forEach { e ->
            trackingDao.upsertExercise(
                ExerciseLogEntity(
                    id = e.uuid,
                    epochDay = e.dateEpochDay,
                    timestamp = e.dateEpochDay * 86_400_000L,
                    type = e.type,
                    name = e.name,
                    minutes = e.minutes,
                    caloriesKcal = e.caloriesKcal,
                    intensity = null,
                    met = null,
                    calorieSource = "IMPORT",
                    notes = e.notes,
                    createdAt = clock.nowMillis(),
                ),
            )
        }
    }

    private suspend fun restoreFasting(rows: List<BackupFastingSession>) {
        rows.forEach { f ->
            val protocol = FastingProtocol(
                id = f.protocolId,
                name = f.protocolId,
                fastingHours = f.fastingHours,
                eatingHours = (24.0 - f.fastingHours).coerceAtLeast(0.0),
            )
            fastingDao.upsert(
                FastingMapper.toEntity(
                    com.voidstack.fitness.domain.calc.FastingSession(
                        id = f.uuid,
                        protocol = protocol,
                        startTime = kotlinx.datetime.Instant.fromEpochMilliseconds(f.startEpochMillis),
                        endTime = f.endEpochMillis?.let {
                            kotlinx.datetime.Instant.fromEpochMilliseconds(it)
                        },
                    ),
                ),
            )
        }
    }

    private suspend fun restorePlans(plans: List<BackupMealPlan>) {
        plans.forEach { plan ->
            recipeDao.upsertPlan(
                MealPlanEntity(
                    id = plan.uuid,
                    name = plan.name,
                    startEpochDay = plan.startEpochDay,
                    days = (plan.endEpochDay - plan.startEpochDay + 1).toInt().coerceAtLeast(1),
                    planJson = plan.planJson,
                    diet = plan.diet,
                    notes = plan.notes,
                    createdAt = clock.nowMillis(),
                ),
            )
        }
    }

    private suspend fun restoreGrocery(items: List<BackupGroceryItem>) {
        if (items.isEmpty()) return
        recipeDao.upsertGroceryItems(
            items.mapIndexed { index, item ->
                GroceryItemEntity(
                    id = "import_$index",
                    planId = null,
                    name = item.name,
                    nameNormalized = FoodMapper.normalizeName(item.name),
                    aisle = item.aisle,
                    totalGrams = item.totalGrams,
                    display = item.display,
                    isChecked = item.checked,
                    position = index,
                    createdAt = clock.nowMillis(),
                )
            },
        )
    }

    private fun toBackupDiary(entity: DiaryEntryEntity): BackupDiaryEntry = BackupDiaryEntry(
        uuid = entity.id,
        dateEpochDay = entity.entryDate,
        meal = entity.meal,
        foodName = entity.foodName,
        brand = entity.brand,
        quantity = entity.quantity,
        unit = entity.unit,
        grams = entity.grams,
        nutrients = entity.nutrients.toDomain(),
        loggedAtEpochMillis = entity.timestamp,
        notes = entity.notes,
    )

    private fun BackupFood.toEntity(): FoodEntity = FoodEntity(
        id = uuid,
        name = name,
        nameNormalized = FoodMapper.normalizeName(name),
        brand = brand,
        barcode = barcode,
        servingGrams = servingGrams,
        servingDescription = servingLabel,
        nutrients = NutrientColumns.from(per100g),
        source = FoodSource.USER,
        isVerified = verified,
        isUserCreated = true,
        category = category,
        createdAt = clock.nowMillis(),
        updatedAt = clock.nowMillis(),
    )

    private inline fun <reified T : Enum<T>> enumOr(value: String, fallback: T): T =
        runCatching { enumValueOf<T>(value) }.getOrDefault(fallback)

    companion object {
        /** Every epoch day Room can plausibly hold; used only for unbounded reads. */
        const val MAX_DAY = 100_000L
        private val DEFAULT_MEALS = listOf("Breakfast", "Lunch", "Dinner", "Snacks")
    }
}
