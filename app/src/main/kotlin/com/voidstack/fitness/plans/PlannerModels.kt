package com.voidstack.fitness.plans

import com.voidstack.fitness.domain.plan.DietPreference
import com.voidstack.fitness.domain.plan.MealPlan
import com.voidstack.fitness.domain.plan.MealSlot
import com.voidstack.fitness.domain.plan.PlanDay
import com.voidstack.fitness.domain.plan.PlanRecipe
import com.voidstack.fitness.domain.plan.PlanTag
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/** Filters and planner options chosen in the Preferences sheet. */
data class PlannerPreferences(
    val diet: DietPreference = DietPreference.OMNIVORE,
    /** HIGH_PROTEIN / LOW_CARB selectable as first-class "diet styles". */
    val requiredTags: Set<PlanTag> = emptySet(),
    val excludedAllergens: Set<String> = emptySet(),
    val maxPrepMinutes: Int? = null,
    val slots: Set<MealSlot> = MealSlot.entries.toSet(),
    val mealPrep: Boolean = false,
    val batchDays: Int = 3,
) {
    /** Slot order is always the canonical breakfast→snack order. */
    val orderedSlots: List<MealSlot>
        get() = MealSlot.entries.filter { it in slots }

    companion object {
        val ALLERGENS = listOf("dairy", "gluten", "nuts", "soy", "eggs", "fish")
        val STYLES = listOf(
            "Omnivore",
            "Vegetarian",
            "Eggitarian",
            "Vegan",
            "High-Protein",
            "Low-Carb",
        )
    }
}

/** A persisted week, decoded for the UI. */
data class PlannerWeek(
    val id: String,
    val weekStart: LocalDate,
    val days: List<PlanDay>,
    val feasibility: MealPlan.Feasibility,
    val notes: List<String>,
    val diet: DietPreference,
    val createdAt: Long,
) {
    val isPartial: Boolean get() = feasibility == MealPlan.Feasibility.PARTIAL
    val hasWarnings: Boolean get() = isPartial || notes.isNotEmpty()
}

/** One batch-cook instruction derived from the plan. */
data class PrepBatch(
    val recipeName: String,
    val servings: Double,
    val prepOn: LocalDate,
    val windowStart: LocalDate,
    val windowEnd: LocalDate,
) {
    val windowLabel: String
        get() = if (windowStart == windowEnd) {
            windowStart.shortLabel()
        } else {
            "${windowStart.shortLabel()}–${windowEnd.shortLabel()}"
        }
}

/** A planned slot the user asked to log; used by the duplicate-log dialog. */
data class LogTarget(
    val dayIndex: Int,
    val slot: MealSlot,
    val recipeName: String,
)

/** Bottom-sheet state for swapping or assigning one slot. */
data class SlotEditorState(
    val dayIndex: Int,
    val slot: MealSlot,
    val currentRecipeId: String?,
    val currentServings: Double,
    val candidates: List<PlanRecipe> = emptyList(),
    val loading: Boolean = true,
)

/** Which hub page is showing. Kept in the ViewModel so tests can drive it. */
enum class PlansTab(val label: String) {
    MEAL_PLAN("Meal Plan"),
    GROCERY("Grocery List"),
    RECIPES("Recipes"),
    SAVED_MEALS("Saved Meals"),
}

/** Monday-based week start. */
fun weekStartOf(date: LocalDate): LocalDate =
    date.plus(-date.dayOfWeek.ordinal, DateTimeUnit.DAY)

fun weekDates(weekStart: LocalDate, days: Int = 7): List<LocalDate> =
    (0 until days).map { weekStart.plus(it, DateTimeUnit.DAY) }

/** Stable key for "this planned recipe was logged on this day and meal". */
fun loggedSlotKey(
    weekStart: LocalDate,
    dayIndex: Int,
    slot: MealSlot,
    recipeId: String,
): String {
    val date = weekStart.plus(dayIndex, DateTimeUnit.DAY)
    return "${date.toEpochDays()}|${slot.label}|$recipeId"
}

internal fun LocalDate.shortLabel(): String {
    val month = month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }
    return "$month ${dayOfMonth}"
}
