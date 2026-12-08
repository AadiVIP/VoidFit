package com.voidstack.fitness.domain.calc

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.domain.model.ActivityLevel
import com.voidstack.fitness.domain.model.BmrFormula
import com.voidstack.fitness.domain.model.Sex
import com.voidstack.fitness.domain.model.UserProfile
import org.junit.Test
import kotlin.math.abs

class EnergyCalculatorTest {

    private fun assertClose(actual: Double, expected: Double, tolerance: Double = 0.01) {
        assertThat(abs(actual - expected)).isLessThan(tolerance)
    }

    @Test
    fun `mifflin male matches reference value`() {
        // 10*80 + 6.25*180 - 5*30 + 5 = 800 + 1125 - 150 + 5 = 1780
        assertClose(
            EnergyCalculator.mifflinStJeor(Sex.MALE, 80.0, 180.0, 30),
            1780.0,
        )
    }

    @Test
    fun `mifflin female matches reference value`() {
        // 10*60 + 6.25*165 - 5*28 - 161 = 600 + 1031.25 - 140 - 161 = 1330.25
        assertClose(
            EnergyCalculator.mifflinStJeor(Sex.FEMALE, 60.0, 165.0, 28),
            1330.25,
        )
    }

    @Test
    fun `mifflin unspecified is midpoint of male and female constants`() {
        val male = EnergyCalculator.mifflinStJeor(Sex.MALE, 70.0, 170.0, 40)
        val female = EnergyCalculator.mifflinStJeor(Sex.FEMALE, 70.0, 170.0, 40)
        val unspecified = EnergyCalculator.mifflinStJeor(Sex.UNSPECIFIED, 70.0, 170.0, 40)
        assertClose(unspecified, (male + female) / 2.0)
    }

