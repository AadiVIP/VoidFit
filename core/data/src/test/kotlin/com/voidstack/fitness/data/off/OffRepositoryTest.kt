package com.voidstack.fitness.data.off

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.database.entity.FoodEntity
import com.voidstack.fitness.database.entity.FoodSource
import com.voidstack.fitness.database.entity.NutrientColumns
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Cache behaviour of [OffRepository].
 *
 * The user-visible promise is "scan once, works offline forever". These tests
 * verify that promise mechanically: the second lookup must not touch the network,
 * and a stale cache must still be served when the network is down.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OffRepositoryTest {

    private lateinit var db: VoidFitDatabase

    @Before
    fun setUp() {
        db = DatabaseProvider.createInMemory(ApplicationProvider.getApplicationContext<Context>())
    }

    @After
    fun tearDown() = db.close()

    private val productJson = """
        {"status":1,"code":"111","product":{
          "code":"111","product_name":"Cached Paneer","brands":"TestBrand",
          "serving_size":"50 g","serving_quantity":"50",
          "nutriments":{"energy-kcal_100g":296,"proteins_100g":18.3,
            "carbohydrates_100g":3.4,"fat_100g":22.8,"saturated-fat_100g":14}
        }}
    """.trimIndent()

    private fun repository(
        clock: () -> Long = { 1_000_000L },
        handler: suspend io.ktor.client.engine.mock.MockRequestHandleScope.(io.ktor.client.request.HttpRequestData) -> io.ktor.client.request.HttpResponseData,
    ): OffRepository {
        val client = OpenFoodFactsClient(
            OpenFoodFactsClient.defaultClient(MockEngine { request -> handler(request) }),
        )
        return OffRepository(client, db.foodDao(), clock)
    }

    private fun ok() = headersOf(HttpHeaders.ContentType, "application/json")

    private companion object {
        const val NOW = 1_000_000L
    }

    @Test
    fun `first lookup fetches and caches the product`() = runTest {
        var calls = 0
        val repo = repository {
            calls++
            respond(productJson, HttpStatusCode.OK, ok())
        }
        val food = repo.lookupBarcode("111")
        assertThat(food).isNotNull()
        assertThat(food!!.name).isEqualTo("Cached Paneer")
        assertThat(calls).isEqualTo(1)
        assertThat(db.foodDao().findByBarcode("111")).isNotNull()
    }

    @Test
    fun `second lookup is served from the cache without a request`() = runTest {
        var calls = 0
        val repo = repository {
            calls++
            respond(productJson, HttpStatusCode.OK, ok())
        }
        repo.lookupBarcode("111")
        val second = repo.lookupBarcode("111")
        assertThat(second).isNotNull()
        assertThat(calls).isEqualTo(1)
    }

    @Test
    fun `repeat lookup after a network failure still returns the cached row`() = runTest {
        // Seed the cache through a successful call first.
        var fail = false
        val repo = repository {
            if (fail) respondError(HttpStatusCode.ServiceUnavailable)
            else respond(productJson, HttpStatusCode.OK, ok())
        }
        repo.lookupBarcode("111")

        // Age the cached row past the refresh window, then take the network down.
        val cached = db.foodDao().findByBarcode("111")!!
        db.foodDao().upsert(cached.copy(updatedAt = 0L))
        fail = true

        val offline = repo.lookupBarcode("111")
        assertThat(offline).isNotNull()
        assertThat(offline!!.name).isEqualTo("Cached Paneer")
    }

    @Test
    fun `unknown barcode with no cache returns null`() = runTest {
        val repo = repository { respondError(HttpStatusCode.NotFound) }
        assertThat(repo.lookupBarcode("999")).isNull()
    }

    @Test
    fun `stale cached row is refreshed from the network`() = runTest {
        // The clock is fixed, so the row is aged by rewriting its updated_at far
        // into the past rather than by advancing time.
        var servedName = "Cached Paneer"
        val repo = repository(
            clock = { NOW },
            handler = {
                respond(
                    productJson.replace("Cached Paneer", servedName),
                    HttpStatusCode.OK,
                    ok(),
                )
            },
        )
        repo.lookupBarcode("111")
        val cached = db.foodDao().findByBarcode("111")!!
        db.foodDao().upsert(
            cached.copy(updatedAt = NOW - OffRepository.REFRESH_INTERVAL_MS - 1),
        )

        servedName = "Fresh Paneer"
        val refreshed = repo.lookupBarcode("111")
        assertThat(refreshed!!.name).isEqualTo("Fresh Paneer")
        // And the refreshed row is now inside the window again.
        assertThat(db.foodDao().findByBarcode("111")!!.updatedAt).isEqualTo(NOW)
    }

    @Test
    fun `user created food with the same barcode is never overwritten`() = runTest {
        db.foodDao().upsert(
            FoodEntity(
                id = "user_1",
                name = "My own paneer",
                nameNormalized = "my own paneer",
                barcode = "111",
                servingGrams = 100.0,
                nutrients = NutrientColumns(caloriesKcal = 300.0),
                source = FoodSource.USER,
                isUserCreated = true,
            ),
        )
        val repo = repository { respond(productJson, HttpStatusCode.OK, ok()) }
        val food = repo.lookupBarcode("111")
        assertThat(food!!.name).isEqualTo("My own paneer")
        assertThat(db.foodDao().count()).isEqualTo(1)
    }

    @Test
    fun `search caches every returned product`() = runTest {
        val repo = repository {
            respond(
                """
                {"count":2,"products":[
                  {"code":"201","product_name":"Product A",
                   "nutriments":{"energy-kcal_100g":100}},
                  {"code":"202","product_name":"Product B",
                   "nutriments":{"energy-kcal_100g":200}}
                ]}
                """.trimIndent(),
                HttpStatusCode.OK,
                ok(),
            )
        }
        val page = repo.search("product")
        assertThat(page.products).hasSize(2)
        assertThat(db.foodDao().findByBarcode("201")).isNotNull()
        assertThat(db.foodDao().findByBarcode("202")).isNotNull()
        assertThat(db.foodDao().countBySource(FoodSource.OPEN_FOOD_FACTS)).isEqualTo(2)
    }

    @Test
    fun `search with no usable products caches nothing`() = runTest {
        val repo = repository {
            respond(
                """{"count":1,"products":[{"code":"301","product_name":"",
                    "nutriments":{"energy-kcal_100g":100}}]}""",
                HttpStatusCode.OK,
                ok(),
            )
        }
        repo.search("nothing")
        assertThat(db.foodDao().count()).isEqualTo(0)
    }

    @Test
    fun `cached products are searchable through the local fts index`() = runTest {
        val repo = repository { respond(productJson, HttpStatusCode.OK, ok()) }
        repo.lookupBarcode("111")

        val hits = db.foodDao().search("\"paneer\"*", 10)
        assertThat(hits.map { it.name }).contains("Cached Paneer")
    }

    @Test
    fun `blank barcode never reaches the network`() = runTest {
        var calls = 0
        val repo = repository {
            calls++
            respondError(HttpStatusCode.NotFound)
        }
        assertThat(repo.lookupBarcode("")).isNull()
        assertThat(calls).isEqualTo(0)
    }
}
