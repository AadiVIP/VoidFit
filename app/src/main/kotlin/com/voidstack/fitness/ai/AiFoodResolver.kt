package com.voidstack.fitness.ai

import com.voidstack.fitness.data.search.FoodSearchRepository
import com.voidstack.fitness.database.mapper.FoodModel
import com.voidstack.fitness.domain.ai.AiFoodDraft
import com.voidstack.fitness.domain.ai.AiFoodParse
import com.voidstack.fitness.domain.ai.AiPrompts
import com.voidstack.fitness.domain.ai.AiResult
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.domain.parse.ParsedFoodMention
import com.voidstack.fitness.domain.parse.VoiceFoodParser
import com.voidstack.fitness.ui.components.NumericInput
import com.voidstack.fitness.ui.components.toDecimalOrNull

/**
 * One AI draft after local matching.
 *
 * The safety boundary, materialised: every field the user sees as a *food* comes
 * from a Room row ([candidates]). The AI's own numbers survive only in
 * [fallback], and only when no local row exists — where the sheet labels them
 * *Estimated* and the user must still confirm.
 */
data class AiReviewItem(
    val draft: AiFoodDraft,
    val candidates: List<FoodModel>,
    val selectedIndex: Int = 0,
    val include: Boolean = true,
    val grams: Double,
    /** Raw text of the grams field; [grams] is the parsed value behind it. */
    val gramsInput: String = NumericInput.format(grams, 1),
    /** Nutrition override when using the model's estimate instead of a match. */
    val estimate: Nutrients? = null,
) {
    val selected: FoodModel? get() = candidates.getOrNull(selectedIndex)
    val hasMatch: Boolean get() = candidates.isNotEmpty()

    /** True when the row will be logged from the AI estimate, not the database. */
    val usingEstimate: Boolean get() = !hasMatch && estimate != null

    /** Null when the grams draft is usable; otherwise what to show under it. */
    val gramsError: String?
        get() {
            if (!(hasMatch || usingEstimate)) return null
            if (gramsInput.isBlank()) return "Enter grams"
            val parsed = gramsInput.toDecimalOrNull() ?: return "Enter a number"
            return if (parsed in 1.0..100_000.0) null else "Enter at least 1 g"
        }

    /** kcal for the current grams, from the match or the estimate. */
    val calories: Double
        get() = selected?.per100g?.forGrams(grams)?.caloriesKcal
            ?: estimate?.forGrams(grams)?.caloriesKcal
            ?: 0.0

    /** Full nutrients for the current grams. */
    val nutrients: Nutrients
        get() = selected?.per100g?.forGrams(grams)
            ?: estimate?.forGrams(grams)
            ?: Nutrients.EMPTY

    /** Why this row cannot be saved as-is, or null when it can. */
    val blockedReason: String?
        get() = when {
            !include -> null
            hasMatch || usingEstimate -> null
            else -> "No local match and no estimate. Search for it manually."
        }
}

/**
 * Runs the shared half of every AI feature: prompt → provider → parse → local
 * match → review items.
 *
 * Keeping this in one class is what guarantees the four enhancements cannot
 * drift apart. Voice logging, photo scan and the label fallback all end up with
 * the same review-item shape, the same "estimated" labelling, and the same
 * refusal to write anything.
 */
class AiFoodResolver(
    private val searchRepository: FoodSearchRepository,
) {

    /**
     * Matches drafts against the offline index.
     *
     * Search runs per draft (not once per meal) because a model's "grilled
     * chicken breast" benefits from FTS ranking on its own terms; and a *failed*
     * search is not fatal — the draft stays in the list flagged as unmatched so
     * the user can search manually rather than silently losing a line item.
     */
    suspend fun resolve(drafts: List<AiFoodDraft>): List<AiReviewItem> =
        drafts.map { draft ->
            val hits = runCatching {
                searchRepository.searchLocal(draft.query, limit = 3)
            }.getOrDefault(emptyList()).map { it.food }

            val grams = draft.grams.takeIf { it > 0.0 } ?: 100.0
            val estimate = if (hits.isEmpty() && !draft.fallback.isEmpty) {
                nutrientsFrom(draft.fallback, per100g = true)
            } else {
                null
            }
            val clampedGrams = grams.coerceIn(1.0, 10_000.0)
            AiReviewItem(
                draft = draft,
                candidates = hits,
                grams = clampedGrams,
                gramsInput = NumericInput.format(clampedGrams, 1),
                estimate = estimate,
            )
        }

    /**
     * Normalises a "fallback" macro block into per-100g nutrients.
     *
     * The prompt asks for per-100 g values, but a model occasionally answers with
     * the totals for the whole portion. When the numbers are absurd for 100 g
     * (over 900 kcal) they are assumed to be portion totals and scaled back, which
     * is the only interpretation that keeps the review sheet honest.
     */
    fun nutrientsFrom(
        macros: com.voidstack.fitness.domain.ai.AiEstimatedMacros,
        per100g: Boolean,
        grams: Double = 100.0,
    ): Nutrients? {
        if (macros.isEmpty) return null
        val kcal = macros.derivedKcal.takeIf { it > 0.0 } ?: return null
        val scale = if (per100g && kcal > 900.0 && grams > 0.0) 100.0 / grams else 1.0
        return Nutrients(
            caloriesKcal = kcal * scale,
            proteinG = (macros.proteinG ?: 0.0) * scale,
            carbsG = (macros.carbsG ?: 0.0) * scale,
            fatG = (macros.fatG ?: 0.0) * scale,
        )
    }
}

/**
 * Bridges the deterministic and AI voice paths into one result type.
 *
 * The two halves must be *interchangeable* for the fallback to be trustworthy: if
 * the AI path produced a different shape than [VoiceFoodParser], the screen would
 * need two renderers and the offline path would bit-rot. So this converts
 * deterministic mentions into the same [AiFoodDraft], tagged with the fact that
 * they came from the parser rather than a model.
 */
object VoiceBridge {

    fun fromMentions(mentions: List<ParsedFoodMention>): List<AiFoodDraft> =
        mentions.map { mention ->
            AiFoodDraft(
                query = mention.query,
                grams = mention.grams ?: 100.0,
                mealHint = mention.mealHint,
                estimated = false,
            )
        }

    /** True when the AI answer should be discarded in favour of the parser. */
    fun shouldFallBack(result: AiResult, parse: AiFoodParse?): Boolean = when (result) {
        is AiResult.Failure -> true
        is AiResult.Success -> parse == null || parse.isEmpty
    }
}

/**
 * A compact, display-ready result of one AI analysis call.
 *
 * [provider] is carried so the UI can show which model answered, and so the
 * "fell back to offline" notice can name the failure without exposing a stack.
 */
data class AiAnalysis(
    val items: List<AiReviewItem>,
    val notice: String? = null,
    val usedFallback: Boolean = false,
    val latencyMs: Long = 0,
)
