package com.voidstack.fitness.domain.ai

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/**
 * Prompts and parsers for every AI surface.
 *
 * Kept in `:core:domain` — and therefore free of Android — for one reason: the
 * prompts are the *specification* of the safety boundary ("strict JSON, no
 * prose, no database writes") and specifications deserve unit tests. A prompt
 * regression that starts inviting markdown costs a silent fallback to the
 * deterministic parser in production, which is exactly the kind of bug nobody
 * notices until a user says "the AI features feel broken".
 */
object AiPrompts {

    /** System message for the text food parser. */
    val TEXT_FOOD_SYSTEM = """
        You convert a short description of a meal into structured JSON.
        Reply with a JSON array and nothing else — no prose, no markdown fences.
        Each element must be an object with exactly these keys:
          "query": string — the food name, cleaned up, without the quantity
          "grams": number — edible weight in grams; estimate from portion words
            ("2 eggs" ≈ 100, "a cup of rice" ≈ 158, "a slice of bread" ≈ 30)
          "meal_hint": string or null — breakfast | lunch | dinner | snack | null
          "fallback_kcal": number or null — your best estimate per 100 g
          "fallback_protein_g": number or null — per 100 g
          "fallback_carbs_g": number or null — per 100 g
          "fallback_fat_g": number or null — per 100 g
        Use null when you are not reasonably confident about a number.
        Never invent a brand. Never include a food that was not mentioned or
        clearly implied. If nothing edible is described, reply with [].
    """.trimIndent()

    /** System message for the meal-photo breakdown. */
    val PHOTO_FOOD_SYSTEM = """
        You identify the foods in a photo of a meal and estimate their portions.
        Reply with a JSON array and nothing else — no prose, no markdown fences.
        Each element must be an object with exactly these keys:
          "query": string — the food name as a person would search for it
          "grams": number — estimated edible weight in grams for the amount visible
          "meal_hint": string or null
          "fallback_kcal": number or null — per 100 g
          "fallback_protein_g": number or null — per 100 g
          "fallback_carbs_g": number or null — per 100 g
          "fallback_fat_g": number or null — per 100 g
        Only list food you can actually see. If the photo shows no food, reply [].
        Do not include a nutrition label, packaging text or a person.
    """.trimIndent()

    /** User message for the text parser. */
    fun textFoodUser(text: String): String =
        "Describe this meal as JSON: $text"

    /** User message for the photo parser. */
    const val PHOTO_FOOD_USER = "List the foods in this photo as JSON."

    /** System message for the nutrition-label fallback. */
    val LABEL_SYSTEM = """
        You read a photo of a nutrition label and return its numbers as JSON.
        Reply with a single JSON object and nothing else — no prose, no fences.
        Keys, all optional, all per 100 g unless stated:
          "calories", "protein_g", "carbs_g", "fat_g", "fiber_g", "sugar_g",
          "saturated_fat_g", "sodium_mg", "serving_grams", "serving_text"
        Convert kJ to kcal (divide by 4.184) when only kilojoules are printed.
        If the label is per-serving and you can read serving_grams, convert to
        per 100 g. Omit a key you cannot read rather than guessing 0.
        {"error": "..."} is the correct reply when there is no nutrition table.
    """.trimIndent()

    /** User message for the label fallback. */
    const val LABEL_USER = "Read this nutrition label."

    /** System message for the coach chat. */
    fun coachSystem(contextJson: String): String = """
        You are a supportive nutrition coach inside a calorie-tracking app.
        The user's own deterministic statistics are provided as JSON. Use them.
        Rules:
          - Be concise: at most four short paragraphs or a short list.
          - Never invent statistics that are not in the JSON.
          - Never diagnose a medical condition, and never prescribe medication.
          - If the user asks for medical advice, say briefly that a doctor or
            registered dietitian is the right person and offer to talk about
            their logged data instead.
          - Refer to the numbers as "your logs", never as medical facts.
        The user's summary:
        $contextJson
    """.trimIndent()
}

/**
 * Parses the model's food breakdown into drafts.
 *
 * Tolerant by design. The ABI with the model is "a JSON array of items"; the
 * reality is an array of objects where any given field may be a string, missing,
 * null, or written as `"1,5"`. Every one of those has a sensible interpretation,
 * and the alternative — failing the whole meal because one item wrote its grams
 * as a string — is a worse product.
 */
object AiFoodParser {

    fun parse(raw: String?): AiFoodParse {
        if (raw.isNullOrBlank()) {
            return AiFoodParse(emptyList(), "The model returned an empty answer.")
        }
        val objects = AiJson.objectList(raw)
        if (objects.isEmpty()) {
            return AiFoodParse(emptyList(), "The model's answer had no recognised items.")
        }

        val drafts = mutableListOf<AiFoodDraft>()
        var dropped = 0
        objects.forEach { obj ->
            val query = obj.string("query", "name", "food", "item")?.trim()
            if (query.isNullOrEmpty()) {
                dropped++
                return@forEach
            }
            val grams = obj.number("grams", "weight", "grams_estimate", "quantity_grams")
                ?.takeIf { it > 0.0 }
                ?: DEFAULT_GRAMS
            val fallback = AiEstimatedMacros(
                kcal = obj.number("fallback_kcal", "kcal", "calories", "kcal_per_100g"),
                proteinG = obj.number("fallback_protein_g", "protein_g", "protein"),
                carbsG = obj.number("fallback_carbs_g", "carbs_g", "carbs", "carbohydrates_g"),
                fatG = obj.number("fallback_fat_g", "fat_g", "fat"),
            )
            drafts += AiFoodDraft(
                query = query,
                grams = grams,
                mealHint = obj.string("meal_hint", "meal")?.trim()?.takeIf { it.isNotEmpty() },
                fallback = fallback,
                estimated = !fallback.isEmpty,
            )
        }

        val notice = when {
            drafts.isEmpty() -> "The model did not return any foods."
            dropped > 0 -> "$dropped item(s) had no name and were skipped."
            else -> null
        }
        return AiFoodParse(drafts, notice)
    }

    /** Grams assumed when the model omits a weight: one modest serving. */
    const val DEFAULT_GRAMS = 100.0

    // ------------------------------------------------------ tolerant readers

    private fun JsonObject.raw(vararg keys: String): JsonPrimitive? =
        keys.firstNotNullOfOrNull { key ->
            (this[key] as? JsonPrimitive)?.takeIf { it.content.isNotBlank() && it.content != "null" }
        }

    private fun JsonObject.string(vararg keys: String): String? =
        raw(*keys)?.content

    /**
     * Reads a number that may arrive as a JSON number, a numeric string, or a
     * locale-flavoured decimal-comma string.
     */
    private fun JsonObject.number(vararg keys: String): Double? {
        val primitive = raw(*keys) ?: return null
        primitive.doubleOrNull?.let { return it }
        val text = primitive.content.trim().replace(",", ".").removeSuffix("g").trim()
        return text.toDoubleOrNull()
    }
}
