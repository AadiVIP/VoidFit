package com.voidstack.fitness.domain.calc

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.domain.model.ActivityLevel
import com.voidstack.fitness.domain.model.GoalType
import com.voidstack.fitness.domain.model.Sex
import com.voidstack.fitness.domain.model.UserProfile
import kotlinx.datetime.LocalDate
import org.junit.Test
import kotlin.math.abs

class GoalCalculatorTest {

    private val today = LocalDate(2026, 12, 8)

    private fun profile(
        sex: Sex = Sex.MALE,
        weightKg: Double = 80.0,
        heightCm: Double = 180.0,
        age: Int = 30,
        activity: ActivityLevel = ActivityLevel.MODERATELY_ACTIVE,
    ) = UserProfile(
        sex = sex, weightKg = weightKg, heightCm = heightCm,
        ageYears = age, activityLevel = activity,
    )

    @Test
    fun `maintain goal equals tdee`() {
        val p = profile()
        val plan = GoalCalculator.compute(p, GoalRequest(GoalType.MAINTAIN), today)
        val expectedTdee = EnergyCalculator.tdee(p)
        assertThat(abs(plan.targetKcal - expectedTdee)).isLessThan(0.01)
        assertThat(plan.expectedWeeklyChangeKg).isWithin(0.001).of(0.0)
        assertThat(plan.warnings).isEmpty()
    }

    @Test
    fun `lose half kg per week subtracts 550 kcal per day`() {
        val p = profile()
        val plan = GoalCalculator.compute(
            p, GoalRequest(GoalType.LOSE, WeeklyRate(-0.5)), today,
        )
        val expectedDelta = -0.5 * 7700.0 / 7.0 // -550
        assertThat(plan.dailyDelta).isWithin(1.0).of(expectedDelta)
        assertThat(plan.expectedWeeklyChangeKg).isWithin(0.01).of(-0.5)
    }

    @Test
    fun `gain quarter kg per week adds 275 kcal per day`() {
        val p = profile()
        val plan = GoalCalculator.compute(
            p, GoalRequest(GoalType.GAIN, WeeklyRate(0.25)), today,
        )
        assertThat(plan.dailyDelta).isWithin(1.0).of(0.25 * 7700.0 / 7.0)
    }

    @Test
    fun `safety floor applied when deficit too aggressive`() {
        // Small sedentary female: TDEE low, 1kg/week deficit would floor out.
        val p = profile(sex = Sex.FEMALE, weightKg = 50.0, heightCm = 155.0, age = 45,
            activity = ActivityLevel.SEDENTARY)
        val plan = GoalCalculator.compute(
            p, GoalRequest(GoalType.LOSE, WeeklyRate(-1.0)), today,
        )
        assertThat(plan.targetKcal).isAtLeast(1200.0)
        assertThat(plan.floorApplied).isTrue()
        assertThat(plan.warnings.map { it.code })
            .contains(SafetyWarning.Code.BELOW_SAFETY_FLOOR)
    }

    @Test
    fun `male floor is 1500 not 1200`() {
        val p = profile(sex = Sex.MALE, weightKg = 55.0, heightCm = 165.0, age = 60,
            activity = ActivityLevel.SEDENTARY)
        val plan = GoalCalculator.compute(
            p, GoalRequest(GoalType.LOSE, WeeklyRate(-1.0)), today,
        )
        assertThat(plan.targetKcal).isAtLeast(1500.0)
    }

    @Test
    fun `safety floor warning is critical severity`() {
        val p = profile(sex = Sex.FEMALE, weightKg = 50.0, heightCm = 155.0, age = 45,
            activity = ActivityLevel.SEDENTARY)
        val plan = GoalCalculator.compute(p, GoalRequest(GoalType.LOSE, WeeklyRate(-1.0)), today)
        val warning = plan.warnings.first { it.code == SafetyWarning.Code.BELOW_SAFETY_FLOOR }
        assertThat(warning.severity).isEqualTo(SafetyWarning.Severity.CRITICAL)
    }

    @Test
    fun `minors cannot get a loss plan`() {
        val p = profile(age = 16)
        val plan = GoalCalculator.compute(
            p, GoalRequest(GoalType.LOSE, WeeklyRate(-0.5)), today,
        )
        assertThat(plan.goalType).isEqualTo(GoalType.MAINTAIN)
        assertThat(plan.warnings.map { it.code })
            .contains(SafetyWarning.Code.MINOR_GOAL_RESTRICTED)
        // Target should be TDEE because goal was forced to maintenance.
        assertThat(abs(plan.dailyDelta)).isLessThan(0.01)
    }

    @Test
    fun `minor may still gain`() {
        val p = profile(age = 16)
        val plan = GoalCalculator.compute(p, GoalRequest(GoalType.GAIN, WeeklyRate(0.25)), today)
        assertThat(plan.goalType).isEqualTo(GoalType.GAIN)
        assertThat(plan.targetKcal).isGreaterThan(plan.tdeeKcal)
    }

    @Test
    fun `custom calories override derived target`() {
        val p = profile()
        val plan = GoalCalculator.compute(
            p, GoalRequest(customCalories = 2200), today,
        )
        assertThat(plan.targetKcal).isWithin(0.01).of(2200.0)
    }

