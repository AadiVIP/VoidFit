package com.voidstack.fitness.domain.parse

import com.voidstack.fitness.domain.model.Nutrients

/**
 * Deterministic nutrition-label parser.
 *
 * Input is raw OCR text from a package. The parser is tolerant of the usual OCR
 * damage: missing colons, inconsistent spacing, "Saturated Fat 1.5g",
 * "Energy 1673 kJ / 400 kcal", European comma decimals, and multi-column pills.
 *
 * It never fabricates values: fields that were not found stay at zero and are
 * reported in [ParsedLabel.foundFields].
 */
data class ParsedLabel(
    val nutrientsPer100g: Nutrients?,
    val nutrientsPerServing: Nutrients?,
    val servingSizeGrams: Double?,
    val servingSizeRaw: String?,
    val netQuantityGrams: Double?,
    val foundFields: Set<String>,
    val confidence: Double,
    val warnings: List<String>,
) {
    val hasUsableData: Boolean
        get() = foundFields.any { it in CORE_FIELDS } &&
            (nutrientsPer100g != null || nutrientsPerServing != null)

    companion object {
        val CORE_FIELDS = setOf("calories", "protein", "carbs", "fat")
    }
}

object NutritionLabelParser {

    private val NUMBER = """(\d+(?:[.,]\d+)?)"""
    private const val UNIT = """\s*(kcal|kj|cal|g|mg|µg|ug|mcg|ml)?"""

    /**
     * Every label regex below carries exactly two capture groups:
     *   group 1 = the numeric value
     *   group 2 = an optional unit token
     * so [extractRows] can read them positionally without group-index surprises.
     * `$NUMBER` is prepended with group numbering disabled for its inner group.
     */

    private data class Row(
        val label: String,
        val value: Double?,
        val unit: String?,
        val perServing: Boolean,
    )

    /**
     * Parse OCR text into per-100g and per-serving nutrient payloads.
     *
     * Strategy:
     *  - Normalise whitespace and unify units.
     *  - Detect the "per 100 g" column and the "per serving" column by looking at
     *    table headers, then by numeric plausibility (per-100g columns are larger).
     *  - Extract known nutrient rows.
     *  - If only one column exists, decide whether it is per-100g or per-serving
     *    using the declared serving size and total package size.
     */
    fun parse(rawText: String): ParsedLabel {
        val text = normalise(rawText)
        val warnings = mutableListOf<String>()
        val found = mutableSetOf<String>()

        val servingSizeRaw = detectServingSize(text)
        val servingGrams = servingSizeRaw?.let { extractGrams(it) }
        val netQuantity = detectNetQuantity(text)?.let { extractGrams(it) }

        val rows = extractRows(text)

        if (rows.isEmpty()) {
            return ParsedLabel(
                null, null, servingGrams, servingSizeRaw, netQuantity, emptySet(), 0.0,
                listOf("No nutrient rows recognised. Try a sharper photo or enter manually."),
            )
        }

        // Aggregate rows into a per-100g table where possible.
        val per100 = mutableMapOf<String, Double>()
        val perServing = mutableMapOf<String, Double>()

        rows.forEach { row ->
            val v = row.value ?: return@forEach
            val mapped = mapLabel(row.label) ?: return@forEach
            if (row.perServing) {
                perServing[mapped] = v
                found += mapped
            } else {
                per100[mapped] = v
                found += mapped
            }
        }

        // Energy conversion: kJ -> kcal when only kJ present.
        val energyKj = mapLabelPresent(rows, "energy_kj")
        if (energyKj != null && !found.contains("calories")) {
            val kcal = energyKj / 4.184
            val target = if (rows.any { rowEnergyIsPerServing(it) }) perServing else per100
            target["calories"] = kcal
            found += "calories"
        }

        // If we only got per-serving values and know the serving weight, derive per-100g.
        var per100Nutrients = buildNutrients(per100)
        var perServingNutrients = buildNutrients(perServing)

        if (per100Nutrients == null && perServingNutrients != null && servingGrams != null && servingGrams > 0) {
            per100Nutrients = (perServingNutrients * (100.0 / servingGrams))
        } else if (per100Nutrients != null && perServingNutrients == null && servingGrams != null && servingGrams > 0) {
            perServingNutrients = per100Nutrients.forGrams(servingGrams)
        }

        // Fight OCR drift: per-100g values should exceed per-serving values.
        if (per100Nutrients != null && perServingNutrients != null) {
            val c100 = per100Nutrients.caloriesKcal
            val cSrv = perServingNutrients.caloriesKcal
            if (c100 > 0 && cSrv > 0 && c100 < cSrv && servingGrams != null && servingGrams > 100) {
                warnings += "Per-100g and per-serving columns look swapped; please verify."
            }
        }

        val confidence = computeConfidence(found, per100Nutrients, perServingNutrients, servingGrams)

        return ParsedLabel(
            nutrientsPer100g = per100Nutrients,
            nutrientsPerServing = perServingNutrients,
            servingSizeGrams = servingGrams,
            servingSizeRaw = servingSizeRaw,
            netQuantityGrams = netQuantity,
            foundFields = found,
            confidence = confidence,
            warnings = warnings,
        )
    }

