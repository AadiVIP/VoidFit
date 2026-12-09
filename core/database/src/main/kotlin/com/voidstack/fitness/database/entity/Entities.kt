package com.voidstack.fitness.database.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Where a food record came from. String-backed so renames never break rows. */
object FoodSource {
    const val CORE = "CORE"
    const val USDA = "USDA"
    const val IFCT = "IFCT"
    const val OPEN_FOOD_FACTS = "OPEN_FOOD_FACTS"
    const val USER = "USER"
    const val RECIPE = "RECIPE"
    const val SAVED_MEAL = "SAVED_MEAL"
}

/**
 * One food, always expressed per 100 g so macros are directly comparable and
 * portion maths never depends on the row's serving metadata.
 *
 * [servingGrams] describes what "1 serving" weighs when a record declares one;
 * [gramsPerCount] resolves piece/slice units (e.g. 1 egg = 50 g).
 */
@Entity(
    tableName = "foods",
    indices = [
        Index(value = ["barcode"], unique = false),
        Index(value = ["name_normalized"]),
        Index(value = ["source"]),
        Index(value = ["is_user_created"]),
        Index(value = ["popularity"]),
    ],
)
data class FoodEntity(
    @PrimaryKey
    @ColumnInfo(name = "id") val id: String,

    @ColumnInfo(name = "name") val name: String,

    /** Lowercased, diacritic-stripped, punctuation-free form used for matching. */
    @ColumnInfo(name = "name_normalized") val nameNormalized: String,

    @ColumnInfo(name = "brand") val brand: String? = null,
    @ColumnInfo(name = "barcode") val barcode: String? = null,
    @ColumnInfo(name = "description") val description: String? = null,

    /** Serving weight in grams. 100.0 when the food has no declared serving. */
    @ColumnInfo(name = "serving_grams") val servingGrams: Double = 100.0,
    @ColumnInfo(name = "serving_description") val servingDescription: String = "100 g",
    /** Grams per piece/slice, when the food can be counted. */
    @ColumnInfo(name = "grams_per_count") val gramsPerCount: Double? = null,

    @Embedded(prefix = "per100_")
    val nutrients: NutrientColumns = NutrientColumns(),

    @ColumnInfo(name = "source") val source: String = FoodSource.CORE,
    @ColumnInfo(name = "is_verified") val isVerified: Boolean = false,
    @ColumnInfo(name = "is_user_created") val isUserCreated: Boolean = false,
    /** 0..100, nudged up each time the user logs this food. */
    @ColumnInfo(name = "popularity") val popularity: Int = 0,

    @ColumnInfo(name = "category") val category: String? = null,
    @ColumnInfo(name = "aisle") val aisle: String? = null,
    /** Comma-separated diet tokens, e.g. "VEGETARIAN,VEGAN". */
    @ColumnInfo(name = "diet_tags") val dietTags: String = "",
    @ColumnInfo(name = "allergens") val allergens: String = "",

    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = 0L,
    /** Remote/asset revision marker for cache invalidation. Kept as String so
     *  both ISO timestamps and integer revisions can be stored without loss. */
    @ColumnInfo(name = "remote_revision") val remoteRevision: String? = null,
)

/**
 * One authored recipe. Nutrition columns hold PER SERVING values, which is what
 * the planner and the diary consume.
 */
@Entity(
    tableName = "recipes",
    indices = [Index(value = ["name_normalized"]), Index(value = ["is_user_created"])],
)
data class RecipeEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "name_normalized") val nameNormalized: String,
    @ColumnInfo(name = "description") val description: String? = null,

    @ColumnInfo(name = "servings") val servings: Int = 1,
    @ColumnInfo(name = "raw_total_grams") val rawTotalGrams: Double = 0.0,
    @ColumnInfo(name = "cooked_yield_grams") val cookedYieldGrams: Double = 0.0,
    @ColumnInfo(name = "serving_grams") val servingGrams: Double = 0.0,

    @Embedded(prefix = "per_serving_")
    val perServing: NutrientColumns = NutrientColumns(),

    @ColumnInfo(name = "prep_minutes") val prepMinutes: Int = 0,
    @ColumnInfo(name = "diet_tags") val dietTags: String = "",
    @ColumnInfo(name = "plan_tags") val planTags: String = "",
    @ColumnInfo(name = "allergens") val allergens: String = "",
    /** Comma-separated MealSlot names this recipe is suitable for. */
    @ColumnInfo(name = "meal_slots") val mealSlots: String = "LUNCH,DINNER",
    @ColumnInfo(name = "is_user_created") val isUserCreated: Boolean = true,
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = 0L,
)

