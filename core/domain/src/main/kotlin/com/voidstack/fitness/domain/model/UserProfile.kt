package com.voidstack.fitness.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class Sex { MALE, FEMALE, UNSPECIFIED }

/** Metric used to derive BMR. */
@Serializable
enum class BmrFormula {
    /** Mifflin-St Jeor — default for adults. */
    MIFFLIN_ST_JEOR,

    /** Katch-McArdle — requires body fat %. */
    KATCH_MCARDLE,

    /** Schofield — used automatically for under-18 users. */
    SCHOFIELD,

    /** Harris-Benedict revised (1919 revision) — legacy option. */
    HARRIS_BENEDICT_REVISED,
}

@Serializable
enum class ActivityLevel(val multiplier: Double, val label: String) {
    SEDENTARY(1.2, "Sedentary"),
    LIGHTLY_ACTIVE(1.375, "Lightly active"),
    MODERATELY_ACTIVE(1.55, "Moderately active"),
    VERY_ACTIVE(1.725, "Very active"),
    EXTRA_ACTIVE(1.9, "Extra active"),
}

@Serializable
enum class GoalType { LOSE, MAINTAIN, GAIN }

@Serializable
enum class UnitSystem { METRIC, IMPERIAL }

/**
 * Static user profile. Everything the calorie engine needs, nothing more.
 * Weights in kg, heights in cm, body fat in percent.
 */
@Serializable
data class UserProfile(
    val sex: Sex = Sex.UNSPECIFIED,
    val ageYears: Int = 30,
    val heightCm: Double = 170.0,
    val weightKg: Double = 70.0,
    val bodyFatPercent: Double? = null,
    val activityLevel: ActivityLevel = ActivityLevel.LIGHTLY_ACTIVE,
    val preferredFormula: BmrFormula = BmrFormula.MIFFLIN_ST_JEOR,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
) {
    val isMinor: Boolean get() = ageYears < 18
    val leanBodyMassKg: Double?
        get() = bodyFatPercent?.let { bf ->
            if (bf <= 0.0 || bf >= 100.0) null else weightKg * (1.0 - bf / 100.0)
        }

    /** Effective formula, accounting for minor + missing body fat constraints. */
    fun effectiveFormula(): BmrFormula = when {
        isMinor -> BmrFormula.SCHOFIELD
        preferredFormula == BmrFormula.KATCH_MCARDLE && leanBodyMassKg == null ->
            BmrFormula.MIFFLIN_ST_JEOR
        else -> preferredFormula
    }
}
