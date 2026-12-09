package com.voidstack.fitness.database.mapper

import com.voidstack.fitness.database.entity.DayGoalOverrideEntity
import com.voidstack.fitness.database.entity.MealGoalTargetEntity
import com.voidstack.fitness.database.entity.UserProfileEntity
import com.voidstack.fitness.domain.calc.DayTargets
import com.voidstack.fitness.domain.calc.ExerciseCreditMode
import com.voidstack.fitness.domain.calc.MacroMode
import com.voidstack.fitness.domain.calc.MacroSplit
import com.voidstack.fitness.domain.calc.MacroTargets
import com.voidstack.fitness.domain.calc.MealTarget
import com.voidstack.fitness.domain.model.ActivityLevel
import com.voidstack.fitness.domain.model.BmrFormula
import com.voidstack.fitness.domain.model.GoalType
import com.voidstack.fitness.domain.model.Sex
import com.voidstack.fitness.domain.model.UnitSystem
import com.voidstack.fitness.domain.model.UserProfile
import kotlinx.datetime.LocalDate

/** Theme choices exposed in Settings. Mirrors the UI theme mode. */
enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED }

/** Dashboard nutrient presets. */
enum class DashboardPreset { CALORIES_MACROS, HEART_HEALTHY, CARB_CONSCIOUS, CUSTOM }

/**
 * The complete persisted user state: who they are, what they are aiming at, and
 * how the app should present it. One row, always present after onboarding.
 */
data class UserSettings(
    val profile: UserProfile,
    val goalType: GoalType,
    val weeklyRateKg: Double,
    val targetWeightKg: Double?,
    val targetDate: LocalDate?,
    val customCalorieTarget: Int?,
    val macroMode: MacroMode,
    val macroSplit: MacroSplit,
    val proteinGrams: Double?,
    val carbsGrams: Double?,
    val fatGrams: Double?,
    val netCarbsMode: Boolean,
    val exerciseCreditMode: ExerciseCreditMode,
    val waterGoalMl: Int,
    val onboardingCompleted: Boolean,
    val themeMode: ThemeMode,
    val useDynamicColor: Boolean,
    val dashboardPreset: DashboardPreset,
    val defaultFastingProtocol: String,
) {
    companion object {
        /** Sensible first-run state: balanced macros, 2 L water, no goal change. */
        fun defaults(): UserSettings = UserSettings(
            profile = UserProfile(),
            goalType = GoalType.MAINTAIN,
            weeklyRateKg = 0.0,
            targetWeightKg = null,
            targetDate = null,
            customCalorieTarget = null,
            macroMode = MacroMode.PERCENTAGE,
            macroSplit = MacroSplit.BALANCED,
            proteinGrams = null,
            carbsGrams = null,
            fatGrams = null,
            netCarbsMode = false,
            exerciseCreditMode = ExerciseCreditMode.HALF,
            waterGoalMl = 2000,
            onboardingCompleted = false,
            themeMode = ThemeMode.SYSTEM,
            useDynamicColor = true,
            dashboardPreset = DashboardPreset.CALORIES_MACROS,
            defaultFastingProtocol = "16:8",
        )
    }
}

object UserSettingsMapper {

    fun toEntity(
        settings: UserSettings,
        now: Long = System.currentTimeMillis(),
        createdAt: Long = now,
    ): UserProfileEntity {
        val p = settings.profile
        return UserProfileEntity(
            id = UserProfileEntity.PRIMARY_ID,
            sex = p.sex.name,
            ageYears = p.ageYears,
            heightCm = p.heightCm,
            weightKg = p.weightKg,
            bodyFatPercent = p.bodyFatPercent,
            activityLevel = p.activityLevel.name,
            preferredFormula = p.preferredFormula.name,
            unitSystem = p.unitSystem.name,
            goalType = settings.goalType.name,
            weeklyRateKg = settings.weeklyRateKg,
            targetWeightKg = settings.targetWeightKg,
            targetDateEpochDay = settings.targetDate?.toEpochDays()?.toLong(),
            customCalorieTarget = settings.customCalorieTarget,
            macroMode = settings.macroMode.name,
            proteinPct = settings.macroSplit.protein * 100.0,
            carbsPct = settings.macroSplit.carbs * 100.0,
            fatPct = settings.macroSplit.fat * 100.0,
            proteinGrams = settings.proteinGrams,
            carbsGrams = settings.carbsGrams,
            fatGrams = settings.fatGrams,
            netCarbsMode = settings.netCarbsMode,
            exerciseCreditMode = settings.exerciseCreditMode.name,
            waterGoalMl = settings.waterGoalMl,
            onboardingCompleted = settings.onboardingCompleted,
            themeMode = settings.themeMode.name,
            useDynamicColor = settings.useDynamicColor,
            dashboardPreset = settings.dashboardPreset.name,
            defaultFastingProtocol = settings.defaultFastingProtocol,
            createdAt = createdAt,
            updatedAt = now,
        )
    }

