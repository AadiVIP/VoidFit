package com.voidstack.fitness.database.mapper

import com.voidstack.fitness.database.entity.GroceryItemEntity
import com.voidstack.fitness.database.entity.MealPlanEntity
import com.voidstack.fitness.database.entity.RecipeEntity
import com.voidstack.fitness.database.entity.RecipeIngredientEntity
import com.voidstack.fitness.database.entity.NutrientColumns
import com.voidstack.fitness.domain.calc.FoodUnit
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.domain.plan.DietPreference
import com.voidstack.fitness.domain.plan.GroceryLine
import com.voidstack.fitness.domain.plan.MealSlot
import com.voidstack.fitness.domain.plan.PlanDay
import com.voidstack.fitness.domain.plan.PlanRecipe
import com.voidstack.fitness.domain.plan.PlanTag
import com.voidstack.fitness.domain.plan.PlannedMeal
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** A recipe as the app edits it: metadata plus ordered ingredient lines. */
data class RecipeModel(
    val id: String,
    val name: String,
    val description: String?,
    val servings: Int,
    val rawTotalGrams: Double,
    val cookedYieldGrams: Double,
    val servingGrams: Double,
    val perServing: Nutrients,
    val prepMinutes: Int,
    val dietTags: Set<DietPreference>,
    val planTags: Set<PlanTag>,
    val allergens: Set<String>,
    val mealSlots: Set<MealSlot>,
    val isUserCreated: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
)

data class RecipeIngredientModel(
    val id: String,
    val recipeId: String,
    val foodId: String?,
    val name: String,
    val amount: Double,
    val unit: FoodUnit,
    val gramsResolved: Double,
    val notes: String?,
    val position: Int,
    val isOptional: Boolean,
    val aisle: String,
)

object RecipeMapper {

    fun toEntity(model: RecipeModel): RecipeEntity = RecipeEntity(
        id = model.id,
        name = model.name,
        nameNormalized = FoodMapper.normalizeName(model.name),
        description = model.description,
        servings = model.servings.coerceAtLeast(1),
        rawTotalGrams = model.rawTotalGrams,
        cookedYieldGrams = model.cookedYieldGrams,
        servingGrams = model.servingGrams,
        perServing = NutrientColumns.from(model.perServing),
        prepMinutes = model.prepMinutes,
        dietTags = joinTokens(model.dietTags.map { it.name }),
        planTags = joinTokens(model.planTags.map { it.name }),
        allergens = joinTokens(model.allergens),
        mealSlots = joinTokens(model.mealSlots.map { it.name }),
        isUserCreated = model.isUserCreated,
        createdAt = model.createdAt,
        updatedAt = model.updatedAt,
    )

    fun toModel(entity: RecipeEntity): RecipeModel = RecipeModel(
        id = entity.id,
        name = entity.name,
        description = entity.description,
        servings = entity.servings,
        rawTotalGrams = entity.rawTotalGrams,
        cookedYieldGrams = entity.cookedYieldGrams,
        servingGrams = entity.servingGrams,
        perServing = entity.perServing.toDomain(),
        prepMinutes = entity.prepMinutes,
        dietTags = splitTokens(entity.dietTags).mapNotNull { enumOrNull<DietPreference>(it) }.toSet(),
        planTags = splitTokens(entity.planTags).mapNotNull { enumOrNull<PlanTag>(it) }.toSet(),
        allergens = splitTokens(entity.allergens).toSet(),
        mealSlots = splitTokens(entity.mealSlots).mapNotNull { enumOrNull<MealSlot>(it) }
            .toSet()
            .ifEmpty { setOf(MealSlot.LUNCH, MealSlot.DINNER) },
        isUserCreated = entity.isUserCreated,
        createdAt = entity.createdAt,
        updatedAt = entity.updatedAt,
    )

    /** Projection into the planner's recipe shape. */
    fun toPlanRecipe(model: RecipeModel): PlanRecipe = PlanRecipe(
        id = model.id,
        name = model.name,
        perServing = model.perServing,
        servingGrams = model.servingGrams,
        prepMinutes = model.prepMinutes,
        dietTags = model.dietTags,
        tags = model.planTags,
        allergens = model.allergens,
        meals = model.mealSlots,
    )

    fun ingredientToEntity(model: RecipeIngredientModel): RecipeIngredientEntity =
        RecipeIngredientEntity(
            id = model.id,
            recipeId = model.recipeId,
            foodId = model.foodId,
            name = model.name,
            amount = model.amount,
            unit = model.unit.name,
            gramsResolved = model.gramsResolved,
            notes = model.notes,
            position = model.position,
            isOptional = model.isOptional,
            aisle = model.aisle,
        )

    fun ingredientToModel(entity: RecipeIngredientEntity): RecipeIngredientModel =
        RecipeIngredientModel(
            id = entity.id,
            recipeId = entity.recipeId,
            foodId = entity.foodId,
            name = entity.name,
            amount = entity.amount,
            // Unknown unit strings degrade to grams rather than failing the row.
            unit = FoodUnit.parse(entity.unit) ?: FoodUnit.GRAM,
            gramsResolved = entity.gramsResolved,
            notes = entity.notes,
            position = entity.position,
            isOptional = entity.isOptional,
            aisle = entity.aisle,
        )
}

