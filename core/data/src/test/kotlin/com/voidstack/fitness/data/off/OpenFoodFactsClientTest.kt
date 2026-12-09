package com.voidstack.fitness.data.off

import com.google.common.truth.Truth.assertThat
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * Open Food Facts client behaviour against a mocked HTTP engine.
 *
 * The client's job is to be *predictable* in the face of a crowd-sourced API that
 * returns 404s, string-typed numbers, and products with no name. Each test here
 * pins one of those realities.
 */
class OpenFoodFactsClientTest {

    private fun client(handler: suspend io.ktor.client.engine.mock.MockRequestHandleScope.(io.ktor.client.request.HttpRequestData) -> io.ktor.client.request.HttpResponseData): OpenFoodFactsClient {
        val engine = MockEngine { request -> handler(request) }
        return OpenFoodFactsClient(OpenFoodFactsClient.defaultClient(engine))
    }

    private fun jsonBody(body: String) = headersOf(HttpHeaders.ContentType, "application/json")

    // ------------------------------------------------------------- lookup

    @Test
    fun `barcode lookup returns a named product`() = runTest {
        val client = client {
            respond(
                content = """
                    {"status":1,"code":"8901234567890","product":{
                      "code":"8901234567890","product_name":"Amul Butter",
                      "brands":"Amul","serving_size":"10 g","serving_quantity":"10",
                      "nutriments":{"energy-kcal_100g":717,"proteins_100g":0.5,
                        "carbohydrates_100g":0.1,"fat_100g":81.1,"saturated-fat_100g":51}
                    }}
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = jsonBody(""),
            )
        }
        val product = client.fetchProduct("8901234567890")
        assertThat(product).isNotNull()
        assertThat(product!!.displayName).isEqualTo("Amul Butter")
        assertThat(product.primaryBrand).isEqualTo("Amul")
        assertThat(product.nutriments?.energyKcal100g?.value).isEqualTo(717.0)
    }

    @Test
    fun `unknown barcode returns null on a 404`() = runTest {
        val client = client { respondError(HttpStatusCode.NotFound) }
        assertThat(client.fetchProduct("0000000000000")).isNull()
    }

    @Test
    fun `product with status zero is treated as not found`() = runTest {
        val client = client {
            respond("""{"status":0,"status_verbose":"product not found"}""", HttpStatusCode.OK, jsonBody(""))
        }
        assertThat(client.fetchProduct("123")).isNull()
    }

    @Test
    fun `product without a name is rejected`() = runTest {
        val client = client {
            respond(
                """{"status":1,"product":{"code":"123","nutriments":{"energy-kcal_100g":100}}}""",
                HttpStatusCode.OK,
                jsonBody(""),
            )
        }
        assertThat(client.fetchProduct("123")).isNull()
    }

    @Test
    fun `blank barcode makes no request`() = runTest {
        var called = false
        val client = client {
            called = true
            respondError(HttpStatusCode.NotFound)
        }
        assertThat(client.fetchProduct("   ")).isNull()
        assertThat(called).isFalse()
    }

    @Test
    fun `network exception is swallowed and returns null`() = runTest {
        val client = client { throw java.io.IOException("no network") }
        assertThat(client.fetchProduct("123")).isNull()
    }

    @Test
    fun `request sends the required user agent header`() = runTest {
        var seenAgent: String? = null
        val client = client { request ->
            seenAgent = request.headers[HttpHeaders.UserAgent]
            respond("""{"status":0}""", HttpStatusCode.OK, jsonBody(""))
        }
        client.fetchProduct("123")
        assertThat(seenAgent).isEqualTo(OffConfig.USER_AGENT)
    }

    @Test
    fun `user agent identifies the app and its repository`() {
        assertThat(OffConfig.USER_AGENT).contains("VoidFit")
        assertThat(OffConfig.USER_AGENT).contains("github.com")
    }

    @Test
    fun `lookup requests the product v2 endpoint for the given barcode`() = runTest {
        var path: String? = null
        val client = client { request ->
            path = request.url.encodedPath
            respond("""{"status":0}""", HttpStatusCode.OK, jsonBody(""))
        }
        client.fetchProduct("8901234567890")
        assertThat(path).isEqualTo("/api/v2/product/8901234567890.json")
    }

    // ------------------------------------------------------------- search

    @Test
    fun `search returns usable products and the reported total`() = runTest {
        val client = client {
            respond(
                """
                {"count":42,"page":1,"page_size":20,"products":[
                  {"code":"1","product_name":"Paneer"},
                  {"code":"2","product_name":"Paneer Tikka"},
                  {"code":"3","product_name":""}
                ]}
                """.trimIndent(),
                HttpStatusCode.OK,
                jsonBody(""),
            )
        }
        val page = client.search("paneer")
        assertThat(page.totalCount).isEqualTo(42)
        // The unnamed product is filtered out.
        assertThat(page.products).hasSize(2)
        assertThat(page.hasMore).isTrue()
    }

    @Test
    fun `blank search makes no request`() = runTest {
        var called = false
        val client = client {
            called = true
            respond("""{"count":0,"products":[]}""", HttpStatusCode.OK, jsonBody(""))
        }
        val page = client.search("   ")
        assertThat(page.products).isEmpty()
        assertThat(called).isFalse()
    }

    @Test
    fun `search clamps page size to the API maximum`() = runTest {
        var requestedSize: String? = null
        val client = client { request ->
            requestedSize = request.url.parameters["page_size"]
            respond("""{"count":0,"products":[]}""", HttpStatusCode.OK, jsonBody(""))
        }
        client.search("paneer", pageSize = 500)
        assertThat(requestedSize!!.toInt()).isAtMost(OffConfig.MAX_SEARCH_PAGE)
    }

    @Test
    fun `search sends the country filter when one is supplied`() = runTest {
        val params = mutableMapOf<String, String?>()
        val client = client { request ->
            request.url.parameters.names().forEach { name ->
                params[name] = request.url.parameters[name]
            }
            respond("""{"count":0,"products":[]}""", HttpStatusCode.OK, jsonBody(""))
        }
        client.search("paneer", countryTag = "india")
        assertThat(params["tag_0"]).isEqualTo("india")
        assertThat(params["tagtype_0"]).isEqualTo("countries")
    }

    @Test
    fun `search omits the country filter when null`() = runTest {
        val names = mutableListOf<String>()
        val client = client { request ->
            names += request.url.parameters.names()
            respond("""{"count":0,"products":[]}""", HttpStatusCode.OK, jsonBody(""))
        }
        client.search("paneer", countryTag = null)
        assertThat(names).doesNotContain("tag_0")
    }

    @Test
    fun `search failure yields an empty page not an exception`() = runTest {
        val client = client { respondError(HttpStatusCode.InternalServerError) }
        val page = client.search("paneer")
        assertThat(page.products).isEmpty()
        assertThat(page.totalCount).isEqualTo(0)
    }

    @Test
    fun `last page reports no more results`() = runTest {
        val client = client {
            respond(
                """{"count":2,"page":1,"page_size":20,"products":[
                    {"code":"1","product_name":"A"},{"code":"2","product_name":"B"}]}""",
                HttpStatusCode.OK,
                jsonBody(""),
            )
        }
        assertThat(client.search("x").hasMore).isFalse()
    }

    // ------------------------------------------------ number coercion shapes

    @Test
    fun `string encoded nutrient values are parsed`() = runTest {
        val client = client {
            respond(
                """
                {"status":1,"product":{"code":"9","product_name":"Weird",
                  "nutriments":{"energy-kcal_100g":"250","proteins_100g":"10.5",
                    "carbohydrates_100g":"","fat_100g":"3,5"}}}
                """.trimIndent(),
                HttpStatusCode.OK,
                jsonBody(""),
            )
        }
        val product = client.fetchProduct("9")!!
        assertThat(product.nutriments?.energyKcal100g?.value).isEqualTo(250.0)
        assertThat(product.nutriments?.proteins100g?.value).isEqualTo(10.5)
        // An empty string is treated as absent, not as zero.
        assertThat(product.nutriments?.carbohydrates100g?.value).isNaN()
        // A European decimal comma is accepted.
        assertThat(product.nutriments?.fat100g?.value).isEqualTo(3.5)
    }

    @Test
    fun `numeric and string forms deserialize identically`() = runTest {
        assertThat(StringNumber.parse("12.5")?.value).isEqualTo(12.5)
        assertThat(StringNumber.parse(" 12.5 ")?.value).isEqualTo(12.5)
        assertThat(StringNumber.parse("12,5")?.value).isEqualTo(12.5)
        assertThat(StringNumber.parse("abc")).isNull()
        assertThat(StringNumber.parse("")).isNull()
        assertThat(StringNumber.parse(null)).isNull()
    }

    @Test
    fun `search requests the compact field projection`() = runTest {
        var fields: String? = null
        val client = client { request ->
            fields = request.url.parameters["fields"]
            respond("""{"count":0,"products":[]}""", HttpStatusCode.OK, jsonBody(""))
        }
        client.search("paneer")
        assertThat(fields).contains("product_name")
        assertThat(fields).contains("nutriments")
    }
}
