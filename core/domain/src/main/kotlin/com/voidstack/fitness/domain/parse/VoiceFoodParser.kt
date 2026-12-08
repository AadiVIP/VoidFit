package com.voidstack.fitness.domain.parse

import com.voidstack.fitness.domain.calc.Dimension
import com.voidstack.fitness.domain.calc.FoodUnit
import com.voidstack.fitness.domain.calc.UnitConverter
import kotlin.math.roundToInt

/**
 * One parsed food mention from free text: "200g boiled rice", "2 eggs",
 * "a cup of coffee".
 */
data class ParsedFoodMention(
    val rawText: String,
    val query: String,
    val quantity: Double?,
    val unit: FoodUnit?,
    val mealHint: String?,
    val startIndex: Int,
    val endIndex: Int,
    val grams: Double? = null,
) {
    val hasQuantity: Boolean get() = quantity != null && quantity > 0

    val displayQuantity: String
        get() = when {
            quantity == null -> ""
            unit != null -> "${formatNumber(quantity)} ${unit.symbol}"
            else -> formatNumber(quantity)
        }
}

internal object NumberWords {
    private val words = mapOf(
        "a" to 1.0, "an" to 1.0, "one" to 1.0, "two" to 2.0, "three" to 3.0,
        "four" to 4.0, "five" to 5.0, "six" to 6.0, "seven" to 7.0, "eight" to 8.0,
        "nine" to 9.0, "ten" to 10.0, "eleven" to 11.0, "twelve" to 12.0,
        "half" to 0.5, "quarter" to 0.25, "third" to 0.3333333,
        "couple" to 2.0, "few" to 3.0, "dozen" to 12.0,
    )

    fun parse(token: String): Double? = words[token.lowercase()]

    val all: Set<String> get() = words.keys
}

/**
 * Deterministic natural-language food parser. No AI, no network.
 *
 * Parses utterances like:
 *   "200g boiled rice and 2 eggs"
 *   "1,5 cups milk"
 *   "half avocado"
 *   "3 slices of bread for breakfast"
 *   "2 x 100g chicken"
 *
 * Token-based rather than one giant regex: each segment is split into a leading
 * quantity, an optional unit, and the remaining food phrase. A token is only
 * treated as a unit when it is a real unit word, so "3 eggs" keeps "eggs" in the
 * query instead of swallowing it as an unknown unit.
 */
object VoiceFoodParser {

    private val MEAL_HINTS = listOf(
        "breakfast", "lunch", "dinner", "snack", "snacks", "brunch",
        "pre-workout", "post-workout", "supper", "elevenses",
    )

    /** Words that belong to neither quantity nor food. */
    private val FILLER_WORDS = setOf(
        "of", "some", "my", "the", "a", "an", "and", "plus", "with", "for", "at",
    )

