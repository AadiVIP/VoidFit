package com.voidstack.fitness.domain.calc

import com.voidstack.fitness.domain.model.ActivityLevel
import com.voidstack.fitness.domain.model.GoalType
import com.voidstack.fitness.domain.model.Sex
import com.voidstack.fitness.domain.model.UserProfile
import kotlinx.datetime.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

const val KCAL_PER_KG_FAT = 7700.0
const val KCAL_PER_LB_FAT = 3500.0
const val FEMALE_SAFETY_FLOOR_KCAL = 1200.0
const val MALE_SAFETY_FLOOR_KCAL = 1500.0

/** A weekly weight-change pace, expressed in kg per week (negative = lose). */
data class WeeklyRate(val kgPerWeek: Double) {
    val isLoss: Boolean get() = kgPerWeek < 0
    val isGain: Boolean get() = kgPerWeek > 0
    val dailyKcalDelta: Double get() = kgPerWeek * KCAL_PER_KG_FAT / 7.0

    companion object {
        val PRESETS_LOSS = listOf(
            WeeklyRate(-0.25), WeeklyRate(-0.5), WeeklyRate(-0.75), WeeklyRate(-1.0),
        )
        val PRESETS_GAIN = listOf(
            WeeklyRate(0.25), WeeklyRate(0.5), WeeklyRate(0.75), WeeklyRate(1.0),
        )
        val MAINTAIN = WeeklyRate(0.0)
    }
}

/** Non-blocking advisory raised when a computed target is unsafe or unreachable. */
data class SafetyWarning(
    val code: Code,
    val message: String,
    val severity: Severity = Severity.WARNING,
) {
    enum class Code {
        BELOW_SAFETY_FLOOR,
        BELOW_BMR,
        AGGRESSIVE_RATE,
        UNREALISTIC_DEADLINE,
        MINOR_GOAL_RESTRICTED,
        GAIN_RATE_EXCESSIVE,
    }

    enum class Severity { INFO, WARNING, CRITICAL }
}

data class GoalPlan(
    val bmrKcal: Double,
    val tdeeKcal: Double,
    val targetKcal: Double,
    val requestedTargetKcal: Double,
    val goalType: GoalType,
    val weeklyRateKg: Double,
    val expectedWeeklyChangeKg: Double,
    val projectedDate: LocalDate?,
    val weeksToGoal: Double?,
    val warnings: List<SafetyWarning>,
    val floorApplied: Boolean,
) {
    val dailyDelta: Double get() = targetKcal - tdeeKcal
    val targetKcalRounded: Int get() = targetKcal.roundToInt()
}

data class GoalRequest(
    val goalType: GoalType = GoalType.MAINTAIN,
    val weeklyRate: WeeklyRate = WeeklyRate.MAINTAIN,
    val targetWeightKg: Double? = null,
    val targetDate: LocalDate? = null,
    val customCalories: Int? = null,
)

/**
 * Deterministic calorie goal engine.
 *
 * Design rules:
 *  - Never silently produce an unsafe target: clamp to the sex-based floor and
 *    raise a warning that the UI surfaces non-blockingly.
 *  - Never silently produce an impossible target: derive the pace from the
 *    deadline, then warn when it exceeds 1% of bodyweight per week.
 *  - Minors are restricted to maintenance/gain; loss requests are converted to a
 *    maintenance target with a CRITICAL advisory.
 */
object GoalCalculator {

    fun safetyFloor(sex: Sex): Double = when (sex) {
        Sex.MALE -> MALE_SAFETY_FLOOR_KCAL
        Sex.FEMALE -> FEMALE_SAFETY_FLOOR_KCAL
        Sex.UNSPECIFIED -> FEMALE_SAFETY_FLOOR_KCAL
    }

