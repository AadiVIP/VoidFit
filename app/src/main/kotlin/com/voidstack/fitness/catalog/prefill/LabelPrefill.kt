package com.voidstack.fitness.catalog.prefill

import android.net.Uri
import com.voidstack.fitness.catalog.CustomFoodState
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.domain.parse.ParsedLabel

/**
 * An OCR scan carried from the label scanner into the custom-food form.
 *
 * It travels as a compact URL query string rather than a shared object because
 * navigation arguments are the only channel that survives process death. The
 * encoding is deliberately tiny (four decimals max) and every field is optional,
 * so a half-read label still produces a usable form.
 */
data class LabelPrefill(
    val calories: Double? = null,
    val protein: Double? = null,
    val carbs: Double? = null,
    val fat: Double? = null,
    val fiber: Double? = null,
    val sugar: Double? = null,
    val saturatedFat: Double? = null,
    val sodiumMg: Double? = null,
    val servingGrams: Double? = null,
    val servingRaw: String? = null,
    val confidence: Double = 0.0,
    val warnings: List<String> = emptyList(),
) {

    /** Seeds the editorial form, keeping the user in control of every value. */
    fun toState(): CustomFoodState {
        val grams = servingGrams?.takeIf { it > 0.0 } ?: 100.0
        val perServing = Nutrients(
            caloriesKcal = calories ?: 0.0,
            proteinG = protein ?: 0.0,
            carbsG = carbs ?: 0.0,
            fatG = fat ?: 0.0,
            fiberG = fiber ?: 0.0,
            sugarG = sugar ?: 0.0,
            saturatedFatG = saturatedFat ?: 0.0,
            sodiumMg = sodiumMg ?: 0.0,
        )
        // The scanner reports per-100 g; the form edits per serving. Convert so
        // the numbers the user sees match the weight they see.
        val view = perServing.forGrams(grams)
        return CustomFoodState(
            loaded = true,
            servingGrams = trim(grams),
            servingDescription = servingRaw.orEmpty(),
            calories = trim(view.caloriesKcal),
            protein = trim(view.proteinG),
            carbs = trim(view.carbsG),
            fat = trim(view.fatG),
            fiber = trim(view.fiberG),
            sugar = trim(view.sugarG),
            saturatedFat = trim(view.saturatedFatG),
            sodium = trim(view.sodiumMg),
            expandMicros = (sugar ?: 0.0) > 0.0 || (fiber ?: 0.0) > 0.0,
            prefillSource = "label",
            warnings = warnings,
        )
    }

    /** Serialises to a query-string value safe for a nav argument. */
    fun encode(): String = buildString {
        append("v=1")
        fun put(key: String, value: Double?) {
            if (value != null && !value.isNaN()) append("&").append(key).append("=").append(fmt(value))
        }
        put("cal", calories)
        put("p", protein)
        put("c", carbs)
        put("f", fat)
        put("fib", fiber)
        put("sug", sugar)
        put("sat", saturatedFat)
        put("na", sodiumMg)
        put("g", servingGrams)
        put("conf", confidence)
        if (!servingRaw.isNullOrBlank()) {
            append("&raw=").append(Uri.encode(servingRaw))
        }
        if (warnings.isNotEmpty()) {
            append("&warn=").append(Uri.encode(warnings.joinToString("|")))
        }
    }.let(Uri::encode)

    companion object {

        /** Decodes a value produced by [encode]; never throws. */
        fun decode(raw: String): LabelPrefill? {
            val decoded = runCatching { Uri.decode(raw) }.getOrNull() ?: return null
            if (!decoded.startsWith("v=1")) return null
            val params = decoded.split('&').mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) null else pair.substring(0, idx) to pair.substring(idx + 1)
            }.toMap()
            fun num(key: String): Double? = params[key]?.toDoubleOrNull()
            val calories = num("cal")
            // A scan with no calories is not worth prefilling anything.
            if (calories == null) return null
            val warnings = params["warn"]
                ?.let { runCatching { Uri.decode(it) }.getOrNull() }
                ?.split('|')
                ?.filter { it.isNotBlank() }
                ?: emptyList()
            return LabelPrefill(
                calories = calories,
                protein = num("p"),
                carbs = num("c"),
                fat = num("f"),
                fiber = num("fib"),
                sugar = num("sug"),
                saturatedFat = num("sat"),
                sodiumMg = num("na"),
                servingGrams = num("g"),
                servingRaw = params["raw"]?.let { runCatching { Uri.decode(it) }.getOrNull() },
                confidence = num("conf") ?: 0.0,
                warnings = warnings,
            )
        }

        /**
         * Builds a prefill from a parser result.
         *
         * Prefers the per-100 g payload because that is what the food table
         * stores; falls back to a per-serving payload adjusted by the label's
         * serving weight when the label only printed a serving column.
         */
        fun fromParsedLabel(label: ParsedLabel): LabelPrefill? {
            val grams = label.servingSizeGrams?.takeIf { it > 0.0 }
            val per100 = label.nutrientsPer100g
                ?: label.nutrientsPerServing?.let { serving ->
                    grams?.let { g -> serving.per100Grams(g) }
                }
                ?: return null
            return LabelPrefill(
                calories = per100.caloriesKcal,
                protein = per100.proteinG,
                carbs = per100.carbsG,
                fat = per100.fatG,
                fiber = per100.fiberG,
                sugar = per100.sugarG,
                saturatedFat = per100.saturatedFatG,
                sodiumMg = per100.sodiumMg,
                servingGrams = grams ?: 100.0,
                servingRaw = label.servingSizeRaw,
                confidence = label.confidence,
                warnings = label.warnings,
            )
        }

        private fun trim(value: Double): String =
            if (value == value.toLong().toDouble()) value.toLong().toString()
            else "%.2f".format(value)

        private fun fmt(value: Double): String = "%.4f".format(value).trimEnd('0').trimEnd('.')
    }
}