@Entity(
    tableName = "recipe_ingredients",
    indices = [Index(value = ["recipe_id"]), Index(value = ["food_id"])],
    foreignKeys = [
        androidx.room.ForeignKey(
            entity = RecipeEntity::class,
            parentColumns = ["id"],
            childColumns = ["recipe_id"],
            onDelete = androidx.room.ForeignKey.CASCADE,
        ),
    ],
)
data class RecipeIngredientEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "recipe_id") val recipeId: String,
    /** Null when the ingredient is free text not matched to a food row. */
    @ColumnInfo(name = "food_id") val foodId: String? = null,

    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "amount") val amount: Double = 0.0,
    @ColumnInfo(name = "unit") val unit: String = "g",
    @ColumnInfo(name = "grams_resolved") val gramsResolved: Double = 0.0,
    @ColumnInfo(name = "notes") val notes: String? = null,
    @ColumnInfo(name = "position") val position: Int = 0,

    @ColumnInfo(name = "is_optional") val isOptional: Boolean = false,
    @ColumnInfo(name = "aisle") val aisle: String = "Other",
)

/**
 * A reusable bundle of foods logged together ("Protein oats", "Post-gym shake").
 * [nutrients] holds the whole bundle total; [saved_meal_items] holds the parts.
 */
@Entity(
    tableName = "saved_meals",
    indices = [Index(value = ["name_normalized"])],
)
data class SavedMealEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "name_normalized") val nameNormalized: String,
    @ColumnInfo(name = "description") val description: String? = null,
    @ColumnInfo(name = "total_grams") val totalGrams: Double = 0.0,
    @ColumnInfo(name = "item_count") val itemCount: Int = 0,

    @Embedded(prefix = "total_")
    val nutrients: NutrientColumns = NutrientColumns(),

    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = 0L,
)

@Entity(
    tableName = "saved_meal_items",
    indices = [Index(value = ["saved_meal_id"]), Index(value = ["food_id"])],
    foreignKeys = [
        androidx.room.ForeignKey(
            entity = SavedMealEntity::class,
            parentColumns = ["id"],
            childColumns = ["saved_meal_id"],
            onDelete = androidx.room.ForeignKey.CASCADE,
        ),
    ],
)
data class SavedMealItemEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "saved_meal_id") val savedMealId: String,
    @ColumnInfo(name = "food_id") val foodId: String? = null,

    @ColumnInfo(name = "food_name") val foodName: String,
    @ColumnInfo(name = "quantity") val quantity: Double = 1.0,
    @ColumnInfo(name = "unit") val unit: String = "serving",
    @ColumnInfo(name = "grams") val grams: Double = 0.0,
    @ColumnInfo(name = "position") val position: Int = 0,

    /** Absolute nutrition for this item's portion, not per 100 g. */
    @Embedded val nutrients: NutrientColumns = NutrientColumns(),
)

/**
 * A single thing eaten. The nutrient columns are the ABSOLUTE values for
 * [quantity] × [unit], snapshotted at logging time: if the food row is later
 * corrected or deleted from the cache, history must not silently change.
 */
