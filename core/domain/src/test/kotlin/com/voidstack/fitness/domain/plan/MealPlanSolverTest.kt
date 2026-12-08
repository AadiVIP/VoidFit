package com.voidstack.fitness.domain.plan

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.domain.model.Nutrients
import org.junit.Test
import kotlin.math.abs

class MealPlanSolverTest {

    private fun recipe(
        id: String,
        kcal: Double,
        protein: Double = 20.0,
        carbs: Double = 30.0,
        fat: Double = 10.0,
        meals: Set<MealSlot> = setOf(MealSlot.BREAKFAST, MealSlot.LUNCH, MealSlot.DINNER),
        diet: Set<DietPreference> = setOf(DietPreference.OMNIVORE, DietPreference.VEGETARIAN, DietPreference.VEGAN),
        allergens: Set<String> = emptySet(),
        prep: Int = 20,
    ) = PlanRecipe(
        id = id,
        name = "Recipe $id",
        perServing = Nutrients(
            caloriesKcal = kcal, proteinG = protein, carbsG = carbs, fatG = fat,
        ),
        prepMinutes = prep,
        dietTags = diet,
        allergens = allergens,
        meals = meals,
    )

    private fun request(
        days: Int = 7,
        kcal: Double = 2000.0,
        diet: DietPreference = DietPreference.OMNIVORE,
        allergens: Set<String> = emptySet(),
    ) = PlanRequest(
        days = days,
        dailyCalories = List(days) { kcal },
        dailyProteinG = List(days) { kcal * 0.30 / 4.0 },
        dailyCarbsG = List(days) { kcal * 0.40 / 4.0 },
        dailyFatG = List(days) { kcal * 0.30 / 9.0 },
        diet = diet,
        excludedAllergens = allergens,
    )

    private fun pool(): List<PlanRecipe> = listOf(
        recipe("a", 500.0, 30.0, 50.0, 15.0),
        recipe("b", 600.0, 40.0, 60.0, 18.0),
        recipe("c", 450.0, 25.0, 45.0, 14.0),
        recipe("d", 700.0, 45.0, 70.0, 22.0),
        recipe("e", 300.0, 15.0, 35.0, 9.0, meals = setOf(MealSlot.SNACKS)),
    )

    @Test
    fun `solver produces one day per requested day`() {
        val plan = MealPlanSolver.solve(pool(), request(days = 7))
        assertThat(plan.days.size).isEqualTo(7)
    }

    @Test
    fun `solver is deterministic with fixed seed`() {
        val first = MealPlanSolver.solve(pool(), request())
        val second = MealPlanSolver.solve(pool(), request())
        assertThat(first.objective).isWithin(1e-9).of(second.objective)
        assertThat(first.days.map { d -> d.meals.map { it.recipeId } })
            .isEqualTo(second.days.map { d -> d.meals.map { it.recipeId } })
    }

    @Test
    fun `different seed may change plan`() {
        val a = MealPlanSolver.solve(pool(), request().copy(seed = 1L))
        val b = MealPlanSolver.solve(pool(), request().copy(seed = 999L))
        // Both must still be valid plans regardless of identical selection.
        assertThat(a.days.size).isEqualTo(7)
        assertThat(b.days.size).isEqualTo(7)
    }

    @Test
    fun `empty pool returns partial feasibility with note`() {
        val plan = MealPlanSolver.solve(emptyList(), request())
        assertThat(plan.days).isEmpty()
        assertThat(plan.feasibility).isEqualTo(MealPlan.Feasibility.PARTIAL)
        assertThat(plan.notes).isNotEmpty()
    }

    @Test
    fun `allergen exclusion removes matching recipes`() {
        val poolWithNuts = pool() + recipe("nut", 500.0, allergens = setOf("nuts"))
        val plan = MealPlanSolver.solve(poolWithNuts, request(allergens = setOf("nuts")))
        val usedIds = plan.days.flatMap { d -> d.meals.map { it.recipeId } }
        assertThat(usedIds).doesNotContain("nut")
    }

    @Test
    fun `vegan filter excludes non vegan recipes`() {
        val mixed = pool() + recipe(
            "meat", 600.0, diet = setOf(DietPreference.OMNIVORE),
        )
        val plan = MealPlanSolver.solve(mixed, request(diet = DietPreference.VEGAN))
        val usedIds = plan.days.flatMap { d -> d.meals.map { it.recipeId } }
        assertThat(usedIds).doesNotContain("meat")
    }

    @Test
    fun `plan totals within tolerance for generous recipe pool`() {
        // Recipes span a range of macro ratios so the solver has real choices.
        val rich = (1..12).map { i ->
            recipe(
                "r$i",
                kcal = 400.0 + i * 20.0,
                protein = 20.0 + i * 2.0,
                carbs = 40.0 + i * 2.0,
                fat = 12.0 + i.toDouble(),
            )
        }
        val plan = MealPlanSolver.solve(rich, request(days = 7, kcal = 2000.0))
        // Every slot must be planned and calories must land close to target.
        assertThat(plan.days.all { it.meals.size == 4 }).isTrue()
        assertThat(plan.days.all { kotlin.math.abs(it.calorieDeviationPct) <= 10.0 }).isTrue()
    }

