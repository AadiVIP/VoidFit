package com.voidstack.fitness.domain.calc

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.domain.model.Nutrients
import org.junit.Test
import kotlin.math.abs

class NutrientsAndExerciseTest {

    private fun assertClose(a: Double, b: Double, t: Double = 0.01) =
        assertThat(abs(a - b)).isLessThan(t)

    // ---------- Nutrients ----------

    @Test
    fun `net carbs subtracts fiber and sugar alcohol`() {
        val n = Nutrients(carbsG = 50.0, fiberG = 10.0, sugarAlcoholG = 5.0)
        assertClose(n.netCarbsG, 35.0)
    }

    @Test
    fun `net carbs never negative`() {
        val n = Nutrients(carbsG = 5.0, fiberG = 20.0)
        assertClose(n.netCarbsG, 0.0)
    }

    @Test
    fun `macro energy uses 4 4 9 7`() {
        val n = Nutrients(proteinG = 10.0, carbsG = 20.0, fatG = 5.0, alcoholG = 2.0)
        // 40 + 80 + 45 + 14 = 179
        assertClose(n.macroEnergyKcal, 179.0)
    }

    @Test
    fun `energy drift computed`() {
        // protein 10*4=40, carbs 20*4=80, fat 5*9=45 -> macro energy 165
        // declared 200 -> drift +35
        val n = Nutrients(caloriesKcal = 200.0, proteinG = 10.0, carbsG = 20.0, fatG = 5.0)
        assertClose(n.energyDriftKcal, 35.0)
    }

    @Test
    fun `energy consistency true within tolerance`() {
        val n = Nutrients(caloriesKcal = 180.0, proteinG = 10.0, carbsG = 20.0, fatG = 5.0)
        assertThat(n.energyIsConsistent()).isTrue()
    }

    @Test
    fun `energy consistency false when wildly off`() {
        val n = Nutrients(caloriesKcal = 500.0, proteinG = 1.0, carbsG = 1.0, fatG = 1.0)
        assertThat(n.energyIsConsistent()).isFalse()
    }

    @Test
    fun `plus combines all fields`() {
        val a = Nutrients(caloriesKcal = 100.0, sodiumMg = 200.0, vitaminCMg = 10.0)
        val b = Nutrients(caloriesKcal = 50.0, sodiumMg = 100.0, vitaminCMg = 5.0)
        val sum = a + b
        assertClose(sum.caloriesKcal, 150.0)
        assertClose(sum.sodiumMg, 300.0)
        assertClose(sum.vitaminCMg, 15.0)
    }

    @Test
    fun `times scales all fields`() {
        val n = Nutrients(caloriesKcal = 100.0, proteinG = 10.0)
        val doubled = n * 2.0
        assertClose(doubled.caloriesKcal, 200.0)
        assertClose(doubled.proteinG, 20.0)
    }

    @Test
    fun `per100g scales down`() {
        val n = Nutrients(caloriesKcal = 400.0, proteinG = 20.0)
        val per100 = n.per100Grams(200.0)
        assertClose(per100.caloriesKcal, 200.0)
        assertClose(per100.proteinG, 10.0)
    }

    @Test
    fun `per100g zero grams returns empty`() {
        assertThat(Nutrients(caloriesKcal = 400.0).per100Grams(0.0)).isEqualTo(Nutrients.EMPTY)
    }

    @Test
    fun `forGrams scales up`() {
        val per100 = Nutrients(caloriesKcal = 200.0, proteinG = 10.0)
        val portion = per100.forGrams(150.0)
        assertClose(portion.caloriesKcal, 300.0)
        assertClose(portion.proteinG, 15.0)
    }

    @Test
    fun `fill macros from energy`() {
        val n = Nutrients(caloriesKcal = 400.0)
        val filled = n.fillMacrosFromEnergy()
        assertThat(filled.proteinG).isGreaterThan(0.0)
        assertThat(filled.carbsG).isGreaterThan(0.0)
        assertThat(filled.fatG).isGreaterThan(0.0)
        assertClose(filled.macroEnergyKcal, 400.0, 0.5)
    }

    @Test
    fun `fill macros does nothing when macros present`() {
        val n = Nutrients(caloriesKcal = 400.0, proteinG = 20.0)
        assertThat(n.fillMacrosFromEnergy()).isEqualTo(n)
    }

    @Test
    fun `has energy but no macros detection`() {
        assertThat(Nutrients(caloriesKcal = 100.0).hasEnergyButNoMacros).isTrue()
        assertThat(Nutrients(caloriesKcal = 100.0, proteinG = 5.0).hasEnergyButNoMacros).isFalse()
    }

    @Test
    fun `empty detection`() {
        assertThat(Nutrients.EMPTY.isEmpty).isTrue()
        assertThat(Nutrients(proteinG = 1.0).isEmpty).isFalse()
    }

    // ---------- Exercise ----------

    @Test
    fun `met calories formula`() {
        // 7 MET, 70kg, 30min: 7*3.5*70/200*30 = 257.25
        assertClose(ExerciseCalculator.metCalories(7.0, 70.0, 30.0), 257.25)
    }