@Entity(
    tableName = "diary_entries",
    indices = [
        Index(value = ["entry_date"]),
        Index(value = ["entry_date", "meal"]),
        Index(value = ["food_id"]),
        Index(value = ["timestamp"]),
    ],
)
data class DiaryEntryEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,

    /** Epoch day (LocalDate.toEpochDays) — stable across timezones. */
    @ColumnInfo(name = "entry_date") val entryDate: Long,
    /** Epoch millis of the actual eating moment, for the diary timestamps. */
    @ColumnInfo(name = "timestamp") val timestamp: Long = 0L,

    @ColumnInfo(name = "meal") val meal: String = "Breakfast",
    @ColumnInfo(name = "meal_position") val mealPosition: Int = 0,

    @ColumnInfo(name = "food_id") val foodId: String? = null,
    @ColumnInfo(name = "food_name") val foodName: String,
    @ColumnInfo(name = "brand") val brand: String? = null,

    @ColumnInfo(name = "quantity") val quantity: Double = 1.0,
    @ColumnInfo(name = "unit") val unit: String = "serving",
    @ColumnInfo(name = "grams") val grams: Double = 0.0,
    /** Servings multiplier applied to the food's serving weight. */
    @ColumnInfo(name = "servings") val servings: Double = 1.0,

    @Embedded val nutrients: NutrientColumns = NutrientColumns(),

    /** True when the user typed raw calories/macros without a food record. */
    @ColumnInfo(name = "is_quick_add") val isQuickAdd: Boolean = false,
    @ColumnInfo(name = "source") val source: String = FoodSource.USER,
    @ColumnInfo(name = "notes") val notes: String? = null,

    /** Deterministic id for Health Connect deduplication (Phase 6). */
    @ColumnInfo(name = "client_record_id") val clientRecordId: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = 0L,
)

/**
 * The single user profile row. [id] is a fixed constant ("primary") so upsert
 * semantics are trivial and no table scan is needed to find "the" profile.
 */
@Entity(tableName = "user_profiles")
data class UserProfileEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String = PRIMARY_ID,
    @ColumnInfo(name = "sex") val sex: String = "UNSPECIFIED",
    @ColumnInfo(name = "age_years") val ageYears: Int = 30,
    @ColumnInfo(name = "height_cm") val heightCm: Double = 170.0,
    @ColumnInfo(name = "weight_kg") val weightKg: Double = 70.0,
    @ColumnInfo(name = "body_fat_percent") val bodyFatPercent: Double? = null,
    @ColumnInfo(name = "activity_level") val activityLevel: String = "LIGHTLY_ACTIVE",
    @ColumnInfo(name = "preferred_formula") val preferredFormula: String = "MIFFLIN_ST_JEOR",
    @ColumnInfo(name = "unit_system") val unitSystem: String = "METRIC",

    // --- goal configuration ---
    @ColumnInfo(name = "goal_type") val goalType: String = "MAINTAIN",
    @ColumnInfo(name = "weekly_rate_kg") val weeklyRateKg: Double = 0.0,
    @ColumnInfo(name = "target_weight_kg") val targetWeightKg: Double? = null,
    @ColumnInfo(name = "target_date_epoch_day") val targetDateEpochDay: Long? = null,
    @ColumnInfo(name = "custom_calorie_target") val customCalorieTarget: Int? = null,

    // --- macro configuration ---
    @ColumnInfo(name = "macro_mode") val macroMode: String = "PERCENTAGE",
    @ColumnInfo(name = "protein_pct") val proteinPct: Double = 30.0,
    @ColumnInfo(name = "carbs_pct") val carbsPct: Double = 40.0,
    @ColumnInfo(name = "fat_pct") val fatPct: Double = 30.0,
    @ColumnInfo(name = "protein_grams") val proteinGrams: Double? = null,
    @ColumnInfo(name = "carbs_grams") val carbsGrams: Double? = null,
    @ColumnInfo(name = "fat_grams") val fatGrams: Double? = null,
    @ColumnInfo(name = "net_carbs_mode") val netCarbsMode: Boolean = false,

    @ColumnInfo(name = "exercise_credit_mode") val exerciseCreditMode: String = "HALF",
    @ColumnInfo(name = "water_goal_ml") val waterGoalMl: Int = 2000,

    // --- preferences ---
    @ColumnInfo(name = "onboarding_completed") val onboardingCompleted: Boolean = false,
    @ColumnInfo(name = "theme_mode") val themeMode: String = "SYSTEM",
    @ColumnInfo(name = "use_dynamic_color") val useDynamicColor: Boolean = true,
    @ColumnInfo(name = "dashboard_preset") val dashboardPreset: String = "CALORIES_MACROS",
    @ColumnInfo(name = "default_fasting_protocol") val defaultFastingProtocol: String = "16:8",

    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = 0L,
) {
    companion object {
        const val PRIMARY_ID = "primary"
    }
}