    fun compute(
        profile: UserProfile,
        request: GoalRequest,
        today: LocalDate,
    ): GoalPlan {
        val bmr = EnergyCalculator.bmr(profile)
        val tdee = EnergyCalculator.tdee(bmr, profile.activityLevel)
        val warnings = mutableListOf<SafetyWarning>()

        // Custom calorie override short-circuits the derived math.
        request.customCalories?.let { custom ->
            val floor = safetyFloor(profile.sex)
            val clamped = custom.toDouble().coerceAtLeast(floor)
            if (clamped != custom.toDouble()) {
                warnings += SafetyWarning(
                    code = SafetyWarning.Code.BELOW_SAFETY_FLOOR,
                    message = "Custom target raised to the ${floor.toInt()} kcal safety floor.",
                    severity = SafetyWarning.Severity.CRITICAL,
                )
            }
            val type = when {
                clamped > tdee + 25 -> GoalType.GAIN
                clamped < tdee - 25 -> GoalType.LOSE
                else -> GoalType.MAINTAIN
            }
            return GoalPlan(
                bmrKcal = bmr,
                tdeeKcal = tdee,
                targetKcal = clamped,
                requestedTargetKcal = custom.toDouble(),
                goalType = type,
                weeklyRateKg = (clamped - tdee) * 7.0 / KCAL_PER_KG_FAT,
                expectedWeeklyChangeKg = (clamped - tdee) * 7.0 / KCAL_PER_KG_FAT,
                projectedDate = null,
                weeksToGoal = null,
                warnings = warnings,
                floorApplied = clamped != custom.toDouble(),
            )
        }

        var goalType = request.goalType
        var rate = request.weeklyRate

        if (profile.isMinor && goalType == GoalType.LOSE) {
            warnings += SafetyWarning(
                code = SafetyWarning.Code.MINOR_GOAL_RESTRICTED,
                message = "Weight-loss targets are not generated for under-18 profiles. " +
                    "Set to maintenance — please involve a clinician for a loss plan.",
                severity = SafetyWarning.Severity.CRITICAL,
            )
            goalType = GoalType.MAINTAIN
            rate = WeeklyRate.MAINTAIN
        }

        // Target weight + date overrides the preset pace.
        val weeksToGoal: Double? = if (
            request.targetWeightKg != null && request.targetDate != null
        ) {
            val days = request.targetDate.toEpochDays() - today.toEpochDays()
            if (days <= 0) {
                warnings += SafetyWarning(
                    code = SafetyWarning.Code.UNREALISTIC_DEADLINE,
                    message = "Target date is not in the future; using the selected weekly pace.",
                    severity = SafetyWarning.Severity.WARNING,
                )
                null
            } else {
                val deltaKg = request.targetWeightKg - profile.weightKg
                val impliedWeekly = deltaKg / (days / 7.0)
                val maxSafe = maxOf(0.25, profile.weightKg * 0.01)
                if (abs(impliedWeekly) > maxSafe) {
                    warnings += SafetyWarning(
                        code = SafetyWarning.Code.UNREALISTIC_DEADLINE,
                        message = "That deadline needs ${"%.2f".format(abs(impliedWeekly))} kg/week. " +
                            "Capped at ${"%.2f".format(maxSafe)} kg/week.",
                        severity = SafetyWarning.Severity.WARNING,
                    )
                }
                val cappedWeekly = impliedWeekly.coerceIn(-maxSafe, maxSafe)
                rate = WeeklyRate(cappedWeekly)
                goalType = when {
                    deltaKg < -0.1 -> GoalType.LOSE
                    deltaKg > 0.1 -> GoalType.GAIN
                    else -> GoalType.MAINTAIN
                }
                days / 7.0
            }
        } else null

        // Derive pace from the goal type when a caller leaves the rate unset.
        rate = when {
            goalType == GoalType.MAINTAIN -> WeeklyRate.MAINTAIN
            goalType == GoalType.LOSE && rate.kgPerWeek >= 0 -> WeeklyRate(-0.5)
            goalType == GoalType.GAIN && rate.kgPerWeek <= 0 -> WeeklyRate(0.25)
            else -> rate
        }

        val maxSafeWeekly = maxOf(0.25, profile.weightKg * 0.01)
        if (abs(rate.kgPerWeek) > maxSafeWeekly + 1e-9) {
            warnings += SafetyWarning(
                code = if (rate.isLoss) SafetyWarning.Code.AGGRESSIVE_RATE
                else SafetyWarning.Code.GAIN_RATE_EXCESSIVE,
                message = "A ${"%.2f".format(abs(rate.kgPerWeek))} kg/week pace exceeds the " +
                    "recommended ${"%.2f".format(maxSafeWeekly)} kg/week for your bodyweight.",
                severity = SafetyWarning.Severity.WARNING,
            )
        }

        val requested = tdee + rate.dailyKcalDelta
        val floor = safetyFloor(profile.sex)
        var target = requested
        var floorApplied = false

        if (goalType == GoalType.LOSE && requested < floor) {
            target = floor
            floorApplied = true
            warnings += SafetyWarning(
                code = SafetyWarning.Code.BELOW_SAFETY_FLOOR,
                message = "Target clamped to the ${floor.toInt()} kcal safety floor. " +
                    "Add activity or pick a slower pace instead of eating below it.",
                severity = SafetyWarning.Severity.CRITICAL,
            )
        } else if (goalType == GoalType.LOSE && target < bmr) {
            warnings += SafetyWarning(
                code = SafetyWarning.Code.BELOW_BMR,
                message = "Target is below your BMR (${bmr.roundToInt()} kcal). " +
                    "This is usually too aggressive for sustained adherence.",
                severity = SafetyWarning.Severity.WARNING,
            )
        }

        val expectedWeekly = (target - tdee) * 7.0 / KCAL_PER_KG_FAT
        val projected = when {
            request.targetWeightKg != null && abs(expectedWeekly) > 0.01 ->
                addWeeks(today, abs(request.targetWeightKg - profile.weightKg) / abs(expectedWeekly))
            else -> null
        }

        return GoalPlan(
            bmrKcal = bmr,
            tdeeKcal = tdee,
            targetKcal = target,
            requestedTargetKcal = requested,
            goalType = goalType,
            weeklyRateKg = rate.kgPerWeek,
            expectedWeeklyChangeKg = expectedWeekly,
            projectedDate = projected,
            weeksToGoal = weeksToGoal,
            warnings = warnings,
            floorApplied = floorApplied,
        )
    }

