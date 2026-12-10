package com.voidstack.fitness.data.ai

import com.voidstack.fitness.domain.ai.AiEndpoint
import com.voidstack.fitness.domain.ai.AiErrorKind
import com.voidstack.fitness.domain.ai.AiMessage
import com.voidstack.fitness.domain.ai.AiProvider
import com.voidstack.fitness.domain.ai.AiRequest
import com.voidstack.fitness.domain.ai.AiResult
import com.voidstack.fitness.domain.ai.AiRole
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * The one HTTP implementation of [AiProvider].
 *
 * Speaks the OpenAI `/chat/completions` dialect, which OpenRouter, Gemini's
 * compatibility layer, NVIDIA NIM, OpenAI itself and Ollama all accept. There is
 * no per-provider branching here — the differences that matter (base path, model
 * names, auth) are configuration, and pretending otherwise is how a "pluggable"
 * layer ends up with five copies of the same request builder.
 *
 * Failure handling is the real product here. Every failure mode collapses into
 * one [AiErrorKind], because the caller's decision is always the same — "fall
 * back to the deterministic path and tell the user which knob to check" — and the
 * UI must never receive a raw provider stack trace.
 */
class OpenAiCompatibleAiProvider(
    private val httpClient: HttpClient = defaultClient(),
    /** Hard ceiling on a single request, independent of the socket timeouts. */
    private val requestTimeoutMs: Long = 60_000L,
) : AiProvider {

    override suspend fun complete(endpoint: AiEndpoint, request: AiRequest): AiResult {
        if (endpoint.normalizedBaseUrl.isBlank()) {
            return AiResult.Failure(AiErrorKind.NOT_CONFIGURED)
        }
        if (request.model.isBlank()) {
            return AiResult.Failure(AiErrorKind.NOT_CONFIGURED)
        }

        val started = System.nanoTime()
        val response = try {
            withTimeoutOrNull(requestTimeoutMs) {
                httpClient.post("${endpoint.normalizedBaseUrl}/chat/completions") {
                    header("Authorization", "Bearer ${endpoint.apiKey}")
                    // OpenRouter asks for attribution headers; harmless elsewhere.
                    header("HTTP-Referer", "https://github.com/AadiVIP/VoidFit")
                    header("X-Title", "VoidFit")
                    setBody(
                        TextContent(
                            text = buildPayload(request),
                            contentType = ContentType.Application.Json,
                        ),
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            return AiResult.Failure(AiErrorKind.TIMEOUT)
        } catch (e: UnknownHostException) {
            return AiResult.Failure(AiErrorKind.OFFLINE)
        } catch (e: IOException) {
            return AiResult.Failure(AiErrorKind.OFFLINE, e.javaClass.simpleName)
        } catch (e: Exception) {
            return AiResult.Failure(AiErrorKind.OFFLINE, e.javaClass.simpleName)
        } ?: return AiResult.Failure(AiErrorKind.TIMEOUT)

        val latency = (System.nanoTime() - started) / 1_000_000

        if (!response.status.isSuccess()) {
            // Drain the body so the connection is reusable, but never surface it:
            // provider error text can echo parts of the request back.
            runCatching { response.bodyAsText() }
            return AiResult.Failure(kindFor(response.status))
        }

        val body = runCatching { response.bodyAsText() }.getOrNull()
            ?: return AiResult.Failure(AiErrorKind.INVALID_RESPONSE)

        val content = extractContent(body)
            ?: return AiResult.Failure(AiErrorKind.INVALID_RESPONSE)
        if (content.isBlank()) {
            return AiResult.Failure(AiErrorKind.INVALID_RESPONSE, "empty completion")
        }

        val model = runCatching {
            json.parseToJsonElement(body).jsonObject["model"]?.jsonPrimitive?.content
        }.getOrNull()

        return AiResult.Success(text = content, latencyMs = latency, model = model)
    }

    /** Maps an HTTP status onto the smallest set of cases a user can act on. */
    private fun kindFor(status: HttpStatusCode): AiErrorKind = when (status.value) {
        400, 422 -> AiErrorKind.BAD_REQUEST
        401, 403 -> AiErrorKind.UNAUTHORIZED
        404 -> AiErrorKind.MODEL_NOT_FOUND
        408, 504 -> AiErrorKind.TIMEOUT
        429 -> AiErrorKind.RATE_LIMITED
        500, 502, 503 -> AiErrorKind.SERVER
        else -> if (status.value >= 500) AiErrorKind.SERVER else AiErrorKind.BAD_REQUEST
    }

    /**
     * Pulls `choices[0].message.content` out of the envelope.
     *
     * Handles the three shapes that actually occur in the wild: a plain string, a
     * content-part array (Gemini compatibility), and a reasoning-then-content
     * array where the text block is not first.
     */
    private fun extractContent(body: String): String? = runCatching {
        val root = json.parseToJsonElement(body).jsonObject
        val choices = root["choices"]?.jsonArray ?: return@runCatching null
        val first = choices.firstOrNull()?.jsonObject ?: return@runCatching null
        val message = first["message"]?.jsonObject ?: return@runCatching null
        when (val content = message["content"]) {
            is kotlinx.serialization.json.JsonPrimitive -> content.content
            is JsonArray -> content.mapNotNull { part ->
                val obj = part as? JsonObject ?: return@mapNotNull null
                obj["text"]?.jsonPrimitive?.content
            }.joinToString("")
            else -> first["text"]?.jsonPrimitive?.content
        }
    }.getOrNull()

    /** Serialises a request without ever touching the key (that is a header). */
    private fun buildPayload(request: AiRequest): String {
        val payload = buildJsonObject {
            put("model", request.model)
            put("temperature", request.temperature)
            put("max_tokens", request.maxTokens)
            put("stream", false)
            if (request.jsonOnly) {
                putJsonObject("response_format") { put("type", "json_object") }
            }
            putJsonArray("messages") {
                request.messages.forEach { message -> add(message.toJson()) }
            }
        }
        return payload.toString()
    }

    private fun AiMessage.toJson(): JsonObject = buildJsonObject {
        put("role", role.wireName)
        val image = imageBase64Jpeg
        if (image.isNullOrBlank()) {
            put("content", text)
        } else {
            putJsonArray("content") {
                addJsonObject {
                    put("type", "text")
                    put("text", text)
                }
                addJsonObject {
                    put("type", "image_url")
                    putJsonObject("image_url") {
                        put("url", "data:image/jpeg;base64,$image")
                    }
                }
            }
        }
    }

    fun close() {
        runCatching { httpClient.close() }
    }

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            explicitNulls = false
        }

        /** Timeouts are short on purpose: a stalled AI call must not stall a log. */
        fun defaultClient(engine: HttpClientEngine? = null): HttpClient {
            val config: io.ktor.client.HttpClientConfig<*>.() -> Unit = {
                expectSuccess = false
                install(HttpTimeout) {
                    connectTimeoutMillis = 15_000
                    socketTimeoutMillis = 60_000
                    requestTimeoutMillis = 60_000
                }
            }
            return if (engine != null) HttpClient(engine, config) else HttpClient(OkHttp, config)
        }

        /** The role ordering the chat-completions schema expects. */
        internal fun orderedRoles(messages: List<AiMessage>): List<AiRole> = messages.map { it.role }
    }
}
