package com.voidstack.fitness.database.mapper

import com.voidstack.fitness.database.entity.DiaryEntryEntity
import com.voidstack.fitness.database.entity.FoodEntity
import com.voidstack.fitness.database.entity.NutrientColumns
import com.voidstack.fitness.database.entity.SavedMealEntity
import com.voidstack.fitness.database.entity.SavedMealItemEntity
import com.voidstack.fitness.domain.calc.ServingInfo
import com.voidstack.fitness.domain.calc.FoodUnit
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.domain.search.SearchCandidate
import kotlinx.datetime.LocalDate

/**
 * A food as the app reasons about it: per-100 g nutrition plus the portion
 * metadata needed to turn "2 eggs" or "1 cup" into grams.
 */
data class FoodModel(
    val id: String,
    val name: String,
    val nameNormalized: String,
    val brand: String?,
    val barcode: String?,
    val description: String?,
    val servingGrams: Double,
    val servingDescription: String,
    val gramsPerCount: Double?,
    val per100g: Nutrients,
    val source: String,
    val isVerified: Boolean,
    val isUserCreated: Boolean,
    val popularity: Int,
    val category: String?,
    val aisle: String?,
    val dietTags: List<String>,
    val allergens: List<String>,
    val createdAt: Long,
    val updatedAt: Long,
    val remoteRevision: String?,
) {
    /** Nutrition for an arbitrary portion weight. */
    fun forGrams(grams: Double): Nutrients = per100g.forGrams(grams)

    /** Nutrition for a whole number of declared servings. */
    fun forServings(count: Double): Nutrients =
        per100g.forGrams(servingGrams * count)

    /** Portion metadata usable by UnitConverter. */
    val servingInfo: ServingInfo
        get() = ServingInfo(
            unit = FoodUnit.GRAM,
            baseAmount = servingGrams,
            gramsPerCount = gramsPerCount,
            description = servingDescription,
        )

    /** Projection for the deterministic search ranker. */
    fun toSearchCandidate(popularityBoost: Int = popularity): SearchCandidate =
        SearchCandidate(
            id = id,
            name = name,
            brand = brand,
            barcode = barcode,
            caloriesPer100g = per100g.caloriesKcal,
            proteinPer100g = per100g.proteinG,
            carbsPer100g = per100g.carbsG,
            fatPer100g = per100g.fatG,
            isVerified = isVerified,
            isUserCreated = isUserCreated,
            popularity = popularityBoost,
            source = when (source) {
                com.voidstack.fitness.database.entity.FoodSource.OPEN_FOOD_FACTS ->
                    SearchCandidate.Source.OPEN_FOOD_FACTS
                com.voidstack.fitness.database.entity.FoodSource.USER ->
                    SearchCandidate.Source.USER
                else -> SearchCandidate.Source.CORE
            },
        )
}

/**
 * Bidirectional mapping between [FoodEntity] and [FoodModel].
 *
 * `nameNormalized` is always recomputed from [FoodModel.name] on the way in
 * rather than trusted from the caller: a stale or hand-written normalized name
 * would make a food silently unsearchable, and the cost of recomputing is one
 * short string pass per row.
 */
object FoodMapper {

    private val NORMALIZE_STRIP = Regex("[^a-z0-9 ]")

    /** Lowercase, strip diacritics/punctuation, collapse whitespace. */
    fun normalizeName(name: String): String {
        val sb = StringBuilder(name.length)
        for (raw in name.lowercase()) {
            val mapped = when (raw) {
                'à', 'á', 'â', 'ã', 'ä', 'å' -> 'a'
                'è', 'é', 'ê', 'ë' -> 'e'
                'ì', 'í', 'î', 'ï' -> 'i'
                'ò', 'ó', 'ô', 'õ', 'ö' -> 'o'
                'ù', 'ú', 'û', 'ü' -> 'u'
                'ñ' -> 'n'
                'ç' -> 'c'
                'ý', 'ÿ' -> 'y'
                'æ' -> 'a'
                'ø' -> 'o'
                'ß' -> 's'
                else -> raw
            }
            sb.append(if (mapped.isLetterOrDigit()) mapped else ' ')
        }
        return sb.toString().replace(NORMALIZE_STRIP, " ").replace(Regex("\\s+"), " ").trim()
    }