    @Test
    fun `mifflin male exceeds female for identical body stats`() {
        val male = EnergyCalculator.mifflinStJeor(Sex.MALE, 70.0, 170.0, 30)
        val female = EnergyCalculator.mifflinStJeor(Sex.FEMALE, 70.0, 170.0, 30)
        assertThat(male - female).isWithin(0.01).of(166.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `mifflin rejects negative weight`() {
        EnergyCalculator.mifflinStJeor(Sex.MALE, -1.0, 180.0, 30)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `mifflin rejects zero height`() {
        EnergyCalculator.mifflinStJeor(Sex.MALE, 70.0, 0.0, 30)
    }

    @Test
    fun `katch mcardle matches reference value`() {
        // 370 + 21.6*62 = 370 + 1339.2 = 1709.2
        assertClose(EnergyCalculator.katchMcArdle(62.0), 1709.2)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `katch mcardle rejects zero lean mass`() {
        EnergyCalculator.katchMcArdle(0.0)
    }

    @Test
    fun `schofield uses adult male band for 25 year old`() {
        // 15.3*75 + 679 = 1147.5 + 679 = 1826.5
        assertClose(EnergyCalculator.schofield(Sex.MALE, 75.0, 25), 1826.5)
    }

    @Test
    fun `schofield uses adolescent band for 16 year old male`() {
        // 17.5*60 + 651 = 1050 + 651 = 1701
        assertClose(EnergyCalculator.schofield(Sex.MALE, 60.0, 16), 1701.0)
    }

    @Test
    fun `schofield uses adolescent band for 16 year old female`() {
        // 12.2*55 + 746 = 671 + 746 = 1417
        assertClose(EnergyCalculator.schofield(Sex.FEMALE, 55.0, 16), 1417.0)
    }

    @Test
    fun `schofield handles child band under 3`() {
        // male: 60.9*12 - 54 = 730.8 - 54 = 676.8
        assertClose(EnergyCalculator.schofield(Sex.MALE, 12.0, 2), 676.8)
    }

    @Test
    fun `schofield handles child band 3 to 9`() {
        // male: 22.7*20 + 495 = 454 + 495 = 949
        assertClose(EnergyCalculator.schofield(Sex.MALE, 20.0, 6), 949.0)
    }

    @Test
    fun `schofield handles older adult band 60 plus`() {
        // female: 10.5*65 + 596 = 682.5 + 596 = 1278.5
        assertClose(EnergyCalculator.schofield(Sex.FEMALE, 65.0, 70), 1278.5)
    }

    @Test
    fun `harris benedict revised male reference`() {
        // 88.362 + 13.397*70 + 4.799*175 - 5.677*30
        val expected = 88.362 + 937.79 + 839.825 - 170.31
        assertClose(EnergyCalculator.harrisBenedictRevised(Sex.MALE, 70.0, 175.0, 30), expected)
    }

    @Test
    fun `tdee applies activity multiplier`() {
        assertClose(EnergyCalculator.tdee(1700.0, ActivityLevel.SEDENTARY), 2040.0)
        assertClose(EnergyCalculator.tdee(1700.0, ActivityLevel.VERY_ACTIVE), 2932.5)
    }

    @Test
    fun `effective formula switches minors to schofield`() {
        val teen = UserProfile(sex = Sex.MALE, ageYears = 15)
        assertThat(teen.effectiveFormula()).isEqualTo(BmrFormula.SCHOFIELD)
    }

    @Test
    fun `effective formula falls back when katch selected without body fat`() {
        val profile = UserProfile(
            preferredFormula = BmrFormula.KATCH_MCARDLE,
            bodyFatPercent = null,
        )
        assertThat(profile.effectiveFormula()).isEqualTo(BmrFormula.MIFFLIN_ST_JEOR)
    }

    @Test
    fun `effective formula keeps katch when body fat present`() {
        val profile = UserProfile(
            preferredFormula = BmrFormula.KATCH_MCARDLE,
            bodyFatPercent = 18.0,
        )
        assertThat(profile.effectiveFormula()).isEqualTo(BmrFormula.KATCH_MCARDLE)
    }

    @Test
    fun `lean body mass computed from body fat percent`() {
        val profile = UserProfile(weightKg = 80.0, bodyFatPercent = 25.0)
        assertClose(profile.leanBodyMassKg!!, 60.0)
    }

    @Test
    fun `lean body mass null for invalid body fat`() {
        assertThat(UserProfile(bodyFatPercent = 0.0).leanBodyMassKg).isNull()
        assertThat(UserProfile(bodyFatPercent = 100.0).leanBodyMassKg).isNull()
        assertThat(UserProfile(bodyFatPercent = -5.0).leanBodyMassKg).isNull()
    }

    @Test
    fun `bmr uses katch when body fat available`() {
        val profile = UserProfile(
            sex = Sex.MALE, ageYears = 30, heightCm = 180.0, weightKg = 80.0,
            bodyFatPercent = 20.0, preferredFormula = BmrFormula.KATCH_MCARDLE,
        )
        // LBM = 64, BMR = 370 + 21.6*64 = 1752.4
        assertClose(EnergyCalculator.bmr(profile), 1752.4)
    }

    @Test
    fun `bmi computed correctly`() {
        assertClose(EnergyCalculator.bmi(70.0, 175.0), 22.857, 0.01)
    }

    @Test
    fun `bmi rejects zero height`() {
        runCatching { EnergyCalculator.bmi(70.0, 0.0) }
            .onSuccess { throw AssertionError("expected failure") }
    }

    @Test
    fun `deurenberg body fat estimate is plausible for average male`() {
        val bmi = EnergyCalculator.bmi(80.0, 180.0) // 24.69
        val bf = EnergyCalculator.estimatedBodyFatPercent(Sex.MALE, bmi, 35)
        // 1.20*24.69 + 0.23*35 - 10.8 - 5.4 = 29.6 + 8.05 - 16.2 = 21.45
        assertThat(bf).isWithin(0.5).of(21.45)
    }

    @Test
    fun `deurenberg female estimate exceeds male`() {
        val bmi = 24.0
        val male = EnergyCalculator.estimatedBodyFatPercent(Sex.MALE, bmi, 30)
        val female = EnergyCalculator.estimatedBodyFatPercent(Sex.FEMALE, bmi, 30)
        assertThat(female).isGreaterThan(male)
    }

    @Test
    fun `formula comparison includes all four when body fat known`() {
        val profile = UserProfile(bodyFatPercent = 15.0)
        val comparison = EnergyCalculator.formulaComparison(profile)
        assertThat(comparison.keys).containsExactly(
            BmrFormula.MIFFLIN_ST_JEOR,
            BmrFormula.SCHOFIELD,
            BmrFormula.HARRIS_BENEDICT_REVISED,
            BmrFormula.KATCH_MCARDLE,
        )
    }

    @Test
    fun `formula comparison omits katch without body fat`() {
        val comparison = EnergyCalculator.formulaComparison(UserProfile(bodyFatPercent = null))
        assertThat(comparison.keys).doesNotContain(BmrFormula.KATCH_MCARDLE)
    }
}