    @Test
    fun `every slot is filled in a complete plan`() {
        val plan = MealPlanSolver.solve(pool(), request(days = 5))
        plan.days.forEach { day ->
            assertThat(day.meals.size).isEqualTo(4)
        }
    }

    @Test
    fun `feasibility reflects achieved accuracy`() {
        // The recipe pool must be capable of the requested macro ratio. These
        // recipes average ~30% protein / 40% carbs / 30% fat by energy, matching
        // the request, so a good solver should land inside tolerance.
        val rich = (1..15).map { i ->
            val kcal = 380.0 + i * 15.0
            PlanRecipe(
                id = "r$i",
                name = "R$i",
                perServing = Nutrients(
                    caloriesKcal = kcal,
                    proteinG = kcal * 0.30 / 4.0,
                    carbsG = kcal * 0.40 / 4.0,
                    fatG = kcal * 0.30 / 9.0,
                ),
            )
        }
        val plan = MealPlanSolver.solve(rich, request())
        assertThat(plan.feasibility).isAnyOf(
            MealPlan.Feasibility.OPTIMAL,
            MealPlan.Feasibility.GOOD,
            MealPlan.Feasibility.ACCEPTABLE,
        )
    }

    @Test
    fun `infeasible macro ratio is reported as partial not silently wrong`() {
        // Protein-poor recipes cannot satisfy a 30% protein target. The solver
        // must say so rather than pretend the plan is good.
        val proteinPoor = (1..8).map { i ->
            recipe("p$i", kcal = 500.0, protein = 8.0, carbs = 90.0, fat = 12.0)
        }
        val plan = MealPlanSolver.solve(proteinPoor, request(days = 3))
        assertThat(plan.feasibility).isEqualTo(MealPlan.Feasibility.PARTIAL)
        assertThat(plan.notes.any { it.contains("missed") || it.contains("Targets") }).isTrue()
    }

    @Test
    fun `servings stay within sane bounds`() {
        val plan = MealPlanSolver.solve(pool(), request())
        plan.days.flatMap { it.meals }.forEach { meal ->
            assertThat(meal.servings).isAtLeast(0.5)
            assertThat(meal.servings).isAtMost(2.5)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `inconsistent request rejected`() {
        val bad = PlanRequest(
            days = 7,
            dailyCalories = listOf(2000.0),
            dailyProteinG = listOf(150.0),
            dailyCarbsG = listOf(200.0),
            dailyFatG = listOf(66.0),
        )
        MealPlanSolver.solve(pool(), bad)
    }

    @Test
    fun `snack slot uses snack recipes when available`() {
        val plan = MealPlanSolver.solve(pool(), request(days = 3))
        val snacks = plan.days.flatMap { d -> d.meals.filter { it.slot == MealSlot.SNACKS } }
        assertThat(snacks).isNotEmpty()
        // The only snack-tagged recipe is "e"; with a small pool it should appear.
        assertThat(snacks.map { it.recipeId }).contains("e")
    }

    @Test
    fun `prep time filter excludes slow recipes`() {
        val slow = pool() + recipe("slow", 600.0, prep = 90)
        val req = request().copy(maxPrepMinutes = 30)
        val plan = MealPlanSolver.solve(slow, req)
        val usedIds = plan.days.flatMap { d -> d.meals.map { it.recipeId } }
        assertThat(usedIds).doesNotContain("slow")
    }

    @Test
    fun `meal prep batches sum servings per recipe`() {
        val plan = MealPlanSolver.solve(pool(), request(days = 6))
        val batches = MealPlanSolver.mealPrepBatches(plan, batchDays = 3)
        val totalPlannedServings = plan.days.flatMap { it.meals }.sumOf { it.servings }
        val totalBatched = batches.values.sum()
        assertThat(abs(totalPlannedServings - totalBatched)).isLessThan(0.01)
    }

    @Test
    fun `meal prep with single day batch is empty`() {
        val plan = MealPlanSolver.solve(pool(), request())
        assertThat(MealPlanSolver.mealPrepBatches(plan, batchDays = 1)).isEmpty()
    }

    @Test
    fun `objective is finite and non negative`() {
        val plan = MealPlanSolver.solve(pool(), request())
        assertThat(plan.objective).isAtLeast(0.0)
        assertThat(plan.iterations).isGreaterThan(0)
    }

    @Test
    fun `day deviation percentages computed`() {
        val plan = MealPlanSolver.solve(pool(), request(days = 1))
        val day = plan.days.first()
        assertThat(day.calorieTarget).isWithin(0.01).of(2000.0)
        // Deviation must be a real number.
        assertThat(day.calorieDeviationPct.isNaN()).isFalse()
    }
}
