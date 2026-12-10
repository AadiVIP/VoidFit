package com.voidstack.fitness.domain.ai

import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.domain.parse.ParsedLabel

/**
 * Reads the model's label transcription into the same [ParsedLabel] the on-device
 * OCR parser produces.
 *
 * Returning the shared type is the important detail: the vision fallback is not a
 * second pipeline with its own quirks, it is a second *source of text* feeding the
 * one review screen the app already has. The user sees the same editable form
 * either way, and nothing is saved without confirmation.
 */
object AiLabelParser {

    fun parse(raw: String?): ParsedLabel? {
        val objects = AiJson.objectList(raw)
        val obj = objects.firstOrNull() ?: return null

        val per100 = nutrients(obj) ?: return emptyLabel(objects)
        val found = buildSet {
            if (obj.has("calories", "kcal", "energy_kcal")) add("calories")
            if (obj.has("protein_g", "protein")) add("protein")
            if (obj.has("carbs_g", "carbohydrates_g", "carbs")) add("carbs")
            if (obj.has("fat_g", "fat")) add("fat")
            if (obj.has("fiber_g", "fibre_g", "fiber")) add("fiber")
            if (obj.has("sugar_g", "sugars_g", "sugar")) add("sugar")
            if (obj.has("saturated_fat_g", "saturated_fat")) add("saturated_fat")
            if (obj.has("sodium_mg", "sodium")) add("sodium")
        }.toMutableSet()
        // The extraction above may still have found energy only in kJ, which is
        // converted inside [nutrients]; re-check the calorie key presence.
        if (per100.caloriesKcal > 0.0) {
            found += "calories"
        }
        if (found.isEmpty()) return emptyLabel(objects)

        val servingGrams = numeric(obj, "serving_grams", "serving_size_grams", "serving_g")
            ?.takeIf { it > 0.0 }
        val servingText = text(obj, "serving_text", "serving_size", "serving")

        return ParsedLabel(
            nutrientsPer100g = per100,
            nutrientsPerServing = servingGrams?.takeIf { it > 0.0 }?.let { grams ->
                // Scale down rather than up: the review form edits per serving
                // and needs the number the user can check against the packet.
                per100.forGrams(grams)
            },
            servingSizeGrams = servingGrams,
            servingSizeRaw = servingText,
            netQuantityGrams = null,
            foundFields = found,
            // The model does not self-report confidence; a structurally valid
            // table is treated as a moderate-confidence read and the UI still
            // asks the user to confirm every field.
            confidence = 0.6,
            warnings = listOf(
                "Read by the vision model. Check each value against the packet before saving.",
            ),
        )
    }

    private fun emptyLabel(objects: List<kotlinx.serialization.json.JsonObject>): ParsedLabel? {
        val error = objects.firstOrNull()?.let { obj -> text(obj, "error", "message") }
        return if (error.isNullOrBlank() && objects.isEmpty()) {
            null
        } else {
            ParsedLabel(
                nutrientsPer100g = null,
                nutrientsPerServing = null,
                servingSizeGrams = null,
                servingSizeRaw = null,
                netQuantityGrams = null,
                foundFields = emptySet(),
                confidence = 0.0,
                warnings = listOf(
                    error?.takeIf { it.isNotBlank() }
                        ?: "The vision model could not read a nutrition table in that photo.",
                ),
            )
        }
    }

    private fun nutrients(
        obj: kotlinx.serialization.json.JsonObject,
    ): Nutrients? {
        val kcal = numeric(obj, "calories", "kcal", "energy_kcal")
            ?: numeric(obj, "energy_kj", "kj")?.div(4.184)
        val protein = numeric(obj, "protein_g", "protein")
        val carbs = numeric(obj, "carbs_g", "carbohydrates_g", "carbs")
        val fat = numeric(obj, "fat_g", "fat")
        if (kcal == null && protein == null && carbs == null && fat == null) return null
        return Nutrients(
            caloriesKcal = kcal ?: 0.0,
            proteinG = protein ?: 0.0,
            carbsG = carbs ?: 0.0,
            fatG = fat ?: 0.0,
            fiberG = numeric(obj, "fiber_g", "fibre_g", "fiber") ?: 0.0,
            sugarG = numeric(obj, "sugar_g", "sugars_g", "sugar") ?: 0.0,
            saturatedFatG = numeric(obj, "saturated_fat_g", "saturated_fat") ?: 0.0,
            sodiumMg = numeric(obj, "sodium_mg", "sodium") ?: 0.0,
        )
    }

    private fun kotlinx.serialization.json.JsonObject.has(vararg keys: String): Boolean =
        keys.any { (this[it] as? kotlinx.serialization.json.JsonPrimitive)?.content?.isNotBlank() == true }

    private fun text(obj: kotlinx.serialization.json.JsonObject, vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key ->
            (obj[key] as? kotlinx.serialization.json.JsonPrimitive)
                ?.content
                ?.takeIf { it.isNotBlank() && it != "null" }
        }

    private fun numeric(obj: kotlinx.serialization.json.JsonObject, vararg keys: String): Double? {
        val raw = text(obj, *keys) ?: return null
        return raw.trim().replace(",", ".").removeSuffix("g").removeSuffix("kcal").trim().toDoubleOrNull()
    }
}