    private val LEADING_VERB = Regex(
        """^(?:i\s+(?:just\s+)?(?:ate|had|drank|consumed|logged)|i've\s+had|ate|had|drank|log|add|record)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val SEPARATOR = Regex("""\s*(?:,|;|\band\b|\bplus\b|\bwith\b|\balong\s+with\b|\+)\s*""", RegexOption.IGNORE_CASE)

    /**
     * Split on separators, but never between digits ("1,5 cups").
     */
    private fun splitSegments(text: String): List<String> {
        val out = mutableListOf<String>()
        var depthText = StringBuilder()
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            val isDigitComma = ch == ',' &&
                i > 0 && text[i - 1].isDigit() &&
                i + 1 < text.length && text[i + 1].isDigit()
            if (isDigitComma) {
                depthText.append(ch)
                i++
                continue
            }
            if (ch == ',' || ch == ';') {
                out += depthText.toString()
                depthText = StringBuilder()
                i++
                continue
            }
            depthText.append(ch)
            i++
        }
        out += depthText.toString()

        // Further split on word separators.
        return out.flatMap { part ->
            part.split(Regex("""\s+(?:and|plus|with|along\s+with)\s+|\s+\+\s+""", RegexOption.IGNORE_CASE))
        }.map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun parse(input: String): List<ParsedFoodMention> {
        var cleaned = input.trim()
        cleaned = LEADING_VERB.replace(cleaned, "").trim()
        if (cleaned.isEmpty()) return emptyList()

        val globalMealHint = detectMealHint(cleaned)
        val mentions = mutableListOf<ParsedFoodMention>()

        for (segment in splitSegments(cleaned)) {
            val mention = parseSegment(
                raw = segment,
                inheritedMeal = detectMealHint(segment) ?: globalMealHint,
            ) ?: continue
            mentions += mention
        }
        return mentions
    }

    private fun parseSegment(raw: String, inheritedMeal: String?): ParsedFoodMention? {
        val original = raw.trim()
        if (original.isEmpty()) return null

        // Strip meal hints and their prepositions from the searchable text.
        var text = original
        MEAL_HINTS.forEach { hint ->
            text = text.replace(
                Regex("""\b(?:for|at|during)?\s*${Regex.escape(hint)}\b""", RegexOption.IGNORE_CASE),
                " ",
            )
        }
        text = text.replace(Regex("""\s+"""), " ").trim().trimEnd('.', '!', '?')
        if (text.isEmpty()) return null

        val tokens = text.split(' ').filter { it.isNotBlank() }.toMutableList()
        if (tokens.isEmpty()) return null

        var quantity: Double? = null
        var unit: FoodUnit? = null

        // "2 x 100g" notation.
        val timesMatch = Regex("""^(\d+)\s*[x×]\s*(\d+(?:[.,]\d+)?)\s*(g|ml|kg|l|oz)\b""", RegexOption.IGNORE_CASE)
            .find(text)
        if (timesMatch != null) {
            val count = timesMatch.groupValues[1].replace(',', '.').toDoubleOrNull() ?: 1.0
            val each = timesMatch.groupValues[2].replace(',', '.').toDoubleOrNull() ?: 0.0
            val u = FoodUnit.parse(timesMatch.groupValues[3])
            val rest = text.substring(timesMatch.range.last + 1).trim()
            val query = cleanQuery(rest)
            if (query.isEmpty()) return null
            val qty = count * each
            return ParsedFoodMention(
                rawText = original,
                query = query,
                quantity = qty,
                unit = u,
                mealHint = inheritedMeal,
                startIndex = 0,
                endIndex = original.length,
                grams = u?.let { UnitConverter.toGrams(qty, it).grams },
            )
        }

        // Leading quantity token.
        val firstToken = tokens.first()
        var parsedQty = parseQuantityToken(firstToken)
        var inlineUnit: FoodUnit? = null

        // "200g" / "150ml" arrive as a single attached token.
        if (parsedQty == null) {
            Regex("""^(\d+(?:[.,]\d+)?)([a-zA-Z]+)$""").find(firstToken)?.let { m ->
                val candidateUnit = FoodUnit.parse(m.groupValues[2])
                if (candidateUnit != null) {
                    parsedQty = m.groupValues[1].replace(',', '.').toDoubleOrNull()
                    inlineUnit = candidateUnit
                }
            }
        }

        if (parsedQty != null) {
            quantity = parsedQty
            tokens.removeAt(0)
            unit = inlineUnit
            // "half a cup" -> drop the article.
            if (tokens.isNotEmpty() && tokens.first().lowercase() in setOf("a", "an", "of")) {
                tokens.removeAt(0)
            }
            // Optional unit directly after the quantity.
            if (unit == null && tokens.isNotEmpty()) {
                val candidateUnit = FoodUnit.parse(tokens.first())
                if (candidateUnit != null) {
                    unit = candidateUnit
                    tokens.removeAt(0)
                    if (tokens.isNotEmpty() && tokens.first().lowercase() == "of") tokens.removeAt(0)
                }
            }
        }

        val query = cleanQuery(tokens.joinToString(" "))
        if (query.isEmpty()) {
            // A bare quantity with no food is not a loggable mention.
            return null
        }

        val grams = when {
            quantity == null -> null
            unit != null && unit.dimension == Dimension.MASS ->
                UnitConverter.toGrams(quantity, unit).grams
            else -> null
        }

        return ParsedFoodMention(
            rawText = original,
            query = query,
            quantity = quantity,
            unit = unit,
            mealHint = inheritedMeal,
            startIndex = 0,
            endIndex = original.length,
            grams = grams,
        )
    }

    /** Removes filler words and normalises whitespace. */
    private fun cleanQuery(text: String): String = text
        .split(' ')
        .map { it.trim() }
        .filter { it.isNotEmpty() && it.lowercase() !in FILLER_WORDS }
        .joinToString(" ")
        .trim()

    /**
     * Recognises plain numbers, comma/dot decimals, fractions, mixed numbers and
     * spelled-out quantities.
     */
    private fun parseQuantityToken(token: String): Double? {
        val t = token.trim().trimEnd('.', '!', '?')
        if (t.isEmpty()) return null

        // Fraction: 1/2
        if (t.matches(Regex("""\d+/\d+"""))) {
            val (n, d) = t.split('/').map { it.toDouble() }
            return if (d == 0.0) null else n / d
        }
        // Decimal with dot or comma.
        Regex("""^\d+[.,]\d+$""").find(t)?.let {
            return t.replace(',', '.').toDoubleOrNull()
        }
        // Whole number.
        t.toIntOrNull()?.let { return it.toDouble() }
        // Ambient number word ("two", "half", "dozen").
        return NumberWords.parse(t)
    }

    private fun detectMealHint(text: String): String? {
        val lower = text.lowercase()
        val found = MEAL_HINTS.firstOrNull { h ->
            Regex("""\b${Regex.escape(h)}\b""").containsMatchIn(lower)
        } ?: return null
        return normalizeMeal(found)
    }

    fun detectMeal(input: String): String? = detectMealHint(input)

    fun normalizeMeal(raw: String): String = when (raw.lowercase()) {
        "breakfast", "brekkie" -> "Breakfast"
        "lunch", "brunch" -> "Lunch"
        "dinner", "supper" -> "Dinner"
        "snack", "snacks", "elevenses" -> "Snacks"
        "pre-workout" -> "Pre-Workout"
        "post-workout" -> "Post-Workout"
        else -> raw.replaceFirstChar { it.uppercase() }
    }

    /**
     * Serving multiplier for a mention once the food's base serving weight (and
     * optional per-count gram weight) is known.
     */
    fun multiplierFor(
        mention: ParsedFoodMention,
        baseServingGrams: Double,
        gramsPerCount: Double? = null,
    ): Double? {
        if (baseServingGrams <= 0) return null
        val qty = mention.quantity ?: return null
        return when {
            mention.unit == null && gramsPerCount != null -> (qty * gramsPerCount) / baseServingGrams
            mention.unit == null -> qty
            mention.unit.dimension == Dimension.MASS ->
                UnitConverter.toGrams(qty, mention.unit).grams / baseServingGrams
            mention.unit.dimension == Dimension.COUNT ->
                gramsPerCount?.let { (qty * it) / baseServingGrams } ?: qty
            else -> UnitConverter.toGrams(qty, mention.unit).grams / baseServingGrams
        }
    }
}

internal fun formatNumber(value: Double): String =
    if (value == value.roundToInt().toDouble()) value.roundToInt().toString()
    else "%.2f".format(value).trimEnd('0').trimEnd('.')
