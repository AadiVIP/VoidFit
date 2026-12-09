package com.voidstack.fitness.data.off

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.entity.FoodSource
import org.junit.Test

/**
 * OFF product → local food conversion.
 *
 * This is where a bad mapping would silently corrupt a user's diary: a wrong salt
 * conversion triples someone's sodium, a missed serving weight makes a 30 g
 * protein bar log as 100 g. Each test pins one real shape seen in OFF data.
 */
class OffMapperTest {

    private fun product(
        code: String? = "8901234567890",
        name: String? = "Test product",
        nutriments: OffNutriments? = per100(),
        servingSize: String? = null,
        servingQuantity: String? = null,
        brands: String? = null,
        genericName: String? = null,
        categories: String? = null,
    ) = OffProduct(
        code = code,
        productName = name,
        nutriments = nutriments,
        servingSize = servingSize,
        servingQuantity = servingQuantity,
        brands = brands,
        genericName = genericName,
        categories = categories,
    )

    private fun per100(
        kcal: Double = 350.0,
        protein: Double = 12.0,
        carbs: Double = 40.0,
        fat: Double = 15.0,
    ) = OffNutriments(
        energyKcal100g = StringNumber(kcal),
        proteins100g = StringNumber(protein),
        carbohydrates100g = StringNumber(carbs),
        fat100g = StringNumber(fat),
    )

    // ------------------------------------------------------- happy path

    @Test
    fun `basic product maps to a food entity`() {
        val entity = OffMapper.toEntity(
            product(
                name = "Amul Butter",
                brands = "Amul,Amul Dairy",
                nutriments = per100(kcal = 717.0, protein = 0.5, carbs = 0.1, fat = 81.1),
            ),
        )!!
        assertThat(entity.name).isEqualTo("Amul Butter")
        assertThat(entity.brand).isEqualTo("Amul")
        assertThat(entity.barcode).isEqualTo("8901234567890")
        assertThat(entity.source).isEqualTo(FoodSource.OPEN_FOOD_FACTS)
        assertThat(entity.isVerified).isFalse()
        assertThat(entity.isUserCreated).isFalse()
        assertThat(entity.nutrients.caloriesKcal).isEqualTo(717.0)
    }

    @Test
    fun `id is derived deterministically from the barcode`() {
        assertThat(OffMapper.idFor("123")).isEqualTo(OffMapper.idFor("123"))
        assertThat(OffMapper.idFor("123")).isNotEqualTo(OffMapper.idFor("124"))
        assertThat(OffMapper.idFor("123")).isEqualTo("off_123")
    }

    @Test
    fun `repeated scans of the same barcode produce the same entity id`() {
        val a = OffMapper.toEntity(product())!!
        val b = OffMapper.toEntity(product(name = "Renamed product"))!!
        assertThat(a.id).isEqualTo(b.id)
    }

    @Test
    fun `normalized name is populated for search`() {
        val entity = OffMapper.toEntity(product(name = "Crème Brûlée!!!"))!!
        assertThat(entity.nameNormalized).isEqualTo("creme brulee")
    }

    // ----------------------------------------------------------- rejection

    @Test
    fun `product without a barcode is rejected`() {
        assertThat(OffMapper.toEntity(product(code = null))).isNull()
        assertThat(OffMapper.toEntity(product(code = "  "))).isNull()
    }

    @Test
    fun `product without a name is rejected`() {
        assertThat(OffMapper.toEntity(product(name = null))).isNull()
        assertThat(OffMapper.toEntity(product(name = ""))).isNull()
    }

    @Test
    fun `product without nutriments is rejected`() {
        assertThat(OffMapper.toEntity(product(nutriments = null))).isNull()
    }

    @Test
    fun `product with no calories is rejected`() {
        val noEnergy = OffNutriments(proteins100g = StringNumber(5.0))
        assertThat(OffMapper.toEntity(product(nutriments = noEnergy))).isNull()
    }

    @Test
    fun `product with zero calories is rejected`() {
        val zero = OffNutriments(energyKcal100g = StringNumber(0.0))
        assertThat(OffMapper.toEntity(product(nutriments = zero))).isNull()
    }

    // ------------------------------------------------------------ sodium

    @Test
    fun `sodium is taken directly when present`() {
        val n = per100().copy(sodium100g = StringNumber(0.5)) // 0.5 g per 100 g
        val entity = OffMapper.toEntity(product(nutriments = n))!!
        assertThat(entity.nutrients.sodiumMg).isEqualTo(500.0)
    }

    @Test
    fun `sodium is derived from salt when absent`() {
        // 1.25 g salt per 100 g = 500 mg sodium.
        val n = per100().copy(salt100g = StringNumber(1.25))
        val entity = OffMapper.toEntity(product(nutriments = n))!!
        assertThat(entity.nutrients.sodiumMg).isWithin(0.5).of(500.0)
    }

    @Test
    fun `direct sodium wins over derived salt`() {
        val n = per100().copy(sodium100g = StringNumber(0.1), salt100g = StringNumber(10.0))
        val entity = OffMapper.toEntity(product(nutriments = n))!!
        assertThat(entity.nutrients.sodiumMg).isEqualTo(100.0)
    }

    @Test
    fun `missing salt and sodium yields zero not a crash`() {
        val entity = OffMapper.toEntity(product(nutriments = per100()))!!
        assertThat(entity.nutrients.sodiumMg).isEqualTo(0.0)
    }

    // -------------------------------------------------- serving handling

    @Test
    fun `declared serving quantity is used as serving grams`() {
        val entity = OffMapper.toEntity(product(servingQuantity = "32"))!!
        assertThat(entity.servingGrams).isEqualTo(32.0)
    }