    /**
     * Weeks required to move from [startKg] to [targetKg] at [weeklyRateKg].
     * Returns null for maintenance or a zero-distance goal.
     */
    fun weeksToTarget(startKg: Double, targetKg: Double, weeklyRateKg: Double): Double? {
        if (abs(weeklyRateKg) < 1e-9) return null
        val delta = targetKg - startKg
        if (abs(delta) < 1e-9) return null
        val weeks = delta / weeklyRateKg
        return if (weeks < 0) null else weeks
    }

    private fun addWeeks(today: LocalDate, weeks: Double): LocalDate =
        LocalDate.fromEpochDays(today.toEpochDays() + (weeks * 7.0).roundToInt())

    /** Calorie delta needed to reach a target by a date. */
    fun requiredDailyDelta(
        startKg: Double,
        targetKg: Double,
        days: Int,
    ): Double {
        require(days > 0) { "days must be positive" }
        return (targetKg - startKg) * KCAL_PER_KG_FAT / days
    }

    /** Convenience for the dashboard's "goal pace" card. */
    fun paceLabel(weeklyRateKg: Double): String {
        val abs = abs(weeklyRateKg)
        val dir = when {
            weeklyRateKg < 0 -> "losing"
            weeklyRateKg > 0 -> "gaining"
            else -> "maintaining"
        }
        return if (weeklyRateKg == 0.0) "Maintaining weight"
        else "%s %.2f kg/week".format(dir, abs)
    }
}

/** Activity multiplier helper for the settings screen. */
fun ActivityLevel.describe(): String =
    "$label (x$multiplier)"