    @Test
    fun `met calories net subtracts resting`() {
        val gross = ExerciseCalculator.metCalories(7.0, 70.0, 30.0)
        val net = ExerciseCalculator.metCalories(7.0, 70.0, 30.0, subtractRestingMetabolism = true)
        assertThat(net).isLessThan(gross)
        // net uses 6 MET -> 6/7 of gross
        assertClose(net, gross * 6.0 / 7.0)
    }

    @Test
    fun `met calories rejects negative`() {
        runCatching { ExerciseCalculator.metCalories(-1.0, 70.0, 30.0) }
            .onSuccess { throw AssertionError("expected failure") }
    }

    @Test
    fun `cardio burn with override uses override`() {
        val session = CardioSession(ActivityIntensity.RUNNING_10KMH, 30.0, caloriesOverrideKcal = 400.0)
        val burn = ExerciseCalculator.cardioBurn(session, 70.0)
        assertClose(burn.caloriesKcal, 400.0)
        assertThat(burn.source).isEqualTo(BurnResult.Source.MANUAL_OVERRIDE)
    }

    @Test
    fun `cardio burn without override uses met`() {
        val session = CardioSession(ActivityIntensity.WALKING_MODERATE, 60.0)
        val burn = ExerciseCalculator.cardioBurn(session, 80.0)
        assertThat(burn.caloriesKcal).isGreaterThan(0.0)
        assertThat(burn.source).isEqualTo(BurnResult.Source.MET)
    }

    @Test
    fun `heavier person burns more`() {
        val session = CardioSession(ActivityIntensity.CYCLING_MODERATE, 45.0)
        val light = ExerciseCalculator.cardioBurn(session, 60.0)
        val heavy = ExerciseCalculator.cardioBurn(session, 100.0)
        assertThat(heavy.caloriesKcal).isGreaterThan(light.caloriesKcal)
    }

    @Test
    fun `strength volume computed`() {
        val session = StrengthSession(
            exercises = listOf(
                StrengthExercise(
                    "Bench",
                    listOf(StrengthSet(10, 60.0), StrengthSet(8, 70.0), StrengthSet(5, 80.0)),
                ),
            ),
            minutes = 30.0,
        )
        // 600 + 560 + 400 = 1560
        assertClose(ExerciseCalculator.totalVolumeKg(session), 1560.0)
    }

    @Test
    fun `warmup sets excluded from volume`() {
        val session = StrengthSession(
            exercises = listOf(
                StrengthExercise(
                    "Squat",
                    listOf(StrengthSet(10, 20.0, isWarmup = true), StrengthSet(5, 100.0)),
                ),
            ),
            minutes = 20.0,
        )
        assertClose(ExerciseCalculator.totalVolumeKg(session), 500.0)
    }

    @Test
    fun `strength burn positive`() {
        val session = StrengthSession(
            exercises = listOf(
                StrengthExercise("Deadlift", listOf(StrengthSet(5, 120.0))),
            ),
            minutes = 30.0,
        )
        val burn = ExerciseCalculator.strengthBurn(session, 80.0)
        assertThat(burn.caloriesKcal).isGreaterThan(0.0)
        assertThat(burn.source).isEqualTo(BurnResult.Source.STRENGTH_ESTIMATE)
    }

    @Test
    fun `one rep max epley`() {
        // 100 * (1 + 5/30) = 116.67
        assertClose(ExerciseCalculator.estimatedOneRepMax(100.0, 5), 116.67, 0.01)
    }

    @Test
    fun `one rep max zero reps`() {
        assertClose(ExerciseCalculator.estimatedOneRepMax(100.0, 0), 0.0)
    }

    @Test
    fun `steps to km`() {
        // 10000 * 0.762 / 1000 = 7.62
        assertClose(ExerciseCalculator.stepsToKm(10000), 7.62)
    }

    @Test
    fun `steps to kcal scales with weight`() {
        val light = ExerciseCalculator.stepsToKcal(10000, 60.0)
        val heavy = ExerciseCalculator.stepsToKcal(10000, 90.0)
        assertThat(heavy).isGreaterThan(light)
    }

    @Test
    fun `distribute weekly minutes across days`() {
        val days = ExerciseCalculator.distributeWeeklyMinutes(300.0, 5)
        assertThat(days.size).isEqualTo(7)
        assertThat(days.count { it > 0.0 }).isGreaterThan(0)
        // No day above 90 minutes.
        assertThat(days.max()).isAtMost(90.0)
    }

    @Test
    fun `distribute weekly minutes zero days returns zeros`() {
        assertThat(ExerciseCalculator.distributeWeeklyMinutes(300.0, 0).all { it == 0.0 }).isTrue()
    }

    @Test
    fun `activity intensities have sane MET values`() {
        assertThat(ActivityIntensity.WALKING_MODERATE.met).isWithin(0.1).of(3.5)
        assertThat(ActivityIntensity.RUNNING_10KMH.met).isWithin(0.1).of(9.8)
        assertThat(ActivityIntensity.YOGA.met).isWithin(0.1).of(2.5)
    }
}
