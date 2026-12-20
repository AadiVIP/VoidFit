package com.voidstack.fitness.ui.components

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** The pure text rules behind every numeric field. */
class NumericInputTest {

    @Test
    fun `integer filter strips non-digits and caps length`() {
        assertThat(NumericInput.filterInteger("1a8", maxDigits = 3)).isEqualTo("18")
        assertThat(NumericInput.filterInteger("1834", maxDigits = 3)).isEqualTo("183")
        assertThat(NumericInput.filterInteger("", maxDigits = 3)).isEmpty()
        assertThat(NumericInput.filterInteger("-5", maxDigits = 3)).isEqualTo("5")
    }

    @Test
    fun `decimal filter accepts one dot, a trailing dot and a comma separator`() {
        assertThat(NumericInput.filterDecimal("70.", maxIntegerDigits = 3, maxDecimals = 1))
            .isEqualTo("70.")
        assertThat(NumericInput.filterDecimal("70,5", maxIntegerDigits = 3, maxDecimals = 1))
            .isEqualTo("70.5")
        assertThat(NumericInput.filterDecimal("12.3.4", maxIntegerDigits = 5, maxDecimals = 2))
            .isEqualTo("12.34")
        assertThat(NumericInput.filterDecimal("abc", maxIntegerDigits = 3, maxDecimals = 1))
            .isEmpty()
    }

    @Test
    fun `decimal filter caps integer and fractional digits`() {
        assertThat(NumericInput.filterDecimal("1234", maxIntegerDigits = 3, maxDecimals = 1))
            .isEqualTo("123")
        assertThat(NumericInput.filterDecimal("8.12345", maxIntegerDigits = 2, maxDecimals = 2))
            .isEqualTo("8.12")
    }

    @Test
    fun `parsing treats empty and lone dot as not yet a number`() {
        assertThat("".toDecimalOrNull()).isNull()
        assertThat(".".toDecimalOrNull()).isNull()
        assertThat("70.".toDecimalOrNull()).isEqualTo(70.0)
        assertThat("70.5".toDecimalOrNull()).isEqualTo(70.5)
    }

    @Test
    fun `format trims trailing zeros and never emits a locale comma`() {
        assertThat(NumericInput.format(70.0, 1)).isEqualTo("70")
        assertThat(NumericInput.format(66.9, 1)).isEqualTo("66.9")
        assertThat(NumericInput.format(72.5747792, 1)).isEqualTo("72.6")
        assertThat(NumericInput.format(154.32358, 1)).isEqualTo("154.3")
    }
}
