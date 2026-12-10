package com.voidstack.fitness.domain.ai

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Turns whatever the model actually said into parseable JSON.
 *
 * Models are told to answer with bare JSON and frequently do not: they wrap it in
 * ```` ```json ```` fences, prefix it with "Sure, here is the JSON:", or append a
 * sentence of commentary after the closing brace. None of that is worth failing a
 * log entry over, so this extractor finds the outermost JSON value and ignores
 * the rest.
 *
 * The scanning is bracket-depth aware *and* quote aware, because a food name is
 * allowed to contain `}` (`"granola {honey}"`) and naive brace counting would
 * cut the object in half there.
 */
object AiJson {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
        coerceInputValues = true
    }

    /** Lenient shared parser; also used for schema decoding downstream. */
    fun parser(): Json = json

    /**
     * Extracts the first complete JSON object or array from arbitrary text.
     *
     * @return the JSON text, or null when the input contains no balanced value.
     */
    fun extract(raw: String?): String? {
        val text = raw?.trim()
        if (text.isNullOrEmpty()) return null

        // Fast path: the whole payload is already JSON.
        if (parses(text)) return text

        val stripped = stripFences(text)
        if (stripped != text && parses(stripped)) return stripped

        return outermostValue(stripped)
    }

    /**
     * Removes markdown code fences.
     *
     * ```` ```json\n{...}\n``` ```` becomes `{...}`. A fence in the middle of prose
     * is handled by taking the first fenced block, which is what a model means
     * when it fences only the payload.
     */
    fun stripFences(text: String): String {
        val trimmed = text.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val withoutOpen = trimmed.removePrefix("```")
        // Drop the language tag on the opening fence line.
        val body = withoutOpen.substringAfter('\n', missingDelimiterValue = withoutOpen)
        val close = body.indexOf("```")
        return if (close >= 0) body.substring(0, close).trim() else body.trim()
    }

    /** Parses an extracted payload into a [JsonElement], or null. */
    fun element(raw: String?): JsonElement? {
        val extracted = extract(raw) ?: return null
        return try {
            json.parseToJsonElement(extracted)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /**
     * Finds the list of objects inside a payload that may be either a bare array
     * or an object wrapping one (`{"items": [...]}`).
     *
     * Returning an empty list rather than throwing is deliberate: a model that
     * answers `{"error": "..."}` should produce "nothing recognised", which the
     * UI already renders as a fallback, not an exception.
     */
    fun objectList(raw: String?, knownKeys: List<String> = listOf("items", "foods", "results")): List<JsonObject> {
        val element = element(raw) ?: return emptyList()
        return objectsOf(element, knownKeys)
    }

    private fun objectsOf(element: JsonElement, knownKeys: List<String>): List<JsonObject> =
        when (element) {
            is JsonArray -> element.filterIsInstance<JsonObject>()
            is JsonObject -> {
                knownKeys.firstNotNullOfOrNull { key ->
                    (element[key] as? JsonArray)?.filterIsInstance<JsonObject>()?.takeIf { it.isNotEmpty() }
                } ?: listOf(element)
            }
            else -> emptyList()
        }

    private fun parses(text: String): Boolean = runCatching {
        json.parseToJsonElement(text)
    }.isSuccess

    /**
     * Scans for the first balanced `{...}` or `[...]`, respecting string content
     * and backslash escapes inside strings.
     */
    private fun outermostValue(text: String): String? {
        val start = text.indexOfFirst { it == '{' || it == '[' }
        if (start < 0) return null
        val opening = text[start]
        val closing = if (opening == '{') '}' else ']'

        var depth = 0
        var inString = false
        var escaped = false
        for (index in start until text.length) {
            val ch = text[index]
            when {
                escaped -> escaped = false
                ch == '\\' && inString -> escaped = true
                ch == '"' -> inString = !inString
                inString -> Unit
                ch == opening -> depth++
                ch == closing -> {
                    depth--
                    if (depth == 0) return text.substring(start, index + 1)
                }
            }
        }
        return null
    }
}

/**
 * A nutrition value a model reported but we could not confirm locally.
 *
 * Every field is optional because a model asked for "fallback macros" will
 * sometimes only know the calories. Nothing here is trusted as a food row —
 * these numbers only prefill an editable review sheet, and the UI labels them as
 * *Estimated*.
 */
data class AiEstimatedMacros(
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
) {
    val isEmpty: Boolean
        get() = kcal == null && proteinG == null && carbsG == null && fatG == null

    /** Energy implied by the macros, for the case where kcal was omitted. */
    val derivedKcal: Double
        get() = kcal ?: (
            (proteinG ?: 0.0) * 4.0 +
                (carbsG ?: 0.0) * 4.0 +
                (fatG ?: 0.0) * 9.0
            )
}

/** A trimmed nutrient table for a label reference or estimate. */
data class AiNutrientReference(
    val name: String,
    val servingGrams: Double? = null,
    val nutrientsPer100g: com.voidstack.fitness.domain.model.Nutrients? = null,
)

/**
 * One editable draft item produced by any AI path.
 *
 * [localMatch] is filled in by the caller after local FTS4 lookup, never by the
 * model: the AI's only job is to say *what* and *how much*, and the local
 * database remains the source of truth for nutrition. [estimated] is populated
 * only when no local match exists, and the review sheet renders those rows with
 * an "Estimated" badge.
 */
data class AiFoodDraft(
    val query: String,
    val grams: Double,
    val mealHint: String? = null,
    val fallback: AiEstimatedMacros = AiEstimatedMacros(),
    /** True when these numbers came from the model rather than the local DB. */
    val estimated: Boolean = false,
) {
    val displayGrams: Double get() = grams.coerceIn(1.0, 10_000.0)
}

/**
 * Result of parsing a model's food breakdown.
 *
 * [notice] carries a short, honest sentence the UI can show when the model
 * needed repair (prose around the JSON, a missing field, etc.). Silent success
 * is preferable, but a "the model's answer was partially unreadable" hint is
 * better than pretending.
 */
data class AiFoodParse(
    val drafts: List<AiFoodDraft>,
    val notice: String? = null,
) {
    val isEmpty: Boolean get() = drafts.isEmpty()
}
