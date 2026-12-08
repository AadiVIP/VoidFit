package com.voidstack.fitness.domain.model

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.max

/**
 * Full nutrient payload used everywhere in the app: food records, diary entries,
 * recipes and Health Connect nutrition records.
 *
 * All values are absolute for the referenced portion. Energy is stored in kcal;
 * mass nutrients in grams except cholesterol/sodium/potassium/calcium/iron (mg)
 * and vitamins A/D/B12 (µg).
 *
 * Unknown values are simply `0.0`; [knownNutrients] tracks which fields carried
 * real data so the UI can hide unsampled columns instead of showing fake zeros.
 */
@Serializable
data class Nutrients(
    val caloriesKcal: Double = 0.0,
    val proteinG: Double = 0.0,
    val carbsG: Double = 0.0,
    val fatG: Double = 0.0,
    val fiberG: Double = 0.0,
    val sugarG: Double = 0.0,
    val addedSugarG: Double = 0.0,
    val sugarAlcoholG: Double = 0.0,
    val saturatedFatG: Double = 0.0,
    val transFatG: Double = 0.0,
    val polyunsaturatedFatG: Double = 0.0,
    val monounsaturatedFatG: Double = 0.0,
    val cholesterolMg: Double = 0.0,
    val sodiumMg: Double = 0.0,
    val potassiumMg: Double = 0.0,
    val vitaminAMcg: Double = 0.0,
    val vitaminCMg: Double = 0.0,
    val vitaminDMcg: Double = 0.0,
    val vitaminB12Mcg: Double = 0.0,
    val calciumMg: Double = 0.0,
    val ironMg: Double = 0.0,
    val magnesiumMg: Double = 0.0,
    val zincMg: Double = 0.0,
    val caffeineMg: Double = 0.0,
    val alcoholG: Double = 0.0,
) {
    val isEmpty: Boolean get() = this == EMPTY

    /** Net carbs: total carbs minus fiber and sugar alcohols, never negative. */
    val netCarbsG: Double get() = max(0.0, carbsG - fiberG - sugarAlcoholG)

    /** Energy implied by macros using 4/4/9/7 kcal per gram. */
    val macroEnergyKcal: Double
        get() = proteinG * KCAL_PER_G_PROTEIN +
            carbsG * KCAL_PER_G_CARB +
            fatG * KCAL_PER_G_FAT +
            alcoholG * KCAL_PER_G_ALCOHOL

    /** Difference between declared calories and macro-derived calories. */
    val energyDriftKcal: Double get() = caloriesKcal - macroEnergyKcal

    /** Declared calories are within [tolerance] of the macro-derived value. */
    fun energyIsConsistent(tolerance: Double = 15.0): Boolean =
        caloriesKcal <= 0.0 || abs(energyDriftKcal) <= tolerance ||
            abs(energyDriftKcal) / caloriesKcal <= 0.15

    /** True when the record declares energy but omits macro breakdown. */
    val hasEnergyButNoMacros: Boolean
        get() = caloriesKcal > 0.0 && proteinG == 0.0 && carbsG == 0.0 && fatG == 0.0

    operator fun plus(other: Nutrients): Nutrients = Nutrients(
        caloriesKcal = caloriesKcal + other.caloriesKcal,
        proteinG = proteinG + other.proteinG,
        carbsG = carbsG + other.carbsG,
        fatG = fatG + other.fatG,
        fiberG = fiberG + other.fiberG,
        sugarG = sugarG + other.sugarG,
        addedSugarG = addedSugarG + other.addedSugarG,
        sugarAlcoholG = sugarAlcoholG + other.sugarAlcoholG,
        saturatedFatG = saturatedFatG + other.saturatedFatG,
        transFatG = transFatG + other.transFatG,
        polyunsaturatedFatG = polyunsaturatedFatG + other.polyunsaturatedFatG,
        monounsaturatedFatG = monounsaturatedFatG + other.monounsaturatedFatG,
        cholesterolMg = cholesterolMg + other.cholesterolMg,
        sodiumMg = sodiumMg + other.sodiumMg,
        potassiumMg = potassiumMg + other.potassiumMg,
        vitaminAMcg = vitaminAMcg + other.vitaminAMcg,
        vitaminCMg = vitaminCMg + other.vitaminCMg,
        vitaminDMcg = vitaminDMcg + other.vitaminDMcg,
        vitaminB12Mcg = vitaminB12Mcg + other.vitaminB12Mcg,
        calciumMg = calciumMg + other.calciumMg,
        ironMg = ironMg + other.ironMg,
        magnesiumMg = magnesiumMg + other.magnesiumMg,
        zincMg = zincMg + other.zincMg,
        caffeineMg = caffeineMg + other.caffeineMg,
        alcoholG = alcoholG + other.alcoholG,
    )

    operator fun times(factor: Double): Nutrients = Nutrients(
        caloriesKcal = caloriesKcal * factor,
        proteinG = proteinG * factor,
        carbsG = carbsG * factor,
        fatG = fatG * factor,
        fiberG = fiberG * factor,
        sugarG = sugarG * factor,
        addedSugarG = addedSugarG * factor,
        sugarAlcoholG = sugarAlcoholG * factor,
        saturatedFatG = saturatedFatG * factor,
        transFatG = transFatG * factor,
        polyunsaturatedFatG = polyunsaturatedFatG * factor,
        monounsaturatedFatG = monounsaturatedFatG * factor,
        cholesterolMg = cholesterolMg * factor,
        sodiumMg = sodiumMg * factor,
        potassiumMg = potassiumMg * factor,
        vitaminAMcg = vitaminAMcg * factor,
        vitaminCMg = vitaminCMg * factor,
        vitaminDMcg = vitaminDMcg * factor,
        vitaminB12Mcg = vitaminB12Mcg * factor,
        calciumMg = calciumMg * factor,
        ironMg = ironMg * factor,
        magnesiumMg = magnesiumMg * factor,
        zincMg = zincMg * factor,
        caffeineMg = caffeineMg * factor,
        alcoholG = alcoholG * factor,
    )

    /** Scale an absolute payload down to a per-100g reference. */
    fun per100Grams(totalGrams: Double): Nutrients =
        if (totalGrams <= 0.0) EMPTY else this * (100.0 / totalGrams)

    /** Scale a per-100g reference up to an absolute portion. */
    fun forGrams(grams: Double): Nutrients =
        if (grams <= 0.0) EMPTY else this * (grams / 100.0)

    /**
     * Fill macro gaps from energy when a source only published calories
     * (common for restaurant items). Splits using the supplied ratio.
     */
    fun fillMacrosFromEnergy(
        proteinRatio: Double = 0.25,
        carbRatio: Double = 0.45,
        fatRatio: Double = 0.30,
    ): Nutrients {
        if (!hasEnergyButNoMacros) return this
        val total = proteinRatio + carbRatio + fatRatio
        if (total <= 0.0) return this
        val p = proteinRatio / total
        val c = carbRatio / total
        val f = fatRatio / total
        return copy(
            proteinG = (caloriesKcal * p) / KCAL_PER_G_PROTEIN,
            carbsG = (caloriesKcal * c) / KCAL_PER_G_CARB,
            fatG = (caloriesKcal * f) / KCAL_PER_G_FAT,
        )
    }

    companion object {
        const val KCAL_PER_G_PROTEIN = 4.0
        const val KCAL_PER_G_CARB = 4.0
        const val KCAL_PER_G_FAT = 9.0
        const val KCAL_PER_G_ALCOHOL = 7.0

        val EMPTY = Nutrients()
    }
}
