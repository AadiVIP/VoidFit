package com.voidstack.fitness.ai

import com.voidstack.fitness.database.mapper.FoodModel
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.diary.model.Portion
import com.voidstack.fitness.domain.calc.FoodUnit
import kotlinx.datetime.LocalDate

/**
 * The single writer every AI path uses.
 *
 * It exists to make one guarantee easy to audit: an AI review item is logged
 * through exactly the same two [DiaryRepository] calls every other screen uses. A
 * matched row becomes a normal `logFood` with a gram portion; an unmatched row
 * whose numbers came from the model becomes a `quickAdd` whose label says
 * `(AI estimate)`, so a later diary review can always tell measured data from a
 * guess.
 */
object AiDiaryWriter {

    suspend fun log(
        diaryRepository: DiaryRepository,
        item: AiReviewItem,
        date: LocalDate,
        meal: String,
        timestamp: Long,
    ) {
        val food: FoodModel? = item.selected
        if (food != null) {
            diaryRepository.logFood(
                date = date,
                meal = meal,
                portion = Portion(
                    quantity = item.grams,
                    unit = FoodUnit.GRAM,
                    grams = item.grams,
                    servings = if (food.servingGrams > 0) item.grams / food.servingGrams else 1.0,
                    unitLabel = "g",
                ),
                food = food,
                timestamp = timestamp,
            )
            return
        }
        if (!item.usingEstimate) return
        diaryRepository.quickAdd(
            date = date,
            meal = meal,
            nutrients = item.nutrients,
            timestamp = timestamp,
            label = "${item.draft.query} (AI estimate)",
        )
    }
}