/** A one-day override of the computed calorie/macro target. */
@Entity(
    tableName = "day_goal_overrides",
    indices = [Index(value = ["epoch_day"], unique = true)],
)
data class DayGoalOverrideEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    /** Epoch day; unique so a day has at most one override. */
    @ColumnInfo(name = "epoch_day") val epochDay: Long,
    @ColumnInfo(name = "calories_kcal") val caloriesKcal: Double? = null,
    @ColumnInfo(name = "protein_g") val proteinG: Double? = null,
    @ColumnInfo(name = "carbs_g") val carbsG: Double? = null,
    @ColumnInfo(name = "fat_g") val fatG: Double? = null,
    @ColumnInfo(name = "note") val note: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
)

/**
 * Per-meal target override (Premium per-meal macros). [meal_name] matches the
 * diary's meal section name, so custom meal sections work too.
 */
@Entity(
    tableName = "meal_goal_targets",
    indices = [Index(value = ["meal_name"], unique = true)],
)
data class MealGoalTargetEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "meal_name") val mealName: String,
    @ColumnInfo(name = "position") val position: Int = 0,
    @ColumnInfo(name = "calories_kcal") val caloriesKcal: Double = 0.0,
    @ColumnInfo(name = "protein_g") val proteinG: Double = 0.0,
    @ColumnInfo(name = "carbs_g") val carbsG: Double = 0.0,
    @ColumnInfo(name = "fat_g") val fatG: Double = 0.0,
)

@Entity(
    tableName = "water_logs",
    indices = [Index(value = ["epoch_day"]), Index(value = ["timestamp"])],
)
data class WaterLogEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "epoch_day") val epochDay: Long,
    @ColumnInfo(name = "timestamp") val timestamp: Long = 0L,
    @ColumnInfo(name = "amount_ml") val amountMl: Int = 0,
    @ColumnInfo(name = "client_record_id") val clientRecordId: String? = null,
)

/**
 * One exercise session. Cardio stores MET inputs, strength stores a JSON
 * breakdown of exercises and sets in [details_json].
 */
@Entity(
    tableName = "exercise_logs",
    indices = [Index(value = ["epoch_day"]), Index(value = ["timestamp"])],
)
data class ExerciseLogEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "epoch_day") val epochDay: Long,
    @ColumnInfo(name = "timestamp") val timestamp: Long = 0L,

    /** "CARDIO" or "STRENGTH". */
    @ColumnInfo(name = "type") val type: String = "CARDIO",
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "minutes") val minutes: Double = 0.0,

    /** ActivityIntensity enum name for cardio, null for strength. */
    @ColumnInfo(name = "intensity") val intensity: String? = null,
    @ColumnInfo(name = "met") val met: Double? = null,

    @ColumnInfo(name = "calories_kcal") val caloriesKcal: Double = 0.0,
    /** MET, MANUAL_OVERRIDE, STRENGTH_ESTIMATE or HEALTH_CONNECT. */
    @ColumnInfo(name = "calorie_source") val calorieSource: String = "MET",

    /** Strength sets serialized as JSON; null for cardio. */
    @ColumnInfo(name = "details_json") val detailsJson: String? = null,
    @ColumnInfo(name = "total_volume_kg") val totalVolumeKg: Double? = null,

    @ColumnInfo(name = "notes") val notes: String? = null,
    @ColumnInfo(name = "client_record_id") val clientRecordId: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
)

/** A weigh-in. The EWMA trend is derived, never stored. */
@Entity(
    tableName = "weight_logs",
    indices = [Index(value = ["epoch_day"], unique = true), Index(value = ["timestamp"])],
)
data class WeightLogEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "epoch_day") val epochDay: Long,
    @ColumnInfo(name = "timestamp") val timestamp: Long = 0L,
    @ColumnInfo(name = "weight_kg") val weightKg: Double,
    @ColumnInfo(name = "body_fat_percent") val bodyFatPercent: Double? = null,
    @ColumnInfo(name = "note") val note: String? = null,
    @ColumnInfo(name = "client_record_id") val clientRecordId: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
)

