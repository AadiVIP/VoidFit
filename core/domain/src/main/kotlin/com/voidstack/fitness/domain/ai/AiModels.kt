package com.voidstack.fitness.domain.ai

/**
 * The contract every optional AI feature talks to.
 *
 * Deliberately tiny and transport-free: `:core:domain` knows nothing about Ktor,
 * HTTP status codes or JSON envelopes. That keeps the entire AI layer testable
 * with plain JVM fakes, and means a user pointing VoidFit at a local Ollama box
 * and a user pointing it at OpenRouter run through exactly the same code path.
 */
interface AiProvider {
    /**
     * Sends one completion request.
     *
     * Implementations must never throw for ordinary network/API failures — they
     * collapse into [AiResult.Failure] so the caller can fall back to the
     * deterministic path. Cancellation is the one exception and must propagate.
     */
    suspend fun complete(endpoint: AiEndpoint, request: AiRequest): AiResult

    /**
     * Cheap liveness probe used by "Test Connection".
     *
     * The default implementation sends a one-word completion, which is the only
     * probe that proves the key, the model id *and* the base URL all work.
     */
    suspend fun probe(endpoint: AiEndpoint, model: String): AiResult =
        complete(
            endpoint = endpoint,
            request = AiRequest(
                model = model,
                messages = listOf(AiMessage(AiRole.USER, "ping")),
                maxTokens = 8,
                temperature = 0.0,
            ),
        )
}

/**
 * A resolved OpenAI-compatible endpoint.
 *
 * The API key lives here rather than in [AiRequest] so it is impossible to
 * accidentally serialise a request body (that goes to a log, a crash report or a
 * backup) with credentials attached. [toString] is overridden to redact the key
 * for the same reason: an endpoint object landing in an exception message must
 * not leak it.
 */
data class AiEndpoint(
    val baseUrl: String,
    val apiKey: String,
) {
    /** Base URL with the trailing slash removed so path joins never double up. */
    val normalizedBaseUrl: String get() = baseUrl.trim().trimEnd('/')

    override fun toString(): String =
        "AiEndpoint(baseUrl=$normalizedBaseUrl, apiKey=${if (apiKey.isBlank()) "none" else "redacted"})"
}

/** Message roles accepted by the OpenAI chat-completions schema. */
enum class AiRole(val wireName: String) {
    SYSTEM("system"),
    USER("user"),
    ASSISTANT("assistant"),
}

/**
 * One chat message.
 *
 * [imageBase64Jpeg] turns this into a multimodal message. It is a raw base64
 * payload (no data-URI prefix) because that is what both the OpenAI and Gemini
 * compatibility layers accept, and it keeps the request DTO honest.
 */
data class AiMessage(
    val role: AiRole,
    val text: String,
    val imageBase64Jpeg: String? = null,
)

/** One completion request. */
data class AiRequest(
    val model: String,
    val messages: List<AiMessage>,
    val temperature: Double = 0.2,
    val maxTokens: Int = 900,
    /**
     * Asks the server for JSON output. Providers that do not support
     * `response_format` ignore it; the parser is lenient either way.
     */
    val jsonOnly: Boolean = false,
) {
    init {
        require(model.isNotBlank()) { "A model id is required" }
        require(messages.isNotEmpty()) { "At least one message is required" }
    }
}

/** What the model said, or why it did not. */
sealed interface AiResult {

    data class Success(
        val text: String,
        val latencyMs: Long,
        val model: String? = null,
    ) : AiResult

    data class Failure(
        val kind: AiErrorKind,
        val detail: String? = null,
    ) : AiResult {
        /** A sentence safe to show in the UI — never a raw server body. */
        val userMessage: String get() = kind.userMessage
    }
}

/**
 * The failure taxonomy the UI needs to distinguish.
 *
 * Each value maps to a concrete thing the user can fix, which is the whole point
 * of "Test Connection": a 401 is a typo in the key, a 404 is a typo in the model
 * id, a 429 is billing/quota, and a timeout is a wrong base URL or a flat network.
 */
enum class AiErrorKind(val userMessage: String) {
    NOT_CONFIGURED(
        "AI is not configured. Add a base URL, API key and model id in AI settings.",
    ),
    UNAUTHORIZED(
        "The API key was rejected (401). Check the key and that it belongs to this provider.",
    ),
    MODEL_NOT_FOUND(
        "That model was not found (404). Check the model id — it is case-sensitive on most providers.",
    ),
    RATE_LIMITED(
        "The provider is rate limiting or the account is out of credit (429). Try again later.",
    ),
    TIMEOUT(
        "The request timed out. Check the base URL and your connection — or try a faster model.",
    ),
    OFFLINE(
        "No connection to the AI provider. Check your network, or turn AI off to keep logging offline.",
    ),
    SERVER(
        "The provider returned a server error. Try again in a moment.",
    ),
    INVALID_RESPONSE(
        "The provider replied with something that was not a usable completion.",
    ),
    BAD_REQUEST(
        "The provider rejected the request (400). Check the base URL and model id.",
    ),
}