    @Test
    fun `missing serving quantity defaults to one hundred grams`() {
        val entity = OffMapper.toEntity(product(servingQuantity = null))!!
        assertThat(entity.servingGrams).isEqualTo(100.0)
    }

    @Test
    fun `absurd serving quantity falls back to one hundred grams`() {
        val entity = OffMapper.toEntity(product(servingQuantity = "99999"))!!
        assertThat(entity.servingGrams).isEqualTo(100.0)
    }

    @Test
    fun `serving description prefers the published free text`() {
        val entity = OffMapper.toEntity(
            product(servingSize = "1 tablespoon (15 g)", servingQuantity = "15"),
        )!!
        assertThat(entity.servingDescription).isEqualTo("1 tablespoon (15 g)")
    }

    @Test
    fun `serving description is synthesized when only a quantity exists`() {
        val entity = OffMapper.toEntity(product(servingQuantity = "30"))!!
        assertThat(entity.servingDescription).isEqualTo("1 serving (30 g)")
    }

    // -------------------------------------------------- per serving fallback

    @Test
    fun `per serving nutrients are rescaled when per hundred grams is absent`() {
        val n = OffNutriments(
            energyKcalServing = StringNumber(150.0),
            proteinsServing = StringNumber(15.0),
            carbohydratesServing = StringNumber(10.0),
            fatServing = StringNumber(5.0),
        )
        // 50 g serving: 150 kcal per 50 g = 300 kcal per 100 g.
        val entity = OffMapper.toEntity(product(nutriments = n, servingQuantity = "50"))!!
        assertThat(entity.nutrients.caloriesKcal).isWithin(0.01).of(300.0)
        assertThat(entity.nutrients.proteinG).isWithin(0.01).of(30.0)
    }

    @Test
    fun `bare energy field is accepted as a last resort`() {
        val n = OffNutriments(energyKcal = StringNumber(200.0))
        val entity = OffMapper.toEntity(product(nutriments = n))!!
        assertThat(entity.nutrients.caloriesKcal).isEqualTo(200.0)
    }

    // ------------------------------------------------------- sanitisation

    @Test
    fun `impossible macro values are clamped to one hundred grams`() {
        val n = OffNutriments(
            energyKcal100g = StringNumber(500.0),
            proteins100g = StringNumber(400.0),
            carbohydrates100g = StringNumber(10.0),
            fat100g = StringNumber(10.0),
        )
        val entity = OffMapper.toEntity(product(nutriments = n))!!
        assertThat(entity.nutrients.proteinG).isAtMost(100.0)
    }

    @Test
    fun `negative nutrient values are clamped to zero`() {
        val n = OffNutriments(
            energyKcal100g = StringNumber(100.0),
            proteins100g = StringNumber(-5.0),
            fat100g = StringNumber(2.0),
        )
        val entity = OffMapper.toEntity(product(nutriments = n))!!
        assertThat(entity.nutrients.proteinG).isEqualTo(0.0)
    }

    @Test
    fun `nan nutrient values do not propagate`() {
        val n = OffNutriments(
            energyKcal100g = StringNumber(100.0),
            proteins100g = StringNumber(Double.NaN),
        )
        val entity = OffMapper.toEntity(product(nutriments = n))!!
        // A NaN macro is treated as absent; energy back-fill may then derive a
        // macro, but the value must always be a real, non-negative number.
        assertThat(entity.nutrients.proteinG.isNaN()).isFalse()
        assertThat(entity.nutrients.proteinG).isAtLeast(0.0)
    }

    @Test
    fun `energy present with no macros is filled from energy`() {
        val n = OffNutriments(energyKcal100g = StringNumber(400.0))
        val entity = OffMapper.toEntity(product(nutriments = n))!!
        val total = entity.nutrients.proteinG + entity.nutrients.carbsG + entity.nutrients.fatG
        assertThat(total).isGreaterThan(0.0)
    }

    // ----------------------------------------------------------- metadata

    @Test
    fun `nutri score grade is stored as the remote revision marker`() {
        val p = product().copy(nutriScoreGrade = "b")
        assertThat(OffMapper.toEntity(p)!!.remoteRevision).isEqualTo("b")
    }

    @Test
    fun `first category is captured for display`() {
        val entity = OffMapper.toEntity(product(categories = "Dairies,Cheeses"))!!
        // The plural French taxonomy prefix is trimmed to the first token only,
        // which is what the UI shows as a subtitle.
        assertThat(entity.category).isEqualTo("Dairies")
    }

    @Test
    fun `generic name becomes the description`() {
        val entity = OffMapper.toEntity(product(genericName = "Salted butter"))!!
        assertThat(entity.description).isEqualTo("Salted butter")
    }

    @Test
    fun `generic name matching the display name is still stored`() {
        // Not deduplicated: the UI decides whether to show it.
        val entity = OffMapper.toEntity(
            product(name = "Butter", genericName = "Butter"),
        )!!
        assertThat(entity.description).isEqualTo("Butter")
    }

    @Test
    fun `timestamps are stamped from the injected clock`() {
        val entity = OffMapper.toEntity(product(), now = 1_234_567L)!!
        assertThat(entity.createdAt).isEqualTo(1_234_567L)
        assertThat(entity.updatedAt).isEqualTo(1_234_567L)
    }

    @Test
    fun `display name prefers the english name then the local name`() {
        assertThat(
            OffProduct(productName = "Beurre", productNameEn = "Butter").displayName,
        ).isEqualTo("Butter")
        assertThat(
            OffProduct(productName = "Beurre", productNameEn = "").displayName,
        ).isEqualTo("Beurre")
        assertThat(
            OffProduct(genericName = "Butter spread").displayName,
        ).isEqualTo("Butter spread")
    }
}
