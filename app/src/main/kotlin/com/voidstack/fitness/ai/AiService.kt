package com.voidstack.fitness.ai

import com.voidstack.fitness.domain.ai.AiErrorKind
import com.voidstack.fitness.domain.ai.AiJson
import com.voidstack.fitness.domain.ai.AiFoodParser
import com.voidstack.fitness.domain.ai.AiLabelParser
import com.voidstack.fitness.domain.ai.AiMessage
import com.voidstack.fitness.domain.ai.AiPrompts
import com.voidstack.fitness.domain.ai.AiProvider
import com.voidstack.fitness.domain.ai.AiRequest
import com.voidstack.fitness.domain.ai.AiResult
import com.voidstack.fitness.domain.ai.AiRole
import com.voidstack.fitness.domain.parse.ParsedLabel
import com.voidstack.fitness.domain.parse.ParsedFoodMention
import com.voidstack.fitness.domain.parse.VoiceFoodParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The single entry point every AI feature calls.
 *
 * Its job is to make the fallback *impossible to forget*. Each method returns a
 * result that carries either real output or the deterministic equivalent plus a
 * notice — there is no "throw and let the caller remember to catch", so a screen
 * added next year cannot accidentally ship an AI-only path.
 */
class AiService(
    private val settings: AiSettingsRepository,
    private val provider: AiProvider,
    private val resolver: AiFoodResolver,
    /** Hard ceiling per request; the provider also has its own. */
    private val timeoutMs: Long = 45_000L,
) {

    /** What the voice/text screen shows. */
    sealed interface FoodLogResult {
        data class Ai(
            val analysis: AiAnalysis,
            val latencyMs: Long,
        ) : FoodLogResult

        /** Deterministic parser output, with a short reason the AI was skipped. */
        data class Fallback(
            val mentions: List<ParsedFoodMention>,
            val notice: String?,
        ) : FoodLogResult
    }

    /**
     * Turns free text into review items.
     *
     * When AI is off, or the call fails, this is exactly the Phase 3 behaviour:
     * [VoiceFoodParser] and nothing else. The notice is deliberately quiet
     * ("using the offline parser") because the user's meal logging should not
     * feel degraded just because their wifi dropped.
     */
    suspend fun analyzeText(text: String): FoodLogResult {
        val deterministic = runCatching { VoiceFoodParser.parse(text) }.getOrDefault(emptyList())
        val session = session(requireVision = false)
            ?: return FoodLogResult.Fallback(
                deterministic,
                if (settings.current().enabled) "AI is not fully configured — used the offline parser."
                else null,
            )

        val request = AiRequest(
            model = session.config.textModel,
            messages = listOf(
                AiMessage(AiRole.SYSTEM, AiPrompts.TEXT_FOOD_SYSTEM),
                AiMessage(AiRole.USER, AiPrompts.textFoodUser(text)),
            ),
            jsonOnly = true,
        )
        val result = safeCall(session, request)
        val text = (result as? AiResult.Success)?.text
        val parse = text?.let { AiFoodParser.parse(it) }

        if (result is AiResult.Failure || parse == null || parse.isEmpty) {
            return FoodLogResult.Fallback(
                deterministic,
                failureNotice(result, text),
            )
        }

        val items = resolver.resolve(parse.drafts)
        return FoodLogResult.Ai(
            analysis = AiAnalysis(
                items = items,
                notice = parse.notice,
                latencyMs = result.latencyMs,
            ),
            latencyMs = result.latencyMs,
        )
    }

    /**
     * Breaks a meal photo into review items.
     *
     * @param jpegBase64 the already downscaled JPEG, base64, no data-URI prefix.
     * @return null when AI vision is not configured at all — the caller then
     *         hides the entry point rather than showing a dead button.
     */
    suspend fun analyzePhoto(jpegBase64: String): AiAnalysis? {
        val session = session(requireVision = true) ?: return null
        val request = AiRequest(
            model = session.config.visionModel,
            messages = listOf(
                AiMessage(AiRole.SYSTEM, AiPrompts.PHOTO_FOOD_SYSTEM),
                AiMessage(AiRole.USER, AiPrompts.PHOTO_FOOD_USER, imageBase64Jpeg = jpegBase64),
            ),
            jsonOnly = true,
        )
        val result = safeCall(session, request)
        val parse = (result as? AiResult.Success)?.let { AiFoodParser.parse(it.text) }
            ?: return AiAnalysis(
                items = emptyList(),
                notice = failureNotice(result, null),
                usedFallback = true,
            )
        return AiAnalysis(
            items = resolver.resolve(parse.drafts),
            notice = parse.notice,
            usedFallback = parse.isEmpty,
            latencyMs = (result as AiResult.Success).latencyMs,
        )
    }

    /**
     * Vision fallback for a label the on-device OCR could not read.
     *
     * @return the shared [ParsedLabel] type, so the existing review screen renders
     *         it with no special-casing.
     */
    suspend fun analyzeLabel(jpegBase64: String): ParsedLabel? {
        val session = session(requireVision = true) ?: return null
        val request = AiRequest(
            model = session.config.visionModel,
            messages = listOf(
                AiMessage(AiRole.SYSTEM, AiPrompts.LABEL_SYSTEM),
                AiMessage(AiRole.USER, AiPrompts.LABEL_USER, imageBase64Jpeg = jpegBase64),
            ),
            jsonOnly = true,
        )
        val result = safeCall(session, request)
        val text = (result as? AiResult.Success)?.text ?: return null
        return AiLabelParser.parse(text)
    }

    /** One coach turn. Returns the reply text or a human-readable failure. */
    suspend fun coachReply(
        contextJson: String,
        history: List<AiMessage>,
        question: String,
    ): AiResult {
        val session = session(requireVision = false)
            ?: return AiResult.Failure(AiErrorKind.NOT_CONFIGURED)
        val messages = buildList {
            add(AiMessage(AiRole.SYSTEM, AiPrompts.coachSystem(contextJson)))
            addAll(history)
            add(AiMessage(AiRole.USER, question))
        }
        val request = AiRequest(
            model = session.config.textModel,
            messages = messages,
            temperature = 0.4,
            maxTokens = 700,
        )
        return safeCall(session, request)
    }

    /** Runs the "Test Connection" probe and reports latency. */
    suspend fun testConnection(): AiResult {
        val cfg = settings.current()
        if (cfg.baseUrl.isBlank() || cfg.textModel.isBlank()) {
            return AiResult.Failure(AiErrorKind.NOT_CONFIGURED)
        }
        val key = settings.storedKey()
        if (key.isBlank() && !com.voidstack.fitness.domain.ai.AiConfig.isLocalUrl(cfg.baseUrl)) {
            return AiResult.Failure(AiErrorKind.NOT_CONFIGURED)
        }
        val endpoint = com.voidstack.fitness.domain.ai.AiEndpoint(cfg.baseUrl, key)
        return safeCallRaw(endpoint, cfg.textModel)
    }

    // ----------------------------------------------------------- internals

    private suspend fun session(requireVision: Boolean): AiSession? {
        val cfg = settings.current()
        if (!cfg.enabled) return null
        if (requireVision && !cfg.visionReady) return null
        if (!cfg.textReady) return null
        val endpoint = settings.endpoint() ?: return null
        return AiSession(provider, endpoint, cfg)
    }

    private suspend fun safeCall(session: AiSession, request: AiRequest): AiResult =
        safeCallRaw(session.endpoint, request.model, request)

    private suspend fun safeCallRaw(
        endpoint: com.voidstack.fitness.domain.ai.AiEndpoint,
        model: String,
        request: AiRequest? = null,
    ): AiResult = try {
        withTimeoutOrNull(timeoutMs) {
            provider.complete(
                endpoint = endpoint,
                request = request ?: AiRequest(
                    model = model,
                    messages = listOf(AiMessage(AiRole.USER, "ping")),
                    maxTokens = 8,
                ),
            )
        } ?: AiResult.Failure(AiErrorKind.TIMEOUT)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AiResult.Failure(AiErrorKind.OFFLINE, e.javaClass.simpleName)
    }

    /**
     * Picks the notice for a failed or unusable AI answer.
     *
     * [rawText] distinguishes "the model answered in JSON but listed nothing
     * edible" from "the model wrote prose we could not read", because those are
     * different user problems (an empty photo vs a chatty model) even though the
     * fallback is identical.
     */
    private fun failureNotice(result: AiResult, rawText: String?): String = when (result) {
        is AiResult.Failure -> when (result.kind) {
            AiErrorKind.TIMEOUT, AiErrorKind.OFFLINE ->
                "Could not reach the AI service — used the offline parser."
            AiErrorKind.RATE_LIMITED ->
                "AI is rate limited right now — used the offline parser."
            AiErrorKind.NOT_CONFIGURED -> "AI is not configured — used the offline parser."
            else -> "AI could not help this time — used the offline parser."
        }
        is AiResult.Success -> when {
            // Valid JSON that simply held no foods.
            AiJson.element(rawText) != null -> "The model found no foods — used the offline parser."
            else -> "The model's answer was unreadable — used the offline parser."
        }
    }
}
