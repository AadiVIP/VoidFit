package com.voidstack.fitness.plans

import com.voidstack.fitness.domain.plan.DietPreference
import com.voidstack.fitness.domain.plan.MealSlot
import com.voidstack.fitness.domain.plan.PlanTag

/**
 * One ingredient in the bundled starter corpus.
 *
 * Grams are the raw weight the recipe is authored against; the seeder resolves
 * the food row and computes nutrition, so no nutrient number is duplicated here.
 */
internal data class StarterIngredient(
    val foodId: String,
    val grams: Double,
)

/**
 * A complete starter recipe.
 *
 * Everything the planner needs is authored explicitly except per-serving
 * nutrients: those are computed from the resolved food rows at seed time, which
 * keeps the library honest if the seed corpus ever changes.
 */
internal data class StarterRecipe(
    val id: String,
    val name: String,
    val description: String,
    val servings: Int = 1,
    val prepMinutes: Int,
    val diets: Set<DietPreference>,
    val tags: Set<PlanTag> = emptySet(),
    val allergens: Set<String> = emptySet(),
    val slots: Set<MealSlot>,
    val ingredients: List<StarterIngredient>,
)

/**
 * The built-in recipe library.
 *
 * Fresh installs ship 253 foods and zero recipes, which would leave the planner
 * empty on day one. These thirty recipes are assembled only from food IDs that
 * exist in `food_core.db`; [StarterRecipeSeeder] verifies that contract before
 * inserting anything.
 */
internal object StarterRecipeCatalog {

    private fun ing(foodId: String, grams: Double) = StarterIngredient(foodId, grams)

    private val breakfast = setOf(
        MealSlot.BREAKFAST,
    )
    private val lunchDinner = setOf(
        MealSlot.LUNCH,
        MealSlot.DINNER,
    )
    private val breakfastSnack = setOf(
        MealSlot.BREAKFAST,
        MealSlot.SNACKS,
    )
    private val snack = setOf(MealSlot.SNACKS)
    private val anyMain = setOf(
        MealSlot.BREAKFAST,
        MealSlot.LUNCH,
        MealSlot.DINNER,
    )
    private val lunchSnack = setOf(MealSlot.LUNCH, MealSlot.SNACKS)

    private val vegan = setOf(DietPreference.VEGAN, DietPreference.VEGETARIAN)
    private val vegetarian = setOf(DietPreference.VEGETARIAN)
    private val eggitarian = setOf(DietPreference.EGGITARIAN)
    private val omnivore = setOf(DietPreference.OMNIVORE)
    private val pescatarian = setOf(DietPreference.PESCATARIAN)

