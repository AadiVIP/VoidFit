package com.voidstack.fitness.domain.calc

import com.voidstack.fitness.domain.model.ActivityLevel
import com.voidstack.fitness.domain.model.BmrFormula
import com.voidstack.fitness.domain.model.Sex
import com.voidstack.fitness.domain.model.UserProfile
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Basal metabolic rate and total daily energy expenditure.
 *
 * All equations operate on kg / cm / years. Results are kcal/day, unrounded.
 */
object EnergyCalculator {

    /**
     * Mifflin-St Jeor (1990):
     *   male   : 10w + 6.25h - 5a + 5
     *   female : 10w + 6.25h - 5a - 161
     * Unspecified sex uses the midpoint of the two constants (+5 / -161 => -78).
     */
    fun mifflinStJeor(
        sex: Sex,
        weightKg: Double,
        heightCm: Double,
        ageYears: Int,
    ): Double {
        require(weightKg > 0) { "weightKg must be positive" }
        require(heightCm > 0) { "heightCm must be positive" }
        require(ageYears > 0) { "ageYears must be positive" }
        val base = 10.0 * weightKg + 6.25 * heightCm - 5.0 * ageYears
        return base + when (sex) {
            Sex.MALE -> 5.0
            Sex.FEMALE -> -161.0
            Sex.UNSPECIFIED -> -78.0
        }
    }

    /**
     * Katch-McArdle: 370 + 21.6 * LBM(kg).
     * Sex-independent, requires a valid lean body mass.
     */
    fun katchMcArdle(leanBodyMassKg: Double): Double {
        require(leanBodyMassKg > 0) { "leanBodyMassKg must be positive" }
        return 370.0 + 21.6 * leanBodyMassKg
    }

    /**
     * Schofield (FAO/WHO/UNU 1985) — the paediatric standard.
     * Sex-specific piecewise by age band.
     */
    fun schofield(
        sex: Sex,
        weightKg: Double,
        ageYears: Int,
    ): Double {
        require(weightKg > 0) { "weightKg must be positive" }
        val w = weightKg
        val male = when {
            ageYears < 3 -> 60.9 * w - 54.0
            ageYears < 10 -> 22.7 * w + 495.0
            ageYears < 18 -> 17.5 * w + 651.0
            ageYears < 30 -> 15.3 * w + 679.0
            ageYears < 60 -> 11.6 * w + 879.0
            else -> 13.5 * w + 487.0
        }
        val female = when {
            ageYears < 3 -> 61.0 * w - 51.0
            ageYears < 10 -> 22.5 * w + 499.0
            ageYears < 18 -> 12.2 * w + 746.0
            ageYears < 30 -> 14.7 * w + 496.0
            ageYears < 60 -> 8.7 * w + 829.0
            else -> 10.5 * w + 596.0
        }
        return when (sex) {
            Sex.MALE -> male
            Sex.FEMALE -> female
            Sex.UNSPECIFIED -> (male + female) / 2.0
        }
    }

    /**
     * Harris-Benedict revised (Roza & Shizgal 1984):
     *   male   : 88.362 + 13.397w + 4.799h - 5.677a
     *   female : 447.593 + 9.247w + 3.098h - 4.330a
     */
    fun harrisBenedictRevised(
        sex: Sex,
        weightKg: Double,
        heightCm: Double,
        ageYears: Int,
    ): Double {
        val male = 88.362 + 13.397 * weightKg + 4.799 * heightCm - 5.677 * ageYears
        val female = 447.593 + 9.247 * weightKg + 3.098 * heightCm - 4.330 * ageYears
        return when (sex) {
            Sex.MALE -> male
            Sex.FEMALE -> female
            Sex.UNSPECIFIED -> (male + female) / 2.0
        }
    }

    /** BMR using the profile's effective formula. */
    fun bmr(profile: UserProfile): Double = when (val formula = profile.effectiveFormula()) {
        BmrFormula.MIFFLIN_ST_JEOR -> mifflinStJeor(
            profile.sex, profile.weightKg, profile.heightCm, profile.ageYears,
        )
        BmrFormula.KATCH_MCARDLE -> katchMcArdle(
            requireNotNull(profile.leanBodyMassKg) { "Katch-McArdle requires body fat %" },
        )
        BmrFormula.SCHOFIELD -> schofield(profile.sex, profile.weightKg, profile.ageYears)
        BmrFormula.HARRIS_BENEDICT_REVISED -> harrisBenedictRevised(
            profile.sex, profile.weightKg, profile.heightCm, profile.ageYears,
        )
    }

    /** TDEE = BMR x activity multiplier. */
    fun tdee(bmrKcal: Double, activityLevel: ActivityLevel): Double =
        bmrKcal * activityLevel.multiplier

    fun tdee(profile: UserProfile): Double = tdee(bmr(profile), profile.activityLevel)

    /**
     * FAO/WHO predictive equation for resting energy expenditure, used only for
     * sanity-checking derived values in tests and the diagnostics screen.
     */
    fun faoWhoRee(sex: Sex, weightKg: Double, ageYears: Int): Double {
        val male = when {
            ageYears < 30 -> 15.057 * weightKg + 692.2
            ageYears < 60 -> 11.472 * weightKg + 873.1
            else -> 11.711 * weightKg + 587.7
        }
        val female = when {
            ageYears < 30 -> 14.818 * weightKg + 486.6
            ageYears < 60 -> 8.126 * weightKg + 845.6
            else -> 9.082 * weightKg + 658.5
        }
        return when (sex) {
            Sex.MALE -> male
            Sex.FEMALE -> female
            Sex.UNSPECIFIED -> (male + female) / 2.0
        }
    }

    /** Compares every formula for the profile — powers the onboarding explainer. */
    fun formulaComparison(profile: UserProfile): Map<BmrFormula, Double> = buildMap {
        put(
            BmrFormula.MIFFLIN_ST_JEOR,
            mifflinStJeor(profile.sex, profile.weightKg, profile.heightCm, profile.ageYears),
        )
        put(
            BmrFormula.SCHOFIELD,
            schofield(profile.sex, profile.weightKg, profile.ageYears),
        )
        put(
            BmrFormula.HARRIS_BENEDICT_REVISED,
            harrisBenedictRevised(profile.sex, profile.weightKg, profile.heightCm, profile.ageYears),
        )
        profile.leanBodyMassKg?.let { put(BmrFormula.KATCH_MCARDLE, katchMcArdle(it)) }
    }

    /** Body-fat estimate (Deurenberg 1991) when a scale cannot measure it. */
    fun estimatedBodyFatPercent(
        sex: Sex,
        bmi: Double,
        ageYears: Int,
    ): Double {
        val sexTerm = when (sex) {
            Sex.MALE -> 1.0
            Sex.FEMALE -> 0.0
            Sex.UNSPECIFIED -> 0.5
        }
        val bf = 1.20 * bmi + 0.23 * ageYears - 10.8 * sexTerm - 5.4
        return bf.coerceIn(3.0, 60.0)
    }

    /** BMI = kg / m^2. */
    fun bmi(weightKg: Double, heightCm: Double): Double {
        require(heightCm > 0) { "heightCm must be positive" }
        val m = heightCm / 100.0
        return weightKg / m.pow(2)
    }

    /** Rounded helper used by UI summaries. */
    fun bmiRounded(weightKg: Double, heightCm: Double): Int =
        bmi(weightKg, heightCm).roundToInt()
}
