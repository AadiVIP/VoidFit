package com.voidstack.fitness.database.entity

import androidx.room.ColumnInfo
import com.voidstack.fitness.domain.model.Nutrients

/**
 * The canonical 25-field nutrient payload as database columns.
 *
 * Every table that stores nutrition embeds this once with its own column prefix
 * so the meaning of a number is unambiguous at the SQL level:
 *
 * | Table              | Prefix         | Meaning                |
 * |--------------------|----------------|------------------------|
 * | `foods`            | `per100_`      | per 100 g of the food  |
 * | `recipes`          | `per_serving_` | per finished serving   |
 * | `saved_meals`      | `total_`       | whole saved meal       |
 * | `saved_meal_items` | —              | that one item's portion|
 * | `diary_entries`    | —              | what was actually eaten|
 *
 * Zero means "not measured", matching [Nutrients] semantics. `null` is never
 * used for nutrients: a food either has a number or it does not, and mixing the
 * two would force every sum to coalesce.
 */
data class NutrientColumns(
    @ColumnInfo(name = "calories_kcal") val caloriesKcal: Double = 0.0,
    @ColumnInfo(name = "protein_g") val proteinG: Double = 0.0,
    @ColumnInfo(name = "carbs_g") val carbsG: Double = 0.0,
    @ColumnInfo(name = "fat_g") val fatG: Double = 0.0,
    @ColumnInfo(name = "fiber_g") val fiberG: Double = 0.0,
    @ColumnInfo(name = "sugar_g") val sugarG: Double = 0.0,
    @ColumnInfo(name = "added_sugar_g") val addedSugarG: Double = 0.0,
    @ColumnInfo(name = "sugar_alcohol_g") val sugarAlcoholG: Double = 0.0,
    @ColumnInfo(name = "saturated_fat_g") val saturatedFatG: Double = 0.0,
    @ColumnInfo(name = "trans_fat_g") val transFatG: Double = 0.0,
    @ColumnInfo(name = "polyunsaturated_fat_g") val polyunsaturatedFatG: Double = 0.0,
    @ColumnInfo(name = "monounsaturated_fat_g") val monounsaturatedFatG: Double = 0.0,
    @ColumnInfo(name = "cholesterol_mg") val cholesterolMg: Double = 0.0,
    @ColumnInfo(name = "sodium_mg") val sodiumMg: Double = 0.0,
    @ColumnInfo(name = "potassium_mg") val potassiumMg: Double = 0.0,
    @ColumnInfo(name = "vitamin_a_mcg") val vitaminAMcg: Double = 0.0,
    @ColumnInfo(name = "vitamin_c_mg") val vitaminCMg: Double = 0.0,
    @ColumnInfo(name = "vitamin_d_mcg") val vitaminDMcg: Double = 0.0,
    @ColumnInfo(name = "vitamin_b12_mcg") val vitaminB12Mcg: Double = 0.0,
    @ColumnInfo(name = "calcium_mg") val calciumMg: Double = 0.0,
    @ColumnInfo(name = "iron_mg") val ironMg: Double = 0.0,
    @ColumnInfo(name = "magnesium_mg") val magnesiumMg: Double = 0.0,
    @ColumnInfo(name = "zinc_mg") val zincMg: Double = 0.0,
    @ColumnInfo(name = "caffeine_mg") val caffeineMg: Double = 0.0,
    @ColumnInfo(name = "alcohol_g") val alcoholG: Double = 0.0,
) {
    fun toDomain(): Nutrients = Nutrients(
        caloriesKcal = caloriesKcal,
        proteinG = proteinG,
        carbsG = carbsG,
        fatG = fatG,
        fiberG = fiberG,
        sugarG = sugarG,
        addedSugarG = addedSugarG,
        sugarAlcoholG = sugarAlcoholG,
        saturatedFatG = saturatedFatG,
        transFatG = transFatG,
        polyunsaturatedFatG = polyunsaturatedFatG,
        monounsaturatedFatG = monounsaturatedFatG,
        cholesterolMg = cholesterolMg,
        sodiumMg = sodiumMg,
        potassiumMg = potassiumMg,
        vitaminAMcg = vitaminAMcg,
        vitaminCMg = vitaminCMg,
        vitaminDMcg = vitaminDMcg,
        vitaminB12Mcg = vitaminB12Mcg,
        calciumMg = calciumMg,
        ironMg = ironMg,
        magnesiumMg = magnesiumMg,
        zincMg = zincMg,
        caffeineMg = caffeineMg,
        alcoholG = alcoholG,
    )

    companion object {
        val EMPTY = NutrientColumns()

        fun from(n: Nutrients): NutrientColumns = NutrientColumns(
            caloriesKcal = n.caloriesKcal,
            proteinG = n.proteinG,
            carbsG = n.carbsG,
            fatG = n.fatG,
            fiberG = n.fiberG,
            sugarG = n.sugarG,
            addedSugarG = n.addedSugarG,
            sugarAlcoholG = n.sugarAlcoholG,
            saturatedFatG = n.saturatedFatG,
            transFatG = n.transFatG,
            polyunsaturatedFatG = n.polyunsaturatedFatG,
            monounsaturatedFatG = n.monounsaturatedFatG,
            cholesterolMg = n.cholesterolMg,
            sodiumMg = n.sodiumMg,
            potassiumMg = n.potassiumMg,
            vitaminAMcg = n.vitaminAMcg,
            vitaminCMg = n.vitaminCMg,
            vitaminDMcg = n.vitaminDMcg,
            vitaminB12Mcg = n.vitaminB12Mcg,
            calciumMg = n.calciumMg,
            ironMg = n.ironMg,
            magnesiumMg = n.magnesiumMg,
            zincMg = n.zincMg,
            caffeineMg = n.caffeineMg,
            alcoholG = n.alcoholG,
        )
    }
}
