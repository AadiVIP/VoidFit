package com.voidstack.fitness.ui.components

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import java.util.Locale

/**
 * Text helpers for numeric fields.
 *
 * The rule these exist to enforce: a numeric field's value is a *string the user
 * is editing*, not a number. Parsing and range-checking happen alongside it and
 * only ever produce an error message — they must never rewrite what is in the
 * box while it is being typed.
 *
 * That is the difference between a field where backspacing "18" → "1" works and
 * one where the moment you delete a digit the state clamps "1" back to "13".
 */
object NumericInput {

    /** Digits only, at most [maxDigits] characters. Empty is always allowed. */
    fun filterInteger(raw: String, maxDigits: Int = 5): String =
        raw.filter(Char::isDigit).take(maxDigits)

    /**
     * Digits plus at most one decimal point.
     *
     * A trailing `.` is kept on purpose: `"70."` is a legitimate intermediate on
     * the way to `"70.5"`, and silently eating the dot makes decimals impossible
     * to type on some keyboards. A comma is accepted as the separator too, since
     * several locales label the decimal key with a comma.
     */
    fun filterDecimal(
        raw: String,
        maxIntegerDigits: Int = 4,
        maxDecimals: Int = 2,
    ): String {
        val out = StringBuilder()
        var seenDot = false
        var intDigits = 0
        var fracDigits = 0
        for (ch in raw) {
            when {
                ch.isDigit() -> {
                    if (seenDot) {
                        if (fracDigits < maxDecimals) {
                            out.append(ch)
                            fracDigits++
                        }
                    } else if (intDigits < maxIntegerDigits) {
                        out.append(ch)
                        intDigits++
                    }
                }
                (ch == '.' || ch == ',') && !seenDot -> {
                    seenDot = true
                    out.append('.')
                }
            }
        }
        return out.toString()
    }

    /** Units-display form of a positive quantity, for prefilling a draft. */
    fun format(value: Double, decimals: Int = 1): String {
        if (!value.isFinite()) return ""
        val factor = Math.pow(10.0, decimals.toDouble())
        val rounded = Math.round(value * factor) / factor
        return if (rounded == rounded.toLong().toDouble()) {
            rounded.toLong().toString()
        } else {
            String.format(Locale.US, "%.${decimals}f", rounded)
                .trimEnd('0')
                .trimEnd('.')
        }
    }
}

/** The parsed value of a numeric draft, or null when it is not a number yet. */
fun String.toDecimalOrNull(): Double? {
    val trimmed = trim()
    if (trimmed.isEmpty() || trimmed == ".") return null
    return trimmed.toDoubleOrNull()?.takeIf { it.isFinite() }
}

/**
 * A Material 3 outlined numeric field with reactive error state.
 *
 * `isError` and `supportingText` are driven by the caller's validation, which
 * runs on the draft string — the field itself never clamps.
 */
@Composable
fun NumericTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    suffix: String? = null,
    placeholder: String? = null,
    keyboardType: KeyboardType = KeyboardType.Decimal,
    isError: Boolean = false,
    supportingText: String? = null,
    enabled: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        suffix = suffix?.let { s -> { Text(s) } },
        placeholder = placeholder?.let { p -> { Text(p) } },
        singleLine = true,
        enabled = enabled,
        isError = isError,
        supportingText = supportingText?.let { t -> { Text(t) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = modifier,
    )
}