/** Tape-measurement snapshot. All fields optional: log only what was measured. */
@Entity(
    tableName = "body_measurements",
    indices = [Index(value = ["epoch_day"])],
)
data class BodyMeasurementEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "epoch_day") val epochDay: Long,
    @ColumnInfo(name = "timestamp") val timestamp: Long = 0L,
    @ColumnInfo(name = "neck_cm") val neckCm: Double? = null,
    @ColumnInfo(name = "chest_cm") val chestCm: Double? = null,
    @ColumnInfo(name = "waist_cm") val waistCm: Double? = null,
    @ColumnInfo(name = "hips_cm") val hipsCm: Double? = null,
    @ColumnInfo(name = "biceps_cm") val bicepsCm: Double? = null,
    @ColumnInfo(name = "thighs_cm") val thighsCm: Double? = null,
    @ColumnInfo(name = "calf_cm") val calfCm: Double? = null,
    @ColumnInfo(name = "body_fat_percent") val bodyFatPercent: Double? = null,
    @ColumnInfo(name = "note") val note: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
)

/**
 * A local progress photo. [filePath] is a private app-files relative path, not a
 * media-store URI, so nothing leaks to other apps or cloud backup.
 */
@Entity(
    tableName = "progress_photos",
    indices = [Index(value = ["epoch_day"]), Index(value = ["taken_at"])],
)
data class ProgressPhotoEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "epoch_day") val epochDay: Long,
    @ColumnInfo(name = "taken_at") val takenAt: Long = 0L,
    @ColumnInfo(name = "file_path") val filePath: String,
    /** "FRONT", "SIDE", "BACK" or free text. */
    @ColumnInfo(name = "pose") val pose: String = "FRONT",
    @ColumnInfo(name = "weight_kg") val weightKg: Double? = null,
    @ColumnInfo(name = "note") val note: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
)

/** An intermittent-fasting session. Mirrors FastingSession in :core:domain. */
@Entity(
    tableName = "fasting_sessions",
    indices = [Index(value = ["start_time"]), Index(value = ["end_time"])],
)
data class FastingSessionEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "protocol_id") val protocolId: String,
    @ColumnInfo(name = "protocol_name") val protocolName: String,
    @ColumnInfo(name = "fasting_hours") val fastingHours: Double,
    @ColumnInfo(name = "eating_hours") val eatingHours: Double,
    @ColumnInfo(name = "start_time") val startTime: Long,
    @ColumnInfo(name = "planned_end") val plannedEnd: Long? = null,
    @ColumnInfo(name = "end_time") val endTime: Long? = null,
    @ColumnInfo(name = "was_broken_early") val wasBrokenEarly: Boolean = false,
)

/** A generated multi-day meal plan, with its day breakdown stored as JSON. */
@Entity(tableName = "meal_plans")
data class MealPlanEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "start_epoch_day") val startEpochDay: Long,
    @ColumnInfo(name = "days") val days: Int,
    @ColumnInfo(name = "objective") val objective: Double = 0.0,
    @ColumnInfo(name = "feasibility") val feasibility: String = "PARTIAL",
    /** Serialized PlanDay list, including per-meal servings. */
    @ColumnInfo(name = "plan_json") val planJson: String,
    /** Diet filter used, for display and re-generation. */
    @ColumnInfo(name = "diet") val diet: String = "OMNIVORE",
    @ColumnInfo(name = "notes") val notes: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
)

/** One consolidated shopping-list line. */
@Entity(
    tableName = "grocery_items",
    indices = [Index(value = ["plan_id"]), Index(value = ["is_checked"])],
)
data class GroceryItemEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "plan_id") val planId: String? = null,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "name_normalized") val nameNormalized: String,
    @ColumnInfo(name = "aisle") val aisle: String = "Other",
    @ColumnInfo(name = "total_grams") val totalGrams: Double = 0.0,
    @ColumnInfo(name = "display") val display: String = "",
    @ColumnInfo(name = "is_checked") val isChecked: Boolean = false,
    @ColumnInfo(name = "is_unresolved") val isUnresolved: Boolean = false,
    @ColumnInfo(name = "source_recipes") val sourceRecipes: String = "",
    @ColumnInfo(name = "position") val position: Int = 0,
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
)

/**
 * Key/value store for sync bookkeeping: Health Connect change tokens, last
 * successful sync times, Open Food Facts cursors, asset seed versions.
 * Deliberately generic so new sync features need no migration.
 */
@Entity(tableName = "sync_metadata")
data class SyncMetadataEntity(
    @PrimaryKey @ColumnInfo(name = "key") val key: String,
    @ColumnInfo(name = "value") val value: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = 0L,
)
