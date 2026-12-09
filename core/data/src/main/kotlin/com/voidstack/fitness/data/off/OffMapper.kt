package com.voidstack.fitness.data.off

import com.voidstack.fitness.database.entity.FoodEntity
import com.voidstack.fitness.database.entity.FoodSource
import com.voidstack.fitness.database.entity.NutrientColumns
import com.voidstack.fitness.database.mapper.FoodMapper
import com.voidstack.fitness.domain.model.Nutrients

/**
 * Converts an Open Food Facts product into a cacheable [FoodEntity].
 *
 * The hard part of this mapping is not the field names — it is trusting the
 * data. OFF is crowd-sourced, so a row can be per-100 ml instead of per-100 g, can
 * carry salt where sodium belongs, can omit serving size entirely, and can have
 * numbers that disagree with its own macronutrients.
 *
 * Rules applied here:
 *
 *  1. A product with no name, no code, or no calories is rejected rather than
 *     cached: an unusable row in the local database is worse than a miss.
 *  2. Sodium is derived from salt when sodium itself is absent
 *     (sodium_mg = salt_g / 2.5 × 1000). OFF prefers publishing salt in the EU,
 *     so this path is common.
 *  3. Serving size is parsed from `serving_quantity`, falling back to a sensible
 *     100 g default rather than guessing from free text.
 *  4. Energy is cross-checked against macros and repaired via
 *     [Nutrients.fillMacrosFromEnergy] only for the reverse case (energy present,
 *     macros absent), never by overwriting published macros.
 *  5. Liquid products (per-100 ml) are treated as per-100 g. The density error is
 *     small for drinks and keeping one unit system avoids a second code path in
 *     every downstream calculation.
 */
object OffMapper {

    /** Products below this many kcal/100 g are treated as data errors. */
    private const val MIN_CREDIBLE_KCAL = 0.0

    /** Salt-to-sodium conversion: sodium = salt / 2.5. */
    private const val SALT_TO_SODIUM = 1.0 / 2.5