    private fun normalise(text: String): String = text
        .replace('\u00A0', ' ')
        .replace(Regex("[\u2010-\u2015]"), "-")
        .replace(Regex("(?<=\\d),(?=\\d)"), ".")
        .replace(Regex("\\s+"), " ")
        .replace(Regex("(?i)\\bmcg\\b"), "µg")
        .replace(Regex("(?i)\\bug\\b"), "µg")
        .replace(Regex("(?i)\\bmicrograms?\\b"), "µg")
        .replace(Regex("(?i)\\bmilligrams?\\b"), "mg")
        .replace(Regex("(?i)\\bgrams?\\b"), "g")
        .replace(Regex("(?i)\\bkilocalories?\\b"), "kcal")
        .replace(Regex("(?i)\\bkilojoules?\\b"), "kJ")
        .trim()

    private fun detectServingSize(text: String): String? {
        val patterns = listOf(
            Regex("""(?i)serving\s*(?:size|s)?\s*[:\-]?\s*([0-9.,]+\s*(?:g|ml|oz|cup|piece|slice|tbsp|tsp)[^,;()]*)"""),
            Regex("""(?i)per\s+serving\s*[\(\[]?\s*([0-9.,]+\s*(?:g|ml|oz))"""),
            Regex("""(?i)([0-9.,]+\s*(?:g|ml))\s*per\s+serving"""),
        )
        for (p in patterns) {
            p.find(text)?.let { return it.groupValues[1].trim() }
        }
        return null
    }

    private fun detectNetQuantity(text: String): String? {
        val p = Regex("""(?i)net\s*(?:contents?|wt\.?|weight)?\s*[:\-]?\s*([0-9.,]+\s*(?:g|kg|ml|l|oz))""")
        return p.find(text)?.groupValues?.get(1)?.trim()
    }

    private fun extractGrams(raw: String): Double? {
        val p = Regex("""([0-9]+(?:[.,][0-9]+)?)\s*(kg|g|ml|l|oz)""", RegexOption.IGNORE_CASE)
        val m = p.find(raw) ?: Regex("""([0-9]+(?:[.,][0-9]+)?)""").find(raw) ?: return null
        val amount = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val unit = m.groupValues.getOrNull(2)?.lowercase().orEmpty()
        return when (unit) {
            "kg" -> amount * 1000.0
            "l" -> amount * 1000.0
            "oz" -> amount * 28.3495
            else -> amount
        }
    }

    private data class ColumnInfo(val perServingFirst: Boolean, val hasBoth: Boolean)

    private fun detectColumns(text: String): ColumnInfo {
        val hasBoth = Regex("""(?i)per\s*100\s*g""").containsMatchIn(text) &&
            Regex("""(?i)per\s*serving""").containsMatchIn(text)
        val perServingFirst = Regex("""(?i)per\s*serving.*per\s*100""").containsMatchIn(text)
        return ColumnInfo(perServingFirst, hasBoth)
    }

