package com.voidstack.fitness.data.off

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire model for Open Food Facts v2 product payloads.
 *
 * The API is a public crowd-sourced database: fields are frequently absent,
 * sometimes `""`, sometimes the string `"unknown"`, and numeric fields
 * occasionally arrive as strings. Every field here is therefore nullable and
 * every numeric has a string-tolerant parse in [OffProduct].
 *
 * Only the fields the app actually uses are declared; `ignoreUnknownKeys` means
 * the hundreds of others cost nothing.
 */
@Serializable
data class OffResponse(
    @SerialName("status") val status: Int = 0,
    @SerialName("status_verbose") val statusVerbose: String? = null,
    @SerialName("code") val code: String? = null,
    @SerialName("product") val product: OffProduct? = null,
)

@Serializable
data class OffSearchResponse(
    @SerialName("count") val count: Int = 0,
    @SerialName("page") val page: Int = 1,
    @SerialName("page_size") val pageSize: Int = 20,
    @SerialName("products") val products: List<OffProduct> = emptyList(),
)

@Serializable
data class OffProduct(
    @SerialName("code") val code: String? = null,
    @SerialName("product_name") val productName: String? = null,
    @SerialName("product_name_en") val productNameEn: String? = null,
    @SerialName("generic_name") val genericName: String? = null,
    @SerialName("brands") val brands: String? = null,
    @SerialName("categories") val categories: String? = null,
    @SerialName("quantity") val quantity: String? = null,
    @SerialName("serving_size") val servingSize: String? = null,
    @SerialName("serving_quantity") val servingQuantity: String? = null,
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("nutriscore_grade") val nutriScoreGrade: String? = null,
    @SerialName("nutriments") val nutriments: OffNutriments? = null,
) {
    /** Best available display name, in preference order. */
    val displayName: String?
        get() = listOf(productNameEn, productName, genericName)
            .firstOrNull { !it.isNullOrBlank() }
            ?.trim()

    /** First brand only; OFF joins multiple brands with commas. */
    val primaryBrand: String?
        get() = brands?.split(',')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
}

/**
 * Nutrient payload. OFF publishes both per-100 g and per-serving values, and
 * either set may be missing, so both are declared and the mapper picks.
 *
 * Values arrive as JSON numbers *or* strings depending on which crowd-sourced
 * uploader wrote the row, hence the string-tolerant accessors below.
 */
@Serializable
data class OffNutriments(
    // ---- per 100 g / 100 ml
    @SerialName("energy-kcal_100g") val energyKcal100g: StringNumber? = null,
    @SerialName("energy-kcal") val energyKcal: StringNumber? = null,
    @SerialName("proteins_100g") val proteins100g: StringNumber? = null,
    @SerialName("carbohydrates_100g") val carbohydrates100g: StringNumber? = null,
    @SerialName("fat_100g") val fat100g: StringNumber? = null,
    @SerialName("fiber_100g") val fiber100g: StringNumber? = null,
    @SerialName("sugars_100g") val sugars100g: StringNumber? = null,
    @SerialName("added-sugars_100g") val addedSugars100g: StringNumber? = null,
    @SerialName("saturated-fat_100g") val saturatedFat100g: StringNumber? = null,
    @SerialName("trans-fat_100g") val transFat100g: StringNumber? = null,
    @SerialName("polyunsaturated-fat_100g") val polyunsaturatedFat100g: StringNumber? = null,
    @SerialName("monounsaturated-fat_100g") val monounsaturatedFat100g: StringNumber? = null,
    @SerialName("cholesterol_100g") val cholesterol100g: StringNumber? = null,
    @SerialName("sodium_100g") val sodium100g: StringNumber? = null,
    @SerialName("salt_100g") val salt100g: StringNumber? = null,
    @SerialName("potassium_100g") val potassium100g: StringNumber? = null,
    @SerialName("calcium_100g") val calcium100g: StringNumber? = null,
    @SerialName("iron_100g") val iron100g: StringNumber? = null,
    @SerialName("magnesium_100g") val magnesium100g: StringNumber? = null,
    @SerialName("zinc_100g") val zinc100g: StringNumber? = null,
    @SerialName("vitamin-a_100g") val vitaminA100g: StringNumber? = null,
    @SerialName("vitamin-c_100g") val vitaminC100g: StringNumber? = null,
    @SerialName("vitamin-d_100g") val vitaminD100g: StringNumber? = null,
    @SerialName("vitamin-b12_100g") val vitaminB12100g: StringNumber? = null,
    @SerialName("caffeine_100g") val caffeine100g: StringNumber? = null,
    @SerialName("alcohol_100g") val alcohol100g: StringNumber? = null,
    // ---- per serving
    @SerialName("energy-kcal_serving") val energyKcalServing: StringNumber? = null,
    @SerialName("proteins_serving") val proteinsServing: StringNumber? = null,
    @SerialName("carbohydrates_serving") val carbohydratesServing: StringNumber? = null,
    @SerialName("fat_serving") val fatServing: StringNumber? = null,
)

/**
 * A numeric field that OFF may encode as a number *or* a string.
 *
 * Declaring it as `Double?` would make kotlinx-serialization throw on the string
 * form, which the API uses for a meaningful fraction of products (older rows,
 * EU uploads). Deserializing into a permissive wrapper and coercing keeps those
 * records usable instead of dropping them.
 */
@Serializable(with = StringNumberSerializer::class)
data class StringNumber(val value: Double) {
    companion object {
        /** Accepts "12", "12.5", "12,5", " 12 ", "" and returns null on junk. */
        fun parse(raw: String?): StringNumber? {
            val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val normalised = trimmed.replace(',', '.').removeSuffix("g").trim()
            return normalised.toDoubleOrNull()
                ?.takeIf { it.isFinite() }
                ?.let(::StringNumber)
        }
    }
}

/** Minimal serializer: a JSON number or string, both coerced to [StringNumber]. */
object StringNumberSerializer : kotlinx.serialization.KSerializer<StringNumber> {

    private val elementSerializer =
        kotlinx.serialization.json.JsonElement.serializer()

    override val descriptor = elementSerializer.descriptor

    override fun deserialize(decoder: kotlinx.serialization.encoding.Decoder): StringNumber {
        val element = decoder.decodeSerializableValue(elementSerializer)
        val text = (element as? kotlinx.serialization.json.JsonPrimitive)?.content
            ?: element.toString()
        return StringNumber.parse(text) ?: StringNumber(Double.NaN)
    }

    override fun serialize(
        encoder: kotlinx.serialization.encoding.Encoder,
        value: StringNumber,
    ) {
        // Only needed because a @Serializable(with=...) type must be encodable.
        encoder.encodeSerializableValue(
            elementSerializer,
            kotlinx.serialization.json.JsonPrimitive(value.value),
        )
    }
}