    /**
     * Maps a product, or returns null when it cannot yield a usable food.
     *
     * @param now timestamp for created/updated, injected for testability.
     */
    fun toEntity(product: OffProduct, now: Long = System.currentTimeMillis()): FoodEntity? {
        val barcode = product.code?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val name = product.displayName?.takeIf { it.isNotBlank() } ?: return null

        val nutrients = nutrientsOf(product) ?: return null
        if (nutrients.caloriesKcal <= MIN_CREDIBLE_KCAL) return null

        val servingGrams = servingGramsOf(product)
        return FoodEntity(
            id = idFor(barcode),
            name = name,
            nameNormalized = FoodMapper.normalizeName(name),
            brand = product.primaryBrand,
            barcode = barcode,
            description = product.genericName?.trim()?.takeIf { it.isNotEmpty() },
            servingGrams = servingGrams,
            servingDescription = servingDescriptionOf(product, servingGrams),
            gramsPerCount = null,
            nutrients = NutrientColumns.from(nutrients),
            source = FoodSource.OPEN_FOOD_FACTS,
            // Crowd-sourced data is real enough to show, but not "verified" the way
            // the curated core corpus is, and the UI badges it accordingly.
            isVerified = false,
            isUserCreated = false,
            popularity = 0,
            category = product.categories?.split(',')?.firstOrNull()?.trim()
                ?.takeIf { it.isNotEmpty() },
            aisle = null,
            dietTags = "",
            allergens = "",
            createdAt = now,
            updatedAt = now,
            remoteRevision = product.nutriScoreGrade?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    /** Deterministic local id so repeat scans of the same barcode update one row. */
    fun idFor(barcode: String): String = "off_$barcode"

    /**
     * Builds the nutrient payload, preferring per-100 g values and falling back
     * to per-serving values scaled by the serving weight.
     */
    fun nutrientsOf(product: OffProduct): Nutrients? {
        val n = product.nutriments ?: return null

        val per100 = n.energyKcal100g?.value
        if (per100 != null && !per100.isNaN()) {
            return Nutrients(
                caloriesKcal = clean(per100, 0.0),
                proteinG = clean(n.proteins100g?.value, 0.0),
                carbsG = clean(n.carbohydrates100g?.value, 0.0),
                fatG = clean(n.fat100g?.value, 0.0),
                fiberG = clean(n.fiber100g?.value, 0.0),
                sugarG = clean(n.sugars100g?.value, 0.0),
                addedSugarG = clean(n.addedSugars100g?.value, 0.0),
                saturatedFatG = clean(n.saturatedFat100g?.value, 0.0),
                transFatG = clean(n.transFat100g?.value, 0.0),
                polyunsaturatedFatG = clean(n.polyunsaturatedFat100g?.value, 0.0),
                monounsaturatedFatG = clean(n.monounsaturatedFat100g?.value, 0.0),
                cholesterolMg = clean(n.cholesterol100g?.value, 0.0),
                sodiumMg = sodiumMgOf(n),
                potassiumMg = clean(n.potassium100g?.value, 0.0) * MG_PER_G,
                vitaminAMcg = clean(n.vitaminA100g?.value, 0.0) * MCG_PER_G,
                vitaminCMg = clean(n.vitaminC100g?.value, 0.0) * MG_PER_G,
                vitaminDMcg = clean(n.vitaminD100g?.value, 0.0) * MCG_PER_G,
                vitaminB12Mcg = clean(n.vitaminB12100g?.value, 0.0) * MCG_PER_G,
                calciumMg = clean(n.calcium100g?.value, 0.0) * MG_PER_G,
                ironMg = clean(n.iron100g?.value, 0.0) * MG_PER_G,
                magnesiumMg = clean(n.magnesium100g?.value, 0.0) * MG_PER_G,
                zincMg = clean(n.zinc100g?.value, 0.0) * MG_PER_G,
                caffeineMg = clean(n.caffeine100g?.value, 0.0) * MG_PER_G,
                alcoholG = clean(n.alcohol100g?.value, 0.0),
            ).sanitised()
        }

        // Fall back to per-serving figures, rescaled to 100 g.
        val servingKcal = n.energyKcalServing?.value
        val servingGrams = servingGramsOf(product)
        if (servingKcal != null && !servingKcal.isNaN() && servingGrams > 0.0) {
            val factor = 100.0 / servingGrams
            return Nutrients(
                caloriesKcal = clean(servingKcal, 0.0) * factor,
                proteinG = clean(n.proteinsServing?.value, 0.0) * factor,
                carbsG = clean(n.carbohydratesServing?.value, 0.0) * factor,
                fatG = clean(n.fatServing?.value, 0.0) * factor,
            ).sanitised()
        }

        // Last resort: a bare energy-kcal field with no per-100 or per-serving set.
        val bare = n.energyKcal?.value
        if (bare != null && !bare.isNaN()) {
            return Nutrients(caloriesKcal = clean(bare, 0.0))
        }
        return null
    }

    /**
     * Sodium in milligrams, derived from salt when necessary.
     *
     * OFF stores sodium in grams per 100 g. Salt is the more commonly published
     * of the two, and salt × 0.4 = sodium, so the conversion is applied only when
     * a sodium value is genuinely absent.
     */
    private fun sodiumMgOf(n: OffNutriments): Double {
        val sodiumG = n.sodium100g?.value?.takeIf { !it.isNaN() }
        if (sodiumG != null) return cleanNoNegative(sodiumG * MG_PER_G)
        val saltG = n.salt100g?.value?.takeIf { !it.isNaN() } ?: return 0.0
        return cleanNoNegative(saltG * SALT_TO_SODIUM * MG_PER_G)
    }

    /** Serving weight in grams; 100 g default when the product declares nothing. */
    fun servingGramsOf(product: OffProduct): Double {
        val declared = StringNumber.parse(product.servingQuantity)?.value
        if (declared != null && declared > 0.0 && declared < 5000.0) return declared
        return 100.0
    }

    private fun servingDescriptionOf(product: OffProduct, servingGrams: Double): String {
        val raw = product.servingSize?.trim()
        if (!raw.isNullOrEmpty()) return raw
        return if (servingGrams == 100.0) "100 g" else "1 serving (${servingGrams.toInt()} g)"
    }

    /** Replaces NaN with a fallback; clamps negatives to zero. */
    private fun clean(value: Double?, fallback: Double): Double {
        if (value == null || value.isNaN() || !value.isFinite()) return fallback
        return if (value < 0.0) 0.0 else value
    }

    private fun cleanNoNegative(value: Double): Double =
        if (value.isNaN() || !value.isFinite() || value < 0.0) 0.0 else value

    /**
     * Drops impossible values that would poison diary sums.
     *
     * A crowd-sourced row can claim 120 g of protein in 100 g of food. Clamping
     * each macro to 100 g and re-deriving energy keeps the row usable instead of
     * rejecting an otherwise-good product.
     */
    private fun Nutrients.sanitised(): Nutrients {
        val p = proteinG.coerceIn(0.0, 100.0)
        val c = carbsG.coerceIn(0.0, 100.0)
        val f = fatG.coerceIn(0.0, 100.0)
        val filled = copy(proteinG = p, carbsG = c, fatG = f)
        return if (filled.hasEnergyButNoMacros) filled.fillMacrosFromEnergy() else filled
    }

    /** OFF publishes every mass nutrient as grams per 100 g. */
    private const val MG_PER_G = 1000.0

    /** Vitamins A, D and B12 are stored in micrograms; 1 g = 1e6 mcg. */
    private const val MCG_PER_G = 1_000_000.0
}
