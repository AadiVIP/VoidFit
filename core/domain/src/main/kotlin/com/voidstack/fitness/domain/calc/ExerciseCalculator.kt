package com.voidstack.fitness.domain.calc

/** MET values from the 2011 Compendium of Physical Activities. */
enum class ActivityIntensity(
    val met: Double,
    val category: String,
) {
    WALKING_SLOW(2.8, "Walking, slow (3 km/h)"),
    WALKING_MODERATE(3.5, "Walking, moderate (5 km/h)"),
    WALKING_BRISK(4.3, "Walking, brisk (6.4 km/h)"),
    RUNNING_8KMH(8.3, "Running (8 km/h)"),
    RUNNING_10KMH(9.8, "Running (10 km/h)"),
    RUNNING_12KMH(11.8, "Running (12 km/h)"),
    CYCLING_LIGHT(4.0, "Cycling, light (16 km/h)"),
    CYCLING_MODERATE(8.0, "Cycling, moderate (20 km/h)"),
    CYCLING_VIGOROUS(10.0, "Cycling, vigorous (25 km/h)"),
    SWIMMING_LAPS(7.0, "Swimming, laps"),
    SWIMMING_CASUAL(6.0, "Swimming, casual"),
    ROWING_MACHINE(7.0, "Rowing machine, moderate"),
    ELLIPTICAL(5.0, "Elliptical trainer"),
    STAIR_CLIMBING(8.8, "Stair climbing"),
    JUMP_ROPE(11.0, "Jump rope"),
    HIIT(8.0, "HIIT circuit"),
    YOGA(2.5, "Yoga, hatha"),
    PILATES(3.0, "Pilates"),
    STRETCHING(2.3, "Stretching"),
    WEIGHT_TRAINING_LIGHT(3.5, "Weight training, light"),
    WEIGHT_TRAINING_VIGOROUS(6.0, "Weight training, vigorous"),
    CALISTHENICS(8.0, "Calisthenics, vigorous"),
    DANCING(5.5, "Dancing, aerobic"),
    SPORTS_SOCCER(7.0, "Soccer, casual"),
    SPORTS_BASKETBALL(6.5, "Basketball"),
    SPORTS_TENNIS(7.3, "Tennis, singles"),
    SPORTS_CRICKET(4.8, "Cricket"),
    HOUSEHOLD_CLEANING(3.3, "Household cleaning"),
    GARDENING(3.8, "Gardening"),
    ;
}

/** Exercise record model. Strength sets are separate from MET cardio. */
data class CardioSession(
    val intensity: ActivityIntensity,
    val minutes: Double,
    val caloriesOverrideKcal: Double? = null,
)

data class StrengthSet(
    val reps: Int,
    val weightKg: Double,
    val isWarmup: Boolean = false,
)

data class StrengthExercise(
    val name: String,
    val sets: List<StrengthSet>,
)

data class StrengthSession(
    val exercises: List<StrengthExercise>,
    val minutes: Double,
    val restSecondsBetweenSets: Int = 90,
)

/** Aggregated burn output for one logged activity. */
data class BurnResult(
    val caloriesKcal: Double,
    val met: Double,
    val minutes: Double,
    val source: Source,
) {
    enum class Source { MET, MANUAL_OVERRIDE, STRENGTH_ESTIMATE, HEALTH_CONNECT }
}

object ExerciseCalculator {

    /** Net-of-BMR adjustment: MET already includes resting metabolism. */
    private const val MINUTES_PER_HOUR = 60.0

    /**
     * Standard MET formula:
     *   kcal = MET x 3.5 x weightKg / 200 x minutes
     * which equals MET x weightKg x hours (approximately, using 3.5 ml/kg/min).
     */
    fun metCalories(
        met: Double,
        weightKg: Double,
        minutes: Double,
        subtractRestingMetabolism: Boolean = false,
    ): Double {
        require(met >= 0) { "MET must be non-negative" }
        require(weightKg > 0) { "weightKg must be positive" }
        require(minutes >= 0) { "minutes must be non-negative" }
        val gross = met * 3.5 * weightKg / 200.0 * minutes
        if (!subtractRestingMetabolism) return gross
        // 1 MET is resting; net effort is (met - 1).
        val net = (met - 1.0).coerceAtLeast(0.0) * 3.5 * weightKg / 200.0 * minutes
        return net
    }