/** Per-day breakdown persisted inside [MealPlanEntity.planJson]. */
@Serializable
data class StoredPlanDay(
    val dayIndex: Int,
    val meals: List<StoredPlanMeal> = emptyList(),
    val totals: StoredNutrients = StoredNutrients(),
    val calorieTarget: Double = 0.0,
    val proteinTarget: Double = 0.0,
    val carbTarget: Double = 0.0,
    val fatTarget: Double = 0.0,
)

@Serializable
data class StoredPlanMeal(
    val dayIndex: Int,
    val slot: String,
    val recipeId: String,
    val recipeName: String,
    val servings: Double,
)

/** Serialization form of [Nutrients] with stable short field names. */
@Serializable
data class StoredNutrients(
    val kcal: Double = 0.0,
    val protein: Double = 0.0,
    val carbs: Double = 0.0,
    val fat: Double = 0.0,
    val fiber: Double = 0.0,
    val sugar: Double = 0.0,
    val sodium: Double = 0.0,
) {
    fun toDomain(): Nutrients = Nutrients(
        caloriesKcal = kcal,
        proteinG = protein,
        carbsG = carbs,
        fatG = fat,
        fiberG = fiber,
        sugarG = sugar,
        sodiumMg = sodium,
    )

    companion object {
        fun from(n: Nutrients): StoredNutrients = StoredNutrients(
            kcal = n.caloriesKcal,
            protein = n.proteinG,
            carbs = n.carbsG,
            fat = n.fatG,
            fiber = n.fiberG,
            sugar = n.sugarG,
            sodium = n.sodiumMg,
        )
    }
}

object MealPlanMapper {

    private val json = kotlinx.serialization.json.Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeDays(days: List<PlanDay>): String = json.encodeToString(
        days.map { day ->
            StoredPlanDay(
                dayIndex = day.dayIndex,
                meals = day.meals.map { meal ->
                    StoredPlanMeal(
                        dayIndex = meal.dayIndex,
                        slot = meal.slot.name,
                        recipeId = meal.recipeId,
                        recipeName = meal.recipeName,
                        servings = meal.servings,
                    )
                },
                totals = StoredNutrients.from(day.totals),
                calorieTarget = day.calorieTarget,
                proteinTarget = day.proteinTarget,
                carbTarget = day.carbTarget,
                fatTarget = day.fatTarget,
            )
        },
    )

    /** Returns an empty list when the payload is unreadable. */
    fun decodeDays(raw: String): List<PlanDay> = runCatching {
        json.decodeFromString<List<StoredPlanDay>>(raw).map { stored ->
            PlanDay(
                dayIndex = stored.dayIndex,
                meals = stored.meals.mapNotNull { meal ->
                    enumOrNull<MealSlot>(meal.slot)?.let { slot ->
                        PlannedMeal(
                            dayIndex = meal.dayIndex,
                            slot = slot,
                            recipeId = meal.recipeId,
                            recipeName = meal.recipeName,
                            servings = meal.servings,
                        )
                    }
                },
                totals = stored.totals.toDomain(),
                calorieTarget = stored.calorieTarget,
                proteinTarget = stored.proteinTarget,
                carbTarget = stored.carbTarget,
                fatTarget = stored.fatTarget,
            )
        }
    }.getOrDefault(emptyList())

    fun toEntity(
        id: String,
        name: String,
        startDate: LocalDate,
        days: List<PlanDay>,
        objective: Double,
        feasibility: String,
        diet: DietPreference,
        notes: String = "",
        now: Long = System.currentTimeMillis(),
    ): MealPlanEntity = MealPlanEntity(
        id = id,
        name = name,
        startEpochDay = startDate.toEpochDays().toLong(),
        days = days.size,
        objective = objective,
        feasibility = feasibility,
        planJson = encodeDays(days),
        diet = diet.name,
        notes = notes,
        createdAt = now,
    )

    fun decodedDays(entity: MealPlanEntity): List<PlanDay> = decodeDays(entity.planJson)

    fun startDate(entity: MealPlanEntity): LocalDate =
        LocalDate.fromEpochDays(entity.startEpochDay.toInt())
}

object GroceryMapper {

    fun toEntity(model: GroceryLine, id: String, planId: String?, position: Int): GroceryItemEntity =
        GroceryItemEntity(
            id = id,
            planId = planId,
            name = model.name,
            nameNormalized = FoodMapper.normalizeName(model.name),
            aisle = model.aisle,
            totalGrams = model.totalGrams,
            display = model.display,
            isChecked = model.checked,
            isUnresolved = model.unresolved,
            sourceRecipes = joinTokens(model.sourceRecipes),
            position = position,
        )

    fun toModel(entity: GroceryItemEntity): GroceryLine = GroceryLine(
        name = entity.name,
        aisle = entity.aisle,
        totalGrams = entity.totalGrams,
        display = entity.display,
        unresolved = entity.isUnresolved,
        checked = entity.isChecked,
        sourceRecipes = splitTokens(entity.sourceRecipes),
    )
}