    fun toEntity(model: FoodModel): FoodEntity = FoodEntity(
        id = model.id,
        name = model.name,
        nameNormalized = normalizeName(model.name),
        brand = model.brand,
        barcode = model.barcode?.takeIf { it.isNotBlank() },
        description = model.description,
        servingGrams = model.servingGrams.takeIf { it > 0.0 } ?: 100.0,
        servingDescription = model.servingDescription.ifBlank { "100 g" },
        gramsPerCount = model.gramsPerCount?.takeIf { it > 0.0 },
        nutrients = NutrientColumns.from(model.per100g),
        source = model.source,
        isVerified = model.isVerified,
        isUserCreated = model.isUserCreated,
        popularity = model.popularity.coerceIn(0, 100),
        category = model.category,
        aisle = model.aisle,
        dietTags = joinTokens(model.dietTags),
        allergens = joinTokens(model.allergens),
        createdAt = model.createdAt,
        updatedAt = model.updatedAt,
        remoteRevision = model.remoteRevision,
    )

    fun toModel(entity: FoodEntity): FoodModel = FoodModel(
        id = entity.id,
        name = entity.name,
        nameNormalized = entity.nameNormalized,
        brand = entity.brand,
        barcode = entity.barcode,
        description = entity.description,
        servingGrams = entity.servingGrams,
        servingDescription = entity.servingDescription,
        gramsPerCount = entity.gramsPerCount,
        per100g = entity.nutrients.toDomain(),
        source = entity.source,
        isVerified = entity.isVerified,
        isUserCreated = entity.isUserCreated,
        popularity = entity.popularity,
        category = entity.category,
        aisle = entity.aisle,
        dietTags = splitTokens(entity.dietTags),
        allergens = splitTokens(entity.allergens),
        createdAt = entity.createdAt,
        updatedAt = entity.updatedAt,
        remoteRevision = entity.remoteRevision,
    )

    /** Builds a user-created food with correct flags and timestamps. */
    fun userFood(
        id: String,
        name: String,
        per100g: Nutrients,
        servingGrams: Double = 100.0,
        brand: String? = null,
        barcode: String? = null,
        gramsPerCount: Double? = null,
        now: Long = System.currentTimeMillis(),
    ): FoodModel = FoodModel(
        id = id,
        name = name,
        nameNormalized = normalizeName(name),
        brand = brand,
        barcode = barcode,
        description = null,
        servingGrams = servingGrams,
        servingDescription = if (servingGrams == 100.0) "100 g" else "1 serving (${servingGrams.toInt()} g)",
        gramsPerCount = gramsPerCount,
        per100g = per100g,
        source = com.voidstack.fitness.database.entity.FoodSource.USER,
        isVerified = false,
        isUserCreated = true,
        popularity = 0,
        category = null,
        aisle = null,
        dietTags = emptyList(),
        allergens = emptyList(),
        createdAt = now,
        updatedAt = now,
        remoteRevision = null,
    )
}

