package com.voidstack.fitness.data.off

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import kotlin.coroutines.cancellation.CancellationException

/** The single place the Open Food Facts base URL is defined. */
object OffConfig {
    const val BASE_URL = "https://world.openfoodfacts.org"

    /**
     * Open Food Facts asks API consumers to identify themselves so they can
     * contact a client whose traffic is misbehaving. This header is part of
     * their terms for automated access.
     */
    const val USER_AGENT = "VoidFit/1.0 (https://github.com/AadiVIP/VoidFit)"

    /** OFF caps `page_size` at 100 for search. */
    const val MAX_SEARCH_PAGE = 50

    const val TIMEOUT_MS = 15_000L
}

/** One page of search results plus the total the server reported. */
data class OffSearchPage(
    val products: List<OffProduct>,
    val totalCount: Int,
    val page: Int,
    val pageSize: Int,
) {
    /** True when another page exists beyond this one. */
    val hasMore: Boolean get() = page * pageSize < totalCount
}

/**
 * Thin, honest Open Food Facts client.
 *
 * It performs no caching and no mapping — [OffRepository] owns both — so this
 * class stays a testable description of the HTTP contract. Every failure mode
 * collapses to `null`/empty rather than throwing, because a barcode scan that
 * hits a rate limit should show "not found", not crash the scanner.
 */
class OpenFoodFactsClient(
    private val httpClient: HttpClient = defaultClient(),
) {

    /**
     * Product lookup by barcode.
     *
     * @return the product when OFF knows the code and it has a name, else null.
     */
    suspend fun fetchProduct(barcode: String): OffProduct? {
        val cleaned = barcode.trim()
        if (cleaned.isEmpty()) return null
        return try {
            val response: HttpResponse = httpClient.get(
                "${OffConfig.BASE_URL}/api/v2/product/$cleaned.json",
            ) {
                parameter("fields", PRODUCT_FIELDS)
            }
            // OFF answers 404 for unknown barcodes; both that and a 200 with
            // status 0 mean "we do not have this product".
            if (response.status != HttpStatusCode.OK) return null
            val body = response.body<OffResponse>()
            if (body.status != 1) return null
            body.product?.takeIf { it.displayName?.isNotBlank() == true }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Full-text product search.
     *
     * @param query user text; blank yields an empty page without a round trip.
     */
    suspend fun search(
        query: String,
        page: Int = 1,
        pageSize: Int = 20,
        countryTag: String? = "india",
    ): OffSearchPage {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) {
            return OffSearchPage(emptyList(), 0, page, pageSize)
        }
        val safeSize = pageSize.coerceIn(1, OffConfig.MAX_SEARCH_PAGE)
        val safePage = page.coerceAtLeast(1)
        return try {
            val response: HttpResponse = httpClient.get(
                "${OffConfig.BASE_URL}/cgi/search.pl",
            ) {
                parameter("search_terms", cleaned)
                parameter("search_simple", 1)
                parameter("action", "process")
                parameter("json", 1)
                parameter("page", safePage)
                parameter("page_size", safeSize)
                parameter("fields", PRODUCT_FIELDS)
                // Biasing to the user's country keeps results relevant: a search
                // for "paneer" should not return a German cheese. OFF exposes this
                // as a generic numbered tag filter.
                if (!countryTag.isNullOrBlank()) {
                    parameter("tagtype_0", "countries")
                    parameter("tag_contains_0", "contains")
                    parameter("tag_0", countryTag)
                }
            }
            if (response.status != HttpStatusCode.OK) {
                return OffSearchPage(emptyList(), 0, safePage, safeSize)
            }
            val body = response.body<OffSearchResponse>()
            val usable = body.products.filter { it.displayName?.isNotBlank() == true }
            OffSearchPage(
                products = usable,
                totalCount = body.count,
                page = safePage,
                pageSize = safeSize,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            OffSearchPage(emptyList(), 0, safePage, safeSize)
        }
    }

    fun close() {
        httpClient.close()
    }

    companion object {
        /**
         * Requested projection. Asking for explicit fields cuts the payload from
         * tens of kilobytes per product to a few hundred bytes, which matters a
         * lot on mobile data and on OFF's own rate limits.
         */
        private const val PRODUCT_FIELDS = "code,product_name,product_name_en,generic_name," +
            "brands,categories,quantity,serving_size,serving_quantity,image_url," +
            "nutriscore_grade,nutriments"

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
            explicitNulls = false
        }

        /** Shared construction so the JSON and UA config cannot drift per call site. */
        fun defaultClient(engine: HttpClientEngine? = null): HttpClient {
            val config: io.ktor.client.HttpClientConfig<*>.() -> Unit = {
                expectSuccess = false
                install(UserAgent) { agent = OffConfig.USER_AGENT }
                install(ContentNegotiation) { json(json) }
                install(HttpTimeout) {
                    requestTimeoutMillis = OffConfig.TIMEOUT_MS
                    connectTimeoutMillis = OffConfig.TIMEOUT_MS
                    socketTimeoutMillis = OffConfig.TIMEOUT_MS
                }
            }
            return if (engine != null) HttpClient(engine, config) else HttpClient(OkHttp, config)
        }
    }
}