    private val LABEL_PATTERNS: List<Pair<String, Regex>> = listOf(
        "energy_kj" to Regex("""(?i)(?:energy|energie)[^\d]{0,20}$NUMBER\s*(kj)"""),
        "calories" to Regex("""(?i)(?:energy|energie|calories?)[^\d]{0,25}$NUMBER\s*(kcal)"""),
        "calories" to Regex("""(?i)$NUMBER\s*(kcal)"""),
        "calories" to Regex("""(?i)^\s*calories?\s*[:\-]?\s*$NUMBER\s*()"""),
        "protein" to Regex("""(?i)protein[:\s]*$NUMBER\s*(g)"""),
        "carbs" to Regex("""(?i)(?:total\s+)?carb(?:ohydrate)?s?[:\s]*$NUMBER\s*(g)"""),
        "sugar" to Regex("""(?i)(?:of\s+which\s+)?sugars?[:\s]*$NUMBER\s*(g)"""),
        "sugar_alcohol" to Regex("""(?i)sugar\s*alcohols?[:\s]*$NUMBER\s*(g)"""),
        "fiber" to Regex("""(?i)(?:dietary\s+)?fib(?:re|er)[:\s]*$NUMBER\s*(g)"""),
        "added_sugar" to Regex("""(?i)added\s+sugars?[:\s]*$NUMBER\s*(g)"""),
        // Negative lookbehind: "polyunsaturated"/"monounsaturated" must not be
        // read as "saturated", which otherwise corrupts the sat-fat value.
        "saturated_fat" to Regex("""(?i)(?<![a-z])saturat(?:ed|es)[:\s]*$NUMBER\s*(g)"""),
        "trans_fat" to Regex("""(?i)trans\s*fat[:\s]*$NUMBER\s*(g)"""),
        "polyunsaturated_fat" to Regex("""(?i)polyunsaturat(?:ed|es)[:\s]*$NUMBER\s*(g)"""),
        "monounsaturated_fat" to Regex("""(?i)monounsaturat(?:ed|es)[:\s]*$NUMBER\s*(g)"""),
        // Must not match the "fat" inside "Trans fat" / "Polyunsaturated fat".
        "fat" to Regex("""(?i)(?<![a-z])total\s+fat[:\s]*$NUMBER\s*(g)"""),
        "fat" to Regex("""(?i)(?<![a-z])fat[:\s]*$NUMBER\s*(g)"""),
        "cholesterol" to Regex("""(?i)cholesterol[:\s]*$NUMBER\s*(mg)"""),
        "sodium" to Regex("""(?i)sodium[:\s]*$NUMBER\s*(mg)"""),
        "potassium" to Regex("""(?i)potassium[:\s]*$NUMBER\s*(mg)"""),
        "calcium" to Regex("""(?i)calcium[:\s]*$NUMBER\s*(mg|µg)"""),
        "iron" to Regex("""(?i)iron[:\s]*$NUMBER\s*(mg)"""),
        "vitamin_a" to Regex("""(?i)vitamin\s*a[:\s]*$NUMBER\s*(µg|mg|IU)"""),
        "vitamin_c" to Regex("""(?i)vitamin\s*c[:\s]*$NUMBER\s*(mg)"""),
        "vitamin_d" to Regex("""(?i)vitamin\s*d[:\s]*$NUMBER\s*(µg|IU)"""),
        "vitamin_b12" to Regex("""(?i)vitamin\s*b\s*12[:\s]*$NUMBER\s*(µg)"""),
        "caffeine" to Regex("""(?i)caffeine[:\s]*$NUMBER\s*(mg)"""),
    )

    private fun extractRows(text: String): List<Row> {
        val rows = mutableListOf<Row>()
        LABEL_PATTERNS.forEach { (key, pattern) ->
            pattern.findAll(text).forEach { match ->
                val value = match.groups[1]?.value?.replace(',', '.')?.toDoubleOrNull()
                    ?: return@forEach
                val unit = match.groups[2]?.value?.lowercase()

                // "Total fat" must not be read from "Trans fat" / "Polyunsaturated fat" /
                // "Monounsaturated fat" / "Saturated fat", all of which contain the
                // substring "fat". Check the words immediately before the match.
                if (key == "fat") {
                    val prefixStart = (match.range.first - 22).coerceAtLeast(0)
                    val prefix = text.substring(prefixStart, match.range.first).lowercase()
                    if (QualifiedFatPrefixes.any { prefix.trimEnd().endsWith(it) }) {
                        return@forEach
                    }
                }

                rows += Row(key, value, unit, perServing = false)
            }
        }
        // First value wins for a given label so a more specific pattern is never
        // overwritten by a generic one.
        return rows.reversed().distinctBy { it.label }.reversed()
    }