/** A logged diary row as the app reasons about it. */
data class DiaryEntryModel(
    val id: String,
    val date: LocalDate,
    val timestamp: Long,
    val meal: String,
    val mealPosition: Int,
    val foodId: String?,
    val foodName: String,
    val brand: String?,
    val quantity: Double,
    val unit: String,
    val grams: Double,
    val servings: Double,
    val nutrients: Nutrients,
    val isQuickAdd: Boolean,
    val source: String,
    val notes: String?,
    val clientRecordId: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

object DiaryMapper {

    fun toEntity(model: DiaryEntryModel): DiaryEntryEntity = DiaryEntryEntity(
        id = model.id,
        entryDate = model.date.toEpochDays().toLong(),
        timestamp = model.timestamp,
        meal = model.meal,
        mealPosition = model.mealPosition,
        foodId = model.foodId,
        foodName = model.foodName,
        brand = model.brand,
        quantity = model.quantity,
        unit = model.unit,
        grams = model.grams,
        servings = model.servings,
        nutrients = NutrientColumns.from(model.nutrients),
        isQuickAdd = model.isQuickAdd,
        source = model.source,
        notes = model.notes,
        clientRecordId = model.clientRecordId,
        createdAt = model.createdAt,
        updatedAt = model.updatedAt,
    )

    fun toModel(entity: DiaryEntryEntity): DiaryEntryModel = DiaryEntryModel(
        id = entity.id,
        date = LocalDate.fromEpochDays(entity.entryDate.toInt()),
        timestamp = entity.timestamp,
        meal = entity.meal,
        mealPosition = entity.mealPosition,
        foodId = entity.foodId,
        foodName = entity.foodName,
        brand = entity.brand,
        quantity = entity.quantity,
        unit = entity.unit,
        grams = entity.grams,
        servings = entity.servings,
        nutrients = entity.nutrients.toDomain(),
        isQuickAdd = entity.isQuickAdd,
        source = entity.source,
        notes = entity.notes,
        clientRecordId = entity.clientRecordId,
        createdAt = entity.createdAt,
        updatedAt = entity.updatedAt,
    )

    /** Deterministic Health Connect id, stable per diary row. */
    fun clientRecordIdFor(entryId: String): String = "diary_$entryId"
}

/** A reusable bundle of items logged together. */
data class SavedMealModel(
    val id: String,
    val name: String,
    val description: String?,
    val totalGrams: Double,
    val itemCount: Int,
    val nutrients: Nutrients,
    val createdAt: Long,
    val updatedAt: Long,
)

data class SavedMealItemModel(
    val id: String,
    val savedMealId: String,
    val foodId: String?,
    val foodName: String,
    val quantity: Double,
    val unit: String,
    val grams: Double,
    val position: Int,
    val nutrients: Nutrients,
)

object SavedMealMapper {

    fun toEntity(model: SavedMealModel): SavedMealEntity = SavedMealEntity(
        id = model.id,
        name = model.name,
        nameNormalized = FoodMapper.normalizeName(model.name),
        description = model.description,
        totalGrams = model.totalGrams,
        itemCount = model.itemCount,
        nutrients = NutrientColumns.from(model.nutrients),
        createdAt = model.createdAt,
        updatedAt = model.updatedAt,
    )

    fun toModel(entity: SavedMealEntity): SavedMealModel = SavedMealModel(
        id = entity.id,
        name = entity.name,
        description = entity.description,
        totalGrams = entity.totalGrams,
        itemCount = entity.itemCount,
        nutrients = entity.nutrients.toDomain(),
        createdAt = entity.createdAt,
        updatedAt = entity.updatedAt,
    )

    fun itemToEntity(model: SavedMealItemModel): SavedMealItemEntity = SavedMealItemEntity(
        id = model.id,
        savedMealId = model.savedMealId,
        foodId = model.foodId,
        foodName = model.foodName,
        quantity = model.quantity,
        unit = model.unit,
        grams = model.grams,
        position = model.position,
        nutrients = NutrientColumns.from(model.nutrients),
    )

    fun itemToModel(entity: SavedMealItemEntity): SavedMealItemModel = SavedMealItemModel(
        id = entity.id,
        savedMealId = entity.savedMealId,
        foodId = entity.foodId,
        foodName = entity.foodName,
        quantity = entity.quantity,
        unit = entity.unit,
        grams = entity.grams,
        position = entity.position,
        nutrients = entity.nutrients.toDomain(),
    )
}