    fun toSettings(entity: UserProfileEntity): UserSettings = UserSettings(
        profile = UserProfile(
            sex = enumOrElse(entity.sex, Sex.UNSPECIFIED),
            ageYears = entity.ageYears,
            heightCm = entity.heightCm,
            weightKg = entity.weightKg,
            bodyFatPercent = entity.bodyFatPercent,
            activityLevel = enumOrElse(entity.activityLevel, ActivityLevel.LIGHTLY_ACTIVE),
            preferredFormula = enumOrElse(entity.preferredFormula, BmrFormula.MIFFLIN_ST_JEOR),
            unitSystem = enumOrElse(entity.unitSystem, UnitSystem.METRIC),
        ),
        goalType = enumOrElse(entity.goalType, GoalType.MAINTAIN),
        weeklyRateKg = entity.weeklyRateKg,
        targetWeightKg = entity.targetWeightKg,
        targetDate = entity.targetDateEpochDay?.let { LocalDate.fromEpochDays(it.toInt()) },
        customCalorieTarget = entity.customCalorieTarget,
        macroMode = enumOrElse(entity.macroMode, MacroMode.PERCENTAGE),
        // Stored as percentages (0..100); renormalised so a hand-edited row that
        // sums to 99.7 still produces a usable split.
        macroSplit = normalizeStoredSplit(entity.proteinPct, entity.carbsPct, entity.fatPct),
        proteinGrams = entity.proteinGrams,
        carbsGrams = entity.carbsGrams,
        fatGrams = entity.fatGrams,
        netCarbsMode = entity.netCarbsMode,
        exerciseCreditMode = enumOrElse(entity.exerciseCreditMode, ExerciseCreditMode.HALF),
        waterGoalMl = entity.waterGoalMl,
        onboardingCompleted = entity.onboardingCompleted,
        themeMode = enumOrElse(entity.themeMode, ThemeMode.SYSTEM),
        useDynamicColor = entity.useDynamicColor,
        dashboardPreset = enumOrElse(entity.dashboardPreset, DashboardPreset.CALORIES_MACROS),
        defaultFastingProtocol = entity.defaultFastingProtocol,
    )

    /**
     * Percentages come back from storage as three independent numbers. If they do
     * not sum to 100 (older build, rounding, manual edit) we renormalise instead
     * of publishing an invalid split that would fail [MacroSplit.normalized].
     */
    private fun normalizeStoredSplit(protein: Double, carbs: Double, fat: Double): MacroSplit {
        val split = MacroSplit(protein / 100.0, carbs / 100.0, fat / 100.0)
        return if (split.sum > 0.0 && kotlin.math.abs(split.sum - 1.0) > 0.0001) {
            split.normalized()
        } else if (split.sum <= 0.0) {
            MacroSplit.BALANCED
        } else {
            split
        }
    }
}

/** A one-day target override, keyed by calendar day. */
data class DayGoalOverride(
    val id: String,
    val date: LocalDate,
    val caloriesKcal: Double?,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val note: String?,
    val createdAt: Long,
)

object DayGoalOverrideMapper {

    fun toEntity(model: DayGoalOverride): DayGoalOverrideEntity = DayGoalOverrideEntity(
        id = model.id,
        epochDay = model.date.toEpochDays().toLong(),
        caloriesKcal = model.caloriesKcal,
        proteinG = model.proteinG,
        carbsG = model.carbsG,
        fatG = model.fatG,
        note = model.note,
        createdAt = model.createdAt,
    )

    fun toModel(entity: DayGoalOverrideEntity): DayGoalOverride = DayGoalOverride(
        id = entity.id,
        date = LocalDate.fromEpochDays(entity.epochDay.toInt()),
        caloriesKcal = entity.caloriesKcal,
        proteinG = entity.proteinG,
        carbsG = entity.carbsG,
        fatG = entity.fatG,
        note = entity.note,
        createdAt = entity.createdAt,
    )
}

object MealTargetMapper {

    fun toEntity(target: MealTarget, id: String, position: Int): MealGoalTargetEntity =
        MealGoalTargetEntity(
            id = id,
            mealName = target.mealName,
            position = position,
            caloriesKcal = target.caloriesKcal,
            proteinG = target.proteinG,
            carbsG = target.carbsG,
            fatG = target.fatG,
        )

    fun toModel(entity: MealGoalTargetEntity): MealTarget = MealTarget(
        mealName = entity.mealName,
        caloriesKcal = entity.caloriesKcal,
        proteinG = entity.proteinG,
        carbsG = entity.carbsG,
        fatG = entity.fatG,
    )
}

/**
 * Applies a [DayGoalOverride] on top of computed base targets, which is how the
 * diary produces the effective [DayTargets] for one date.
 */
object DayTargetsAssembler {

    fun assemble(
        baseCalories: Double,
        baseMacros: MacroTargets,
        mealTargets: Map<String, MealTarget>,
        waterGoalMl: Int,
        netCarbsMode: Boolean,
        exerciseCreditMode: ExerciseCreditMode,
        override: DayGoalOverride?,
    ): DayTargets {
        val calories = override?.caloriesKcal ?: baseCalories
        val macros = if (override == null) {
            baseMacros
        } else {
            MacroTargets(
                proteinG = override.proteinG ?: baseMacros.proteinG,
                carbsG = override.carbsG ?: baseMacros.carbsG,
                fatG = override.fatG ?: baseMacros.fatG,
                caloriesKcal = calories,
                proteinPct = baseMacros.proteinPct,
                carbsPct = baseMacros.carbsPct,
                fatPct = baseMacros.fatPct,
            )
        }
        return DayTargets(
            caloriesKcal = calories,
            macroTargets = macros,
            mealTargets = mealTargets,
            waterGoalMl = waterGoalMl,
            netCarbsMode = netCarbsMode,
            exerciseCreditMode = exerciseCreditMode,
        )
    }
}