    val recipes: List<StarterRecipe> = listOf(
        StarterRecipe(
            id = "starter_oats_whey_bowl",
            name = "Oats & Whey Bowl",
            description = "Rolled oats, whey and banana — a five-minute breakfast that actually holds you until lunch.",
            prepMinutes = 5,
            diets = setOf(DietPreference.OMNIVORE, DietPreference.VEGETARIAN),
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.QUICK),
            allergens = setOf("dairy"),
            slots = breakfast,
            ingredients = listOf(
                ing("core_oats_rolled_dry", 50.0),
                ing("core_whey_protein_concentrate_80_percent", 30.0),
                ing("core_milk_toned", 200.0),
                ing("core_banana_ripe", 100.0),
                ing("core_chia_seeds", 10.0),
            ),
        ),
        StarterRecipe(
            id = "starter_paneer_bhurji_roti",
            name = "Paneer Bhurji + Roti",
            description = "Crumbled paneer with onion and tomato, folded into two dry-roasted phulkas.",
            prepMinutes = 15,
            diets = vegetarian,
            tags = setOf(PlanTag.HIGH_PROTEIN),
            allergens = setOf("dairy", "gluten"),
            slots = anyMain,
            ingredients = listOf(
                ing("core_paneer_full_fat", 100.0),
                ing("core_onion_raw", 50.0),
                ing("core_tomato_raw", 50.0),
                ing("core_ghee_clarified_butter", 5.0),
                ing("core_phulka_dry_roasted", 60.0),
            ),
        ),
        StarterRecipe(
            id = "starter_egg_omelette_toast",
            name = "Egg Omelette + Toast",
            description = "Two-egg omelette with onion and tomato, whole-wheat toast on the side.",
            prepMinutes = 10,
            diets = eggitarian,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.QUICK),
            allergens = setOf("eggs", "gluten"),
            slots = breakfast,
            ingredients = listOf(
                ing("core_egg_whole_chicken", 100.0),
                ing("core_bread_whole_wheat", 56.0),
                ing("core_onion_raw", 30.0),
                ing("core_tomato_raw", 30.0),
                ing("core_olive_oil_extra_virgin", 5.0),
            ),
        ),
        StarterRecipe(
            id = "starter_poha_peanuts",
            name = "Poha with Peanuts",
            description = "Flattened rice tossed with onion, boiled potato, roasted peanuts and lemon.",
            prepMinutes = 15,
            diets = vegan,
            tags = setOf(PlanTag.QUICK),
            allergens = setOf("nuts"),
            slots = breakfastSnack,
            ingredients = listOf(
                ing("core_poha_flattened_rice_dry", 60.0),
                ing("core_peanuts_roasted", 20.0),
                ing("core_onion_raw", 40.0),
                ing("core_potato_boiled", 50.0),
                ing("core_mustard_oil", 5.0),
                ing("core_lemon_juice", 10.0),
            ),
        ),
        StarterRecipe(
            id = "starter_besan_chilla",
            name = "Besan Chilla",
            description = "Savoury gram-flour pancakes with onion, tomato and coriander.",
            prepMinutes = 15,
            diets = vegan,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.QUICK),
            allergens = emptySet(),
            slots = breakfastSnack,
            ingredients = listOf(
                ing("core_besan_gram_flour", 60.0),
                ing("core_onion_raw", 40.0),
                ing("core_tomato_raw", 40.0),
                ing("core_coriander_leaves_dhania", 10.0),
                ing("core_sunflower_oil", 5.0),
            ),
        ),
        StarterRecipe(
            id = "starter_greek_yogurt_fruit",
            name = "Greek Yogurt & Fruit",
            description = "Thick Greek yogurt with berries, almonds and a spoon of honey.",
            prepMinutes = 5,
            diets = vegetarian,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.QUICK),
            allergens = setOf("dairy", "nuts"),
            slots = breakfastSnack,
            ingredients = listOf(
                ing("core_greek_yogurt_plain_0_percent", 200.0),
                ing("core_strawberry_raw", 100.0),
                ing("core_blueberry_raw", 50.0),
                ing("core_almonds", 15.0),
                ing("core_honey", 10.0),
            ),
        ),
        StarterRecipe(
            id = "starter_sattu_protein_drink",
            name = "Sattu Protein Drink",
            description = "Roasted gram flour shaken with milk, banana and jaggery — the Bihari protein shake.",
            prepMinutes = 5,
            diets = vegetarian,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.QUICK),
            allergens = setOf("dairy"),
            slots = breakfastSnack,
            ingredients = listOf(
                ing("core_sattu_roasted_gram_flour", 40.0),
                ing("core_milk_toned", 250.0),
                ing("core_banana_ripe", 100.0),
                ing("core_jaggery_gur", 10.0),
            ),
        ),
        StarterRecipe(
            id = "starter_idli_sambar",
            name = "Idli + Sambar",
            description = "Four steamed idlis with a bowl of lentil sambar.",
            prepMinutes = 10,
            diets = vegan,
            tags = setOf(PlanTag.QUICK),
            allergens = emptySet(),
            slots = breakfast,
            ingredients = listOf(
                ing("core_idli_steamed", 240.0),
                ing("core_sambar", 200.0),
            ),
        ),
        StarterRecipe(
            id = "starter_masala_dosa",
            name = "Masala Dosa",
            description = "Crisp dosa with potato masala and fresh grated coconut.",
            prepMinutes = 10,
            diets = vegetarian,
            allergens = emptySet(),
            slots = breakfast,
            ingredients = listOf(
                ing("core_dosa_with_potato_filling_masala_dosa", 180.0),
                ing("core_coconut_fresh_grated", 20.0),
            ),
        ),
        StarterRecipe(
            id = "starter_masala_omelette",
            name = "Masala Omelette",
            description = "Three-egg omelette with spinach, onion and tomato — low-carb and fast.",
            prepMinutes = 10,
            diets = eggitarian,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.LOW_CARB, PlanTag.QUICK),
            allergens = setOf("eggs"),
            slots = breakfast,
            ingredients = listOf(
                ing("core_egg_whole_chicken", 150.0),
                ing("core_onion_raw", 30.0),
                ing("core_tomato_raw", 30.0),
                ing("core_spinach_palak_raw", 30.0),
                ing("core_olive_oil_extra_virgin", 5.0),
            ),
        ),
        StarterRecipe(
            id = "starter_dal_tadka_rice",
            name = "Dal Tadka + Rice",
            description = "Toor dal with a ghee tadka, basmati rice and cucumber on the side.",
            servings = 2,
            prepMinutes = 20,
            diets = vegetarian,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.BUDGET),
            allergens = setOf("dairy"),
            slots = lunchDinner,
            ingredients = listOf(
                ing("core_dal_toor_cooked_tadka", 200.0),
                ing("core_rice_basmati_cooked", 150.0),
                ing("core_ghee_clarified_butter", 5.0),
                ing("core_cucumber_raw", 100.0),
            ),
        ),
        StarterRecipe(
            id = "starter_chicken_breast_basmati",
            name = "Chicken Breast + Basmati Rice",
            description = "Grilled chicken breast, basmati rice and broccoli — the workhorse lean-gain plate.",
            prepMinutes = 20,
            diets = omnivore,
            tags = setOf(PlanTag.HIGH_PROTEIN),
            allergens = emptySet(),
            slots = lunchDinner,
            ingredients = listOf(
                ing("core_chicken_breast_cooked", 150.0),
                ing("core_rice_basmati_cooked", 150.0),
                ing("core_broccoli_raw", 100.0),
                ing("core_olive_oil_extra_virgin", 5.0),
            ),
        ),
        StarterRecipe(
            id = "starter_rajma_chawal",
            name = "Rajma Chawal",
            description = "Kidney-bean curry over basmati rice with raw onion.",
            servings = 2,
            prepMinutes = 15,
            diets = vegetarian,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.BUDGET),
            allergens = emptySet(),
            slots = lunchDinner,
            ingredients = listOf(
                ing("core_rajma_cooked_curry", 200.0),
                ing("core_rice_basmati_cooked", 150.0),
                ing("core_onion_raw", 30.0),
            ),
        ),
        StarterRecipe(
            id = "starter_chole_roti",
            name = "Chole + Roti",
            description = "Chickpea curry with three phulkas and sliced onion.",
            servings = 2,
            prepMinutes = 15,
            diets = vegetarian,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.BUDGET),
            allergens = setOf("gluten"),
            slots = lunchDinner,
            ingredients = listOf(
                ing("core_chole_chickpea_curry", 200.0),
                ing("core_phulka_dry_roasted", 90.0),
                ing("core_onion_raw", 30.0),
            ),
        ),
        StarterRecipe(
            id = "starter_tofu_stir_fry",
            name = "Tofu Stir-Fry",
            description = "Firm tofu, capsicum and broccoli in soy sauce with sesame.",
            prepMinutes = 20,
            diets = vegan,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.LOW_CARB),
            allergens = setOf("soy"),
            slots = lunchDinner,
            ingredients = listOf(
                ing("core_tofu_firm", 150.0),
                ing("core_bell_pepper_capsicum_raw", 100.0),
                ing("core_broccoli_raw", 100.0),
                ing("core_soy_sauce", 15.0),
                ing("core_sesame_seeds_til", 5.0),
                ing("core_sunflower_oil", 5.0),
            ),
        ),
        StarterRecipe(
            id = "starter_palak_paneer_roti",
            name = "Palak Paneer + Roti",
            description = "Spinach-and-paneer curry with two phulkas.",
            prepMinutes = 20,
            diets = vegetarian,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.LOW_CARB),
            allergens = setOf("dairy", "gluten"),
            slots = lunchDinner,
            ingredients = listOf(
                ing("core_palak_paneer", 180.0),
                ing("core_phulka_dry_roasted", 60.0),
            ),
        ),
        StarterRecipe(
            id = "starter_fish_curry_rice",
            name = "Fish Curry + Rice",
            description = "Home-style fish curry with steamed white rice.",
            prepMinutes = 20,
            diets = pescatarian,
            tags = setOf(PlanTag.HIGH_PROTEIN),
            allergens = setOf("fish"),
            slots = lunchDinner,
            ingredients = listOf(
                ing("core_fish_curry_home_style", 200.0),
                ing("core_rice_white_cooked", 150.0),
            ),
        ),
        StarterRecipe(
            id = "starter_grilled_chicken_salad",
            name = "Grilled Chicken Salad",
            description = "Grilled chicken over cucumber and tomato with olive oil.",
            prepMinutes = 10,
            diets = omnivore,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.LOW_CARB, PlanTag.QUICK),
            allergens = emptySet(),
            slots = lunchDinner,
            ingredients = listOf(
                ing("core_grilled_chicken_salad", 250.0),
                ing("core_cucumber_raw", 100.0),
                ing("core_tomato_raw", 50.0),
                ing("core_olive_oil_extra_virgin", 5.0),
            ),
        ),
        StarterRecipe(
            id = "starter_soy_chunks_curry_rice",
            name = "Soy Chunks Curry + Rice",
            description = "Soy chunks in mixed-vegetable curry with brown rice.",
            prepMinutes = 20,
            diets = vegan,
            tags = setOf(PlanTag.HIGH_PROTEIN),
            allergens = setOf("soy"),
            slots = lunchDinner,
            ingredients = listOf(
                ing("core_soy_chunks_cooked", 150.0),
                ing("core_mixed_vegetable_curry_home_style", 150.0),
                ing("core_rice_brown_cooked", 150.0),
            ),
        ),
        StarterRecipe(
            id = "starter_khichdi_curd",
            name = "Khichdi + Curd",
            description = "Moong-dal-and-rice khichdi with a bowl of low-fat curd.",
            servings = 2,
            prepMinutes = 20,
            diets = vegetarian,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.BUDGET),
            allergens = setOf("dairy"),
            slots = lunchDinner,
            ingredients = listOf(
                ing("core_khichdi_moong_dal_and_rice", 250.0),
                ing("core_curd_dahi_low_fat", 150.0),
            ),
        ),
        StarterRecipe(
            id = "starter_egg_curry_rice",
            name = "Egg Curry + Rice",
            description = "Boiled eggs in tomato-onion gravy with white rice.",
            prepMinutes = 20,
            diets = eggitarian,
            tags = setOf(PlanTag.HIGH_PROTEIN),
            allergens = setOf("eggs"),
            slots = lunchDinner,
            ingredients = listOf(
                ing("core_egg_boiled", 100.0),
                ing("core_tomato_raw", 100.0),
                ing("core_onion_raw", 50.0),
                ing("core_rice_white_cooked", 150.0),
                ing("core_sunflower_oil", 5.0),
            ),
        ),
        StarterRecipe(
            id = "starter_paneer_tikka_salad",
            name = "Paneer Tikka Salad",
            description = "Paneer and capsicum with a curd dressing.",
            prepMinutes = 15,
            diets = vegetarian,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.LOW_CARB),
            allergens = setOf("dairy"),
            slots = lunchDinner,
            ingredients = listOf(
                ing("core_paneer_full_fat", 120.0),
                ing("core_bell_pepper_capsicum_raw", 100.0),
                ing("core_onion_raw", 50.0),
                ing("core_curd_dahi_low_fat", 50.0),
                ing("core_olive_oil_extra_virgin", 5.0),
            ),
        ),
        StarterRecipe(
            id = "starter_tuna_sandwich",
            name = "Tuna Sandwich",
            description = "Tuna mixed with Greek yogurt, cucumber and whole-wheat bread.",
            prepMinutes = 10,
            diets = pescatarian,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.QUICK),
            allergens = setOf("fish", "gluten", "dairy"),
            slots = lunchSnack,
            ingredients = listOf(
                ing("core_tuna_canned_in_water", 100.0),
                ing("core_bread_whole_wheat", 56.0),
                ing("core_cucumber_raw", 50.0),
                ing("core_greek_yogurt_plain_0_percent", 30.0),
            ),
        ),
        StarterRecipe(
            id = "starter_chicken_tikka_roti",
            name = "Chicken Tikka + Roti",
            description = "Grilled chicken tikka with two phulkas and cucumber.",
            prepMinutes = 15,
            diets = omnivore,
            tags = setOf(PlanTag.HIGH_PROTEIN),
            allergens = setOf("gluten"),
            slots = lunchDinner,
            ingredients = listOf(
                ing("core_chicken_tikka_grilled", 150.0),
                ing("core_phulka_dry_roasted", 60.0),
                ing("core_cucumber_raw", 100.0),
            ),
        ),
        StarterRecipe(
            id = "starter_lentil_soup_toast",
            name = "Lentil Soup + Toast",
            description = "Hearty lentil soup with whole-wheat toast.",
            prepMinutes = 10,
            diets = vegan,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.QUICK),
            allergens = setOf("gluten"),
            slots = lunchDinner,
            ingredients = listOf(
                ing("core_lentil_soup", 300.0),
                ing("core_bread_whole_wheat", 56.0),
                ing("core_olive_oil_extra_virgin", 5.0),
            ),
        ),
        StarterRecipe(
            id = "starter_tofu_scramble",
            name = "Tofu Scramble",
            description = "Crumbled tofu with spinach, tomato and onion — a vegan low-carb breakfast.",
            prepMinutes = 10,
            diets = vegan,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.LOW_CARB, PlanTag.QUICK),
            allergens = setOf("soy"),
            slots = breakfast,
            ingredients = listOf(
                ing("core_tofu_firm", 150.0),
                ing("core_spinach_palak_raw", 50.0),
                ing("core_tomato_raw", 50.0),
                ing("core_onion_raw", 30.0),
                ing("core_olive_oil_extra_virgin", 5.0),
            ),
        ),
        StarterRecipe(
            id = "starter_peanut_butter_toast",
            name = "Peanut Butter Toast",
            description = "Whole-wheat toast with natural peanut butter and banana.",
            prepMinutes = 5,
            diets = vegan,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.QUICK),
            allergens = setOf("gluten", "nuts"),
            slots = breakfastSnack,
            ingredients = listOf(
                ing("core_bread_whole_wheat", 56.0),
                ing("core_peanut_butter_natural", 32.0),
                ing("core_banana_ripe", 100.0),
            ),
        ),
        StarterRecipe(
            id = "starter_sprouts_chaat",
            name = "Sprouts Chaat",
            description = "Moong sprouts with onion, tomato and lemon.",
            prepMinutes = 10,
            diets = vegan,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.LOW_CARB, PlanTag.QUICK),
            allergens = emptySet(),
            slots = snack,
            ingredients = listOf(
                ing("core_sprouts_moong_raw", 150.0),
                ing("core_onion_raw", 30.0),
                ing("core_tomato_raw", 30.0),
                ing("core_lemon_juice", 10.0),
            ),
        ),
        StarterRecipe(
            id = "starter_roasted_chana_fruit",
            name = "Roasted Chana & Fruit",
            description = "Boiled chana chaat with apple and lemon.",
            prepMinutes = 5,
            diets = vegan,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.QUICK),
            allergens = emptySet(),
            slots = snack,
            ingredients = listOf(
                ing("core_chana_chaat_boiled", 150.0),
                ing("core_apple_with_skin", 150.0),
                ing("core_lemon_juice", 10.0),
            ),
        ),
        StarterRecipe(
            id = "starter_whey_protein_shake",
            name = "Whey Protein Shake",
            description = "Whey isolate shaken with skimmed milk.",
            prepMinutes = 3,
            diets = vegetarian,
            tags = setOf(PlanTag.HIGH_PROTEIN, PlanTag.QUICK),
            allergens = setOf("dairy"),
            slots = breakfastSnack,
            ingredients = listOf(
                ing("core_whey_protein_isolate_90_percent", 30.0),
                ing("core_milk_skimmed", 250.0),
            ),
        ),
    )

    /** Every food id the library touches, used by the seeder's integrity check. */
    val requiredFoodIds: Set<String> =
        recipes.flatMap { recipe -> recipe.ingredients.map { it.foodId } }.toSet()
}
