package com.voidstack.fitness.plans

import com.voidstack.fitness.database.dao.RecipeDao
import com.voidstack.fitness.database.entity.NutrientColumns
import com.voidstack.fitness.database.entity.RecipeEntity
import com.voidstack.fitness.database.entity.RecipeIngredientEntity
import com.voidstack.fitness.database.mapper.FoodMapper
import com.voidstack.fitness.domain.plan.MealSlot

/** A recipe fixture with predictable macros and grocery ingredients. */
data class TestRecipe(
    val id: String,
    val name: String,
    val slot: MealSlot,
    val calories: Double,
    val protein: Double,
    val carbs: Double,
    val fat: Double,
    val servings: Int = 1,
    val planTags: String = "",
    val dietTags: String = "OMNIVORE",
    val allergens: String = "",
    val ingredients: List<TestIngredient> = listOf(TestIngredient(name, 100.0, "Pantry")),
)

data class TestIngredient(
    val name: String,
    val grams: Double,
    val aisle: String,
)

fun defaultTestRecipes(): List<TestRecipe> = listOf(
    TestRecipe(
        id = "r_breakfast",
        name = "Test Oats",
        slot = MealSlot.BREAKFAST,
        calories = 450.0,
        protein = 30.0,
        carbs = 60.0,
        fat = 12.0,
        planTags = "HIGH_PROTEIN",
        ingredients = listOf(
            TestIngredient("Rolled oats", 60.0, "Pantry"),
            TestIngredient("Milk", 200.0, "Dairy & Eggs"),
        ),
    ),
    TestRecipe(
        id = "r_lunch",
        name = "Test Dal Rice",
        slot = MealSlot.LUNCH,
        calories = 620.0,
        protein = 32.0,
        carbs = 95.0,
        fat = 14.0,
        planTags = "HIGH_PROTEIN",
        dietTags = "OMNIVORE,VEGETARIAN",
        ingredients = listOf(
            TestIngredient("Toor dal", 80.0, "Pantry"),
            TestIngredient("Basmati rice", 100.0, "Pantry"),
        ),
    ),
    TestRecipe(
        id = "r_dinner",
        name = "Test Chicken Bowl",
        slot = MealSlot.DINNER,
        calories = 700.0,
        protein = 55.0,
        carbs = 65.0,
        fat = 22.0,
        planTags = "HIGH_PROTEIN",
        ingredients = listOf(
            TestIngredient("Chicken breast", 180.0, "Meat & Seafood"),
            TestIngredient("Basmati rice", 120.0, "Pantry"),
        ),
    ),
    TestRecipe(
        id = "r_snack",
        name = "Test Yogurt",
        slot = MealSlot.SNACKS,
        calories = 180.0,
        protein = 18.0,
        carbs = 14.0,
        fat = 5.0,
        planTags = "HIGH_PROTEIN,LOW_CARB",
        dietTags = "OMNIVORE,VEGETARIAN",
        ingredients = listOf(TestIngredient("Greek yogurt", 200.0, "Dairy & Eggs")),
    ),
)

suspend fun RecipeDao.seedTestRecipes(recipes: List<TestRecipe> = defaultTestRecipes()) {
    recipes.forEach { recipe ->
        replaceRecipeBundle(
            recipe = RecipeEntity(
                id = recipe.id,
                name = recipe.name,
                nameNormalized = FoodMapper.normalizeName(recipe.name),
                description = "Fixture",
                servings = recipe.servings,
                rawTotalGrams = recipe.ingredients.sumOf { it.grams },
                cookedYieldGrams = recipe.ingredients.sumOf { it.grams },
                servingGrams = recipe.ingredients.sumOf { it.grams } / recipe.servings,
                perServing = NutrientColumns(
                    caloriesKcal = recipe.calories,
                    proteinG = recipe.protein,
                    carbsG = recipe.carbs,
                    fatG = recipe.fat,
                    fiberG = 0.0,
                    sodiumMg = 0.0,
                ),
                prepMinutes = 15,
                dietTags = recipe.dietTags,
                planTags = recipe.planTags,
                allergens = recipe.allergens,
                mealSlots = recipe.slot.name,
                isUserCreated = false,
                createdAt = 1L,
                updatedAt = 1L,
            ),
            ingredients = recipe.ingredients.mapIndexed { index, ingredient ->
                RecipeIngredientEntity(
                    id = "${recipe.id}_${index + 1}",
                    recipeId = recipe.id,
                    foodId = null,
                    name = ingredient.name,
                    amount = ingredient.grams,
                    unit = "g",
                    gramsResolved = ingredient.grams,
                    notes = null,
                    position = index,
                    isOptional = false,
                    aisle = ingredient.aisle,
                )
            },
        )
    }
}