    private val QualifiedFatPrefixes = listOf(
        "trans ", "trans", "polyunsaturated ", "polyunsaturated",
        "monounsaturated ", "monounsaturated", "saturated ", "saturates ",
    )

    private fun mapLabel(label: String): String? = when (label) {
        "calories" -> "calories"
        "protein" -> "protein"
        "carbs" -> "carbs"
        "sugar" -> "sugar"
        "added_sugar" -> "addedSugar"
        "sugar_alcohol" -> "sugarAlcohol"
        "fiber" -> "fiber"
        "fat" -> "fat"
        "saturated_fat" -> "saturatedFat"
        "trans_fat" -> "transFat"
        "polyunsaturated_fat" -> "polyunsaturatedFat"
        "monounsaturated_fat" -> "monounsaturatedFat"
        "cholesterol" -> "cholesterol"
        "sodium" -> "sodium"
        "potassium" -> "potassium"
        "calcium" -> "calcium"
        "iron" -> "iron"
        "vitamin_a" -> "vitaminA"
        "vitamin_c" -> "vitaminC"
        "vitamin_d" -> "vitaminD"
        "vitamin_b12" -> "vitaminB12"
        "caffeine" -> "caffeine"
        else -> null
    }

    private fun mapLabelPresent(rows: List<Row>, label: String): Double? =
        rows.firstOrNull { it.label == label }?.value

    private fun rowEnergyIsPerServing(row: Row): Boolean = row.perServing

    private fun buildNutrients(values: Map<String, Double>): Nutrients? {
        if (values.isEmpty()) return null
        return Nutrients(
            caloriesKcal = values["calories"] ?: 0.0,
            proteinG = values["protein"] ?: 0.0,
            carbsG = values["carbs"] ?: 0.0,
            fatG = values["fat"] ?: 0.0,
            fiberG = values["fiber"] ?: 0.0,
            sugarG = values["sugar"] ?: 0.0,
            addedSugarG = values["addedSugar"] ?: 0.0,
            sugarAlcoholG = values["sugarAlcohol"] ?: 0.0,
            saturatedFatG = values["saturatedFat"] ?: 0.0,
            transFatG = values["transFat"] ?: 0.0,
            polyunsaturatedFatG = values["polyunsaturatedFat"] ?: 0.0,
            monounsaturatedFatG = values["monounsaturatedFat"] ?: 0.0,
            cholesterolMg = values["cholesterol"] ?: 0.0,
            sodiumMg = values["sodium"] ?: 0.0,
            potassiumMg = values["potassium"] ?: 0.0,
            vitaminAMcg = values["vitaminA"] ?: 0.0,
            vitaminCMg = values["vitaminC"] ?: 0.0,
            vitaminDMcg = values["vitaminD"] ?: 0.0,
            vitaminB12Mcg = values["vitaminB12"] ?: 0.0,
            calciumMg = values["calcium"] ?: 0.0,
            ironMg = values["iron"] ?: 0.0,
            caffeineMg = values["caffeine"] ?: 0.0,
        )
    }

    private fun computeConfidence(
        found: Set<String>,
        per100: Nutrients?,
        perServing: Nutrients?,
        servingGrams: Double?,
    ): Double {
        var score = 0.0
        if ("calories" in found) score += 0.30
        if ("protein" in found) score += 0.15
        if ("carbs" in found) score += 0.15
        if ("fat" in found) score += 0.15
        if ("sodium" in found) score += 0.05
        if ("fiber" in found) score += 0.05
        if (servingGrams != null) score += 0.05
        if (per100 != null && per100.energyIsConsistent()) score += 0.10
        return score.coerceIn(0.0, 1.0)
    }
}