    @Test
    fun `custom calories below floor are clamped with critical warning`() {
        val plan = GoalCalculator.compute(
            profile(sex = Sex.FEMALE), GoalRequest(customCalories = 900), today,
        )
        assertThat(plan.targetKcal).isWithin(0.01).of(1200.0)
        assertThat(plan.floorApplied).isTrue()
        assertThat(plan.warnings.first().severity).isEqualTo(SafetyWarning.Severity.CRITICAL)
    }

    @Test
    fun `target weight and date overrides preset pace`() {
        val p = profile(weightKg = 80.0)
        val plan = GoalCalculator.compute(
            p,
            GoalRequest(
                goalType = GoalType.LOSE,
                targetWeightKg = 74.0,
                targetDate = LocalDate(2027, 2, 9), // 9 weeks out
            ),
            today,
        )
        // 6 kg over ~9 weeks = 0.667 kg/week -> about -733 kcal/day
        assertThat(plan.goalType).isEqualTo(GoalType.LOSE)
        assertThat(plan.weeklyRateKg).isWithin(0.06).of(-0.667)
    }

    @Test
    fun `unrealistic deadline is capped and warned`() {
        val p = profile(weightKg = 100.0)
        val plan = GoalCalculator.compute(
            p,
            GoalRequest(
                goalType = GoalType.LOSE,
                targetWeightKg = 70.0,
                targetDate = LocalDate(2027, 1, 5), // 30 kg in 4 weeks
            ),
            today,
        )
        assertThat(plan.warnings.map { it.code })
            .contains(SafetyWarning.Code.UNREALISTIC_DEADLINE)
        // Capped at 1% BW = 1.0 kg/week
        assertThat(abs(plan.weeklyRateKg)).isAtMost(1.01)
    }

    @Test
    fun `past target date is handled without crash`() {
        val plan = GoalCalculator.compute(
            profile(),
            GoalRequest(
                goalType = GoalType.LOSE,
                targetWeightKg = 70.0,
                targetDate = LocalDate(2026, 1, 1),
            ),
            today,
        )
        assertThat(plan.targetKcal).isGreaterThan(0.0)
        assertThat(plan.warnings.map { it.code })
            .contains(SafetyWarning.Code.UNREALISTIC_DEADLINE)
    }

    @Test
    fun `aggressive pace warns`() {
        val plan = GoalCalculator.compute(
            profile(weightKg = 60.0), GoalRequest(GoalType.LOSE, WeeklyRate(-1.0)), today,
        )
        assertThat(plan.warnings.map { it.code }).contains(SafetyWarning.Code.AGGRESSIVE_RATE)
    }

    @Test
    fun `reasonable pace produces no aggressive warning`() {
        val plan = GoalCalculator.compute(
            profile(weightKg = 90.0), GoalRequest(GoalType.LOSE, WeeklyRate(-0.5)), today,
        )
        assertThat(plan.warnings.map { it.code }).doesNotContain(SafetyWarning.Code.AGGRESSIVE_RATE)
    }

    @Test
    fun `weeks to target computes correctly`() {
        val weeks = GoalCalculator.weeksToTarget(90.0, 84.0, -0.5)
        assertThat(weeks).isWithin(0.01).of(12.0)
    }

    @Test
    fun `weeks to target null for maintenance`() {
        assertThat(GoalCalculator.weeksToTarget(90.0, 84.0, 0.0)).isNull()
    }

    @Test
    fun `weeks to target null when direction is wrong`() {
        // Wanting to LOSE but rate is positive.
        assertThat(GoalCalculator.weeksToTarget(90.0, 84.0, 0.5)).isNull()
    }

    @Test
    fun `required daily delta matches energy balance`() {
        val delta = GoalCalculator.requiredDailyDelta(80.0, 76.0, 56) // 4kg / 8 weeks
        assertThat(delta).isWithin(0.5).of(-550.0)
    }

    @Test
    fun `pace label reads naturally`() {
        assertThat(GoalCalculator.paceLabel(-0.5)).isEqualTo("losing 0.50 kg/week")
        assertThat(GoalCalculator.paceLabel(0.25)).isEqualTo("gaining 0.25 kg/week")
        assertThat(GoalCalculator.paceLabel(0.0)).isEqualTo("Maintaining weight")
    }

    @Test
    fun `lose goal defaults to half kg when rate unset`() {
        val plan = GoalCalculator.compute(profile(), GoalRequest(GoalType.LOSE), today)
        assertThat(plan.weeklyRateKg).isWithin(0.01).of(-0.5)
    }

    @Test
    fun `gain goal defaults to quarter kg when rate unset`() {
        val plan = GoalCalculator.compute(profile(), GoalRequest(GoalType.GAIN), today)
        assertThat(plan.weeklyRateKg).isWithin(0.01).of(0.25)
    }

    @Test
    fun `floor never applied to maintenance`() {
        val plan = GoalCalculator.compute(profile(), GoalRequest(GoalType.MAINTAIN), today)
        assertThat(plan.floorApplied).isFalse()
    }

    @Test
    fun `projected date present for target weight goal`() {
        val plan = GoalCalculator.compute(
            profile(weightKg = 85.0),
            GoalRequest(goalType = GoalType.LOSE, weeklyRate = WeeklyRate(-0.5), targetWeightKg = 80.0),
            today,
        )
        assertThat(plan.projectedDate).isNotNull()
    }

    @Test
    fun `kcal per kg constant matches spec`() {
        assertThat(KCAL_PER_KG_FAT).isWithin(0.01).of(7700.0)
        assertThat(KCAL_PER_LB_FAT).isWithin(0.01).of(3500.0)
    }
}
