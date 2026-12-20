package com.voidstack.fitness.ui

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.catalog.CustomFoodState
import com.voidstack.fitness.catalog.IngredientLine
import com.voidstack.fitness.catalog.RecipeBuilderState
import com.voidstack.fitness.diary.DayGoalsState
import com.voidstack.fitness.exercise.ExerciseState
import com.voidstack.fitness.food.FoodDetailState
import com.voidstack.fitness.food.PortionMode
import com.voidstack.fitness.measure.MeasurementDraft
import com.voidstack.fitness.measure.MeasurementsState
import com.voidstack.fitness.tracking.WeightState
import kotlinx.datetime.LocalDate
import org.junit.Test

/**
 * Validation for every audited numeric state, without a screen in the way.
 *
 * Each one checks the same contract as onboarding: an out-of-range draft is kept
 * verbatim, an error message explains it, and the save/log flag is false.
 */
class NumericValidationStatesTest {

    private val date = LocalDate(2026, 12, 21)

    @Test
    fun `weight draft is kept and flagged when out of range`() {
        val bad = WeightState(date = date, weightInput = "900")
        assertThat(bad.weightInput).isEqualTo("900")
        assertThat(bad.weightError).isNotNull()
        assertThat(bad.canSave).isFalse()

        val ok = bad.copy(weightInput = "70.")
        assertThat(ok.weightKg).isEqualTo(70.0)
        assertThat(ok.weightError).isNull()
        assertThat(ok.canSave).isTrue()

        val badFat = ok.copy(bodyFatInput = "90")
        assertThat(badFat.bodyFatInput).isEqualTo("90")
        assertThat(badFat.bodyFatError).isNotNull()
        assertThat(badFat.canSave).isFalse()
    }

    @Test
    fun `body fat draft is kept and flagged when out of range`() {
        val bad = MeasurementsState(draft = MeasurementDraft(bodyFat = "90"))
        assertThat(bad.draft.bodyFat).isEqualTo("90")
        assertThat(bad.bodyFatError).isNotNull()
        assertThat(bad.canSave).isFalse()

        val nonNumeric = MeasurementsState(draft = MeasurementDraft(neck = "."))
        assertThat(nonNumeric.draft.neck).isEqualTo(".")
        assertThat(nonNumeric.fieldError(".")).isNotNull()
        assertThat(nonNumeric.canSave).isFalse()
    }

    @Test
    fun `day goal drafts are kept and flagged when out of range`() {
        val bad = DayGoalsState(date = date, calories = "99")
        assertThat(bad.calories).isEqualTo("99")
        assertThat(bad.caloriesError).isNotNull()
        assertThat(bad.canSave).isFalse()

        val badMacro = DayGoalsState(date = date, calories = "2000", protein = "9000")
        assertThat(badMacro.proteinError).isNotNull()
        assertThat(badMacro.canSave).isFalse()

        val ok = bad.copy(calories = "2000")
        assertThat(ok.caloriesError).isNull()
        assertThat(ok.canSave).isTrue()
    }

    @Test
    fun `custom food serving and calorie drafts are kept and flagged`() {
        val badServing = CustomFoodState(name = "Dal", servingGrams = "0", calories = "100")
        assertThat(badServing.servingGrams).isEqualTo("0")
        assertThat(badServing.servingGramsError).isNotNull()
        assertThat(badServing.canSave).isFalse()

        val badCalories = CustomFoodState(name = "Dal", servingGrams = "100", calories = ".")
        assertThat(badCalories.calories).isEqualTo(".")
        assertThat(badCalories.caloriesError).isNotNull()
        assertThat(badCalories.canSave).isFalse()

        val ok = CustomFoodState(name = "Dal", servingGrams = "100", calories = "120")
        assertThat(ok.canSave).isTrue()
    }

    @Test
    fun `recipe drafts are kept and flagged when out of range`() {
        val line = IngredientLine(
            key = "k",
            foodId = "f",
            name = "Rice",
            gramsText = "0",
            per100g = com.voidstack.fitness.domain.model.Nutrients.EMPTY,
            caloriesPer100g = 130.0,
        )
        val bad = RecipeBuilderState(
            name = "Khichdi",
            servingsText = "0",
            ingredients = listOf(line),
        )
        assertThat(bad.servingsText).isEqualTo("0")
        assertThat(bad.servingsError).isNotNull()
        assertThat(line.gramsError).isNotNull()
        assertThat(bad.canSave).isFalse()

        val ok = bad.copy(
            servingsText = "4",
            ingredients = listOf(line.copy(gramsText = "200")),
        )
        assertThat(ok.servingsError).isNull()
        assertThat(ok.canSave).isTrue()
    }

    @Test
    fun `exercise drafts are kept and flagged when out of range`() {
        val bad = ExerciseState(date = date, cardioMinutes = "9999")
        assertThat(bad.cardioMinutes).isEqualTo("9999")
        assertThat(bad.cardioMinutesError).isNotNull()
        assertThat(bad.canLogCardio).isFalse()

        val badReps = ExerciseState(date = date, strengthReps = "500")
        assertThat(badReps.strengthReps).isEqualTo("500")
        assertThat(badReps.strengthRepsError).isNotNull()

        val badMinutes = ExerciseState(date = date, strengthMinutes = "0")
        assertThat(badMinutes.strengthMinutesError).isNotNull()
    }

    @Test
    fun `food detail portion drafts are kept and flagged per mode`() {
        val servings = FoodDetailState(date = date, mode = PortionMode.SERVINGS, servingsInput = "0")
        assertThat(servings.servingsInput).isEqualTo("0")
        assertThat(servings.amountError).isNotNull()

        val grams = FoodDetailState(date = date, mode = PortionMode.GRAMS, gramsInput = "0")
        assertThat(grams.gramsInput).isEqualTo("0")
        assertThat(grams.amountError).isNotNull()

        val pieces = FoodDetailState(date = date, mode = PortionMode.UNITS, unitsInput = "999")
        assertThat(pieces.unitsInput).isEqualTo("999")
        assertThat(pieces.amountError).isNotNull()

        val blank = FoodDetailState(date = date, mode = PortionMode.GRAMS, gramsInput = "")
        assertThat(blank.gramsInput).isEmpty()
        assertThat(blank.amountError).isNotNull()
    }
}
