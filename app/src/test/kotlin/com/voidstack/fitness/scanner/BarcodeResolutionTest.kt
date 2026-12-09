package com.voidstack.fitness.scanner

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.entity.FoodEntity
import com.voidstack.fitness.database.entity.NutrientColumns
import com.voidstack.fitness.database.mapper.FoodModel
import com.voidstack.fitness.domain.model.Nutrients
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * Barcode resolution order: local first, network only when local misses.
 *
 * The user promise is that a previously scanned product works in a basement.
 * That only holds if a local row short-circuits the remote call, so these tests
 * count remote invocations rather than trusting the happy path.
 */
class BarcodeResolutionTest {

    private val entity = FoodEntity(
        id = "food-1",
        name = "Protein bar",
        nameNormalized = "protein bar",
        barcode = "0123456789012",
        servingGrams = 40.0,
        servingDescription = "40 g",
        nutrients = NutrientColumns.from(
            Nutrients(caloriesKcal = 250.0, proteinG = 20.0),
        ),
        source = "OPEN_FOOD_FACTS",
        createdAt = 1L,
        updatedAt = 2L,
    )

    private val remote = FoodModel(
        id = "remote-1",
        name = "Remote bar",
        nameNormalized = "remote bar",
        brand = "Test",
        barcode = "999",
        description = null,
        servingGrams = 50.0,
        servingDescription = "50 g",
        gramsPerCount = null,
        per100g = Nutrients(caloriesKcal = 400.0),
        source = "OPEN_FOOD_FACTS",
        isVerified = false,
        isUserCreated = false,
        popularity = 0,
        category = null,
        aisle = null,
        dietTags = emptyList(),
        allergens = emptyList(),
        createdAt = 0,
        updatedAt = 0,
        remoteRevision = null,
    )

    @Test
    fun `a local hit never touches the network`() = runTest {
        var remoteCalls = 0

        val result = BarcodeViewModel.resolveBarcode(
            code = "0123456789012",
            lookupLocal = { entity },
            lookupRemote = { remoteCalls++; remote },
        )

        assertThat(result?.id).isEqualTo("food-1")
        assertThat(result?.barcode).isEqualTo("0123456789012")
        assertThat(remoteCalls).isEqualTo(0)
    }

    @Test
    fun `a local miss falls through to the remote lookup`() = runTest {
        var localCalls = 0
        var remoteCalls = 0

        val result = BarcodeViewModel.resolveBarcode(
            code = "999",
            lookupLocal = { localCalls++; null },
            lookupRemote = { remoteCalls++; remote },
        )

        assertThat(localCalls).isEqualTo(1)
        assertThat(remoteCalls).isEqualTo(1)
        assertThat(result?.id).isEqualTo("remote-1")
    }

    @Test
    fun `offline mode returns null instead of calling the network`() = runTest {
        var remoteCalls = 0

        val result = BarcodeViewModel.resolveBarcode(
            code = "999",
            lookupLocal = { null },
            lookupRemote = { remoteCalls++; remote },
            allowOnline = false,
        )

        assertThat(result).isNull()
        assertThat(remoteCalls).isEqualTo(0)
    }

    @Test
    fun `blank codes are rejected before any lookup`() = runTest {
        var localCalls = 0

        val result = BarcodeViewModel.resolveBarcode(
            code = "   ",
            lookupLocal = { localCalls++; null },
            lookupRemote = { remote },
        )

        assertThat(result).isNull()
        assertThat(localCalls).isEqualTo(0)
    }

    @Test
    fun `surrounding whitespace is trimmed before lookup`() = runTest {
        var queried: String? = null

        BarcodeViewModel.resolveBarcode(
            code = "  0123456789012 ",
            lookupLocal = { code -> queried = code; entity },
            lookupRemote = { remote },
        )

        assertThat(queried).isEqualTo("0123456789012")
    }
}