    fun cardioBurn(
        session: CardioSession,
        weightKg: Double,
        subtractRestingMetabolism: Boolean = false,
    ): BurnResult {
        session.caloriesOverrideKcal?.let {
            return BurnResult(it, session.intensity.met, session.minutes, BurnResult.Source.MANUAL_OVERRIDE)
        }
        return BurnResult(
            caloriesKcal = metCalories(
                session.intensity.met, weightKg, session.minutes, subtractRestingMetabolism,
            ),
            met = session.intensity.met,
            minutes = session.minutes,
            source = BurnResult.Source.MET,
        )
    }

    /**
     * Strength burn estimate: MET for the session plus volume-based adjustment.
     * Heavier total volume = more energy, capped so a marathon session cannot
     * produce an absurd number.
     */
    fun strengthBurn(
        session: StrengthSession,
        weightKg: Double,
    ): BurnResult {
        val workingSets = session.exercises.sumOf { ex -> ex.sets.count { !it.isWarmup } }
        val totalVolume = session.exercises.sumOf { ex ->
            ex.sets.filter { !it.isWarmup }.sumOf { it.reps * it.weightKg }
        }
        val baseMet = if (totalVolume / session.minutes.coerceAtLeast(1.0) > 15.0) {
            ActivityIntensity.WEIGHT_TRAINING_VIGOROUS.met
        } else {
            ActivityIntensity.WEIGHT_TRAINING_LIGHT.met
        }
        val base = metCalories(baseMet, weightKg, session.minutes)
        // Small volume bonus: 0.02 kcal per kg of tonnage, capped at 20% of base.
        val volumeBonus = (totalVolume * 0.02).coerceAtMost(base * 0.20)
        val restPenalty = (session.restSecondsBetweenSets / 60.0) * workingSets * 0.2
        return BurnResult(
            caloriesKcal = (base + volumeBonus - restPenalty).coerceAtLeast(base * 0.5),
            met = baseMet,
            minutes = session.minutes,
            source = BurnResult.Source.STRENGTH_ESTIMATE,
        )
    }

    /** Total training volume in kg. */
    fun totalVolumeKg(session: StrengthSession): Double =
        session.exercises.sumOf { ex -> ex.sets.filter { !it.isWarmup }.sumOf { it.reps * it.weightKg } }

    /** Estimated 1-rep max (Epley): w * (1 + reps/30). */
    fun estimatedOneRepMax(weightKg: Double, reps: Int): Double =
        if (reps <= 0) 0.0 else weightKg * (1.0 + reps / 30.0)

    /** Steps -> distance estimate using a configurable stride length in metres. */
    fun stepsToKm(steps: Long, strideLengthM: Double = 0.762): Double =
        steps * strideLengthM / 1000.0

    /** Steps -> calorie estimate, roughly 0.04 kcal per step at 70 kg. */
    fun stepsToKcal(steps: Long, weightKg: Double): Double =
        steps * 0.00057 * weightKg

    /**
     * Paces a weekly cardio plan: distributes minutes across days while keeping
     * rest days intact and no day above 90 minutes.
     */
    fun distributeWeeklyMinutes(totalMinutes: Double, trainingDays: Int): List<Double> {
        if (trainingDays <= 0) return List(7) { 0.0 }
        val capped = (totalMinutes / trainingDays).coerceAtMost(90.0)
        val out = MutableList(7) { 0.0 }
        val spacing = 7.0 / trainingDays
        for (i in 0 until trainingDays) {
            val idx = (i * spacing).toInt().coerceIn(0, 6)
            out[idx] = capped
        }
        return out
    }
}
