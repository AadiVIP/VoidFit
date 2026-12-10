package com.voidstack.fitness.data.ai

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.domain.ai.AiEndpoint
import com.voidstack.fitness.domain.ai.AiErrorKind
import com.voidstack.fitness.domain.ai.AiMessage
import com.voidstack.fitness.domain.ai.AiRequest
import com.voidstack.fitness.domain.ai.AiResult
import com.voidstack.fitness.domain.ai.AiRole
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Test

/**
 * HTTP behaviour of the one provider, pinned against canned responses.
 *
 * The point is not "does Ktor work" — it is that every provider failure lands on
 * a specific [AiErrorKind] the UI has a sentence for, and that the API key only
 * ever travels in a header.
 */
class OpenAiCompatibleAiProviderTest {

    private val endpoint = AiEndpoint("https://example.invalid/v1", "sk-test-key")

    private fun request(model: String = "test-model") = AiRequest(
        model = model,
        messages = listOf(AiMessage(AiRole.USER, "hello")),
    )

    private fun provider(
        status: HttpStatusCode = HttpStatusCode.OK,
        body: String = completionJson("hi"),
        onRequest: (HttpRequestData) -> Unit = {},
    ): OpenAiCompatibleAiProvider {
        val engine = MockEngine { httpRequest ->
            onRequest(httpRequest)
            if (status.value >= 400) {
                respondError(status)
            } else {
                respond(
                    content = body,
                    status = status,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        return OpenAiCompatibleAiProvider(httpClient = OpenAiCompatibleAiProvider.defaultClient(engine))
    }

    /**
     * Builds a completion envelope with the content properly JSON-escaped.
     *
     * Hand-stitching quotes here once produced `"content":"["rice"]"`, which the
     * provider correctly refused to parse — a test bug that looked like a
     * provider bug for ten minutes.
     */
    private fun completionJson(content: String, model: String = "test-model"): String =
        buildJsonObject {
            put("model", JsonPrimitive(model))
            put(
                "choices",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put(
                                "message",
                                buildJsonObject {
                                    put("role", JsonPrimitive("assistant"))
                                    put("content", JsonPrimitive(content))
                                },
                            )
                        },
                    )
                },
            )
        }.toString()

    @Test
    fun `successful completion returns the text`() = runBlocking {
        val result = provider(body = completionJson("[\"rice\"]")).complete(endpoint, request())
        assertThat(result).isInstanceOf(AiResult.Success::class.java)
        val success = result as AiResult.Success
        assertThat(success.text).isEqualTo("[\"rice\"]")
        assertThat(success.model).isEqualTo("test-model")
        assertThat(success.latencyMs).isAtLeast(0)
    }

    @Test
    fun `content-part array is joined`() = runBlocking {
        val body = """
            {"choices":[{"message":{"content":[{"type":"text","text":"ri"},{"type":"text","text":"ce"}]}}]}
        """.trimIndent()
        val success = provider(body = body).complete(endpoint, request()) as AiResult.Success
        assertThat(success.text).isEqualTo("rice")
    }

    @Test
    fun `key travels in the authorization header`() = runBlocking {
        var seenAuth: String? = null
        val provider = provider(onRequest = { req -> seenAuth = req.headers[HttpHeaders.Authorization] })
        provider.complete(endpoint, request())
        assertThat(seenAuth).isEqualTo("Bearer sk-test-key")
    }

    @Test
    fun `401 maps to unauthorized`() = runBlocking {
        assertKind(HttpStatusCode.Unauthorized, AiErrorKind.UNAUTHORIZED)
    }

    @Test
    fun `403 maps to unauthorized`() = runBlocking {
        assertKind(HttpStatusCode.Forbidden, AiErrorKind.UNAUTHORIZED)
    }

    @Test
    fun `404 maps to model not found`() = runBlocking {
        assertKind(HttpStatusCode.NotFound, AiErrorKind.MODEL_NOT_FOUND)
    }

    @Test
    fun `429 maps to rate limited`() = runBlocking {
        assertKind(HttpStatusCode.TooManyRequests, AiErrorKind.RATE_LIMITED)
    }

    @Test
    fun `400 maps to bad request`() = runBlocking {
        assertKind(HttpStatusCode.BadRequest, AiErrorKind.BAD_REQUEST)
    }

    @Test
    fun `500 maps to server error`() = runBlocking {
        assertKind(HttpStatusCode.InternalServerError, AiErrorKind.SERVER)
    }

    @Test
    fun `503 maps to server error`() = runBlocking {
        assertKind(HttpStatusCode.ServiceUnavailable, AiErrorKind.SERVER)
    }

    @Test
    fun `unparseable success body maps to invalid response`() = runBlocking {
        val result = provider(body = "<html>not json</html>").complete(endpoint, request())
        assertThat((result as AiResult.Failure).kind).isEqualTo(AiErrorKind.INVALID_RESPONSE)
    }

    @Test
    fun `empty completion maps to invalid response`() = runBlocking {
        val result = provider(body = completionJson("")).complete(endpoint, request())
        assertThat((result as AiResult.Failure).kind).isEqualTo(AiErrorKind.INVALID_RESPONSE)
    }

    @Test
    fun `blank base url is rejected before any request`() = runBlocking {
        var called = false
        val provider = provider(onRequest = { called = true })
        val result = provider.complete(AiEndpoint("", "k"), request())
        assertThat((result as AiResult.Failure).kind).isEqualTo(AiErrorKind.NOT_CONFIGURED)
        assertThat(called).isFalse()
    }

    @Test
    fun `a blank model cannot even be constructed into a request`() {
        // The invariant is enforced at the type, so the provider never has to
        // guard against it: no request without a model can exist.
        val built = runCatching {
            AiRequest(model = "   ", messages = listOf(AiMessage(AiRole.USER, "hi")))
        }
        assertThat(built.isFailure).isTrue()
    }

    @Test
    fun `jsonOnly adds a response_format hint`() = runBlocking {
        var payload: String? = null
        val engine = MockEngine { httpRequest ->
            payload = (httpRequest.body as? io.ktor.http.content.TextContent)?.text
            respond(
                content = completionJson("[]"),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val provider = OpenAiCompatibleAiProvider(
            httpClient = OpenAiCompatibleAiProvider.defaultClient(engine),
        )
        provider.complete(endpoint, request().copy(jsonOnly = true))
        assertThat(payload).contains("response_format")
        assertThat(payload).doesNotContain("sk-test-key")
    }

    private suspend fun assertKind(status: HttpStatusCode, expected: AiErrorKind) {
        val result = provider(status = status).complete(endpoint, request())
        assertThat(result).isInstanceOf(AiResult.Failure::class.java)
        assertThat((result as AiResult.Failure).kind).isEqualTo(expected)
    }
}
