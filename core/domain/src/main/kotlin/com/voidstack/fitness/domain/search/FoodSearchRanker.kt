package com.voidstack.fitness.domain.search

import kotlin.math.max
import kotlin.math.min

/**
 * A search hit with its ranking explanation. Kept free of any database types so
 * the ranking logic can be unit-tested and reused by the paging layer.
 */
data class SearchCandidate(
    val id: String,
    val name: String,
    val brand: String? = null,
    val barcode: String? = null,
    val caloriesPer100g: Double = 0.0,
    val proteinPer100g: Double = 0.0,
    val carbsPer100g: Double = 0.0,
    val fatPer100g: Double = 0.0,
    val isVerified: Boolean = false,
    val isUserCreated: Boolean = false,
    val popularity: Int = 0,
    val source: Source = Source.CORE,
) {
    enum class Source { CORE, OPEN_FOOD_FACTS, USER, RECIPE, SAVED_MEAL }
}

data class RankedResult(
    val candidate: SearchCandidate,
    val score: Double,
    val matchType: MatchType,
) {
    enum class MatchType { EXACT, PREFIX, TOKEN, FUZZY, SUBSTRING }
}

/**
 * Deterministic search ranking: BM25-style scoring over the candidate's name and
 * brand, then a Levenshtein fallback for typos. No network, no ML.
 *
 * BM25 constants follow the standard defaults (k1 = 1.2, b = 0.75). Since our
 * candidate set per query page is bounded, we compute it directly in Kotlin and
 * let the SQLite FTS5 layer provide the initial candidate pool (or supply all
 * rows when the pool is small).
 */
object FoodSearchRanker {

    private const val K1 = 1.2
    private const val B = 0.75

    fun rank(
        query: String,
        candidates: List<SearchCandidate>,
        limit: Int = 50,
        allowFuzzy: Boolean = true,
    ): List<RankedResult> {
        val q = normalize(query)
        if (q.isEmpty()) return emptyList()

        val tokens = q.split(' ').filter { it.isNotBlank() }
        val docs = candidates.map { candidateDoc(it) }
        val avgLength = docs.map { it.tokenCount }.average().takeIf { !it.isNaN() } ?: 1.0

        val results = mutableListOf<RankedResult>()

        candidates.forEachIndexed { idx, candidate ->
            val doc = docs[idx]
            val direct = bm25(tokens, doc, avgLength)

            if (direct > 0.0) {
                val matchType = classifyMatch(q, tokens, doc)
                results += RankedResult(candidate, direct + qualityBoost(candidate), matchType)
                return@forEachIndexed
            }

            if (allowFuzzy) {
                val fuzz = fuzzyScore(q, doc.normalizedName)
                if (fuzz > 0.0) {
                    results += RankedResult(
                        candidate = candidate,
                        score = fuzz * 0.6 + qualityBoost(candidate),
                        matchType = RankedResult.MatchType.FUZZY,
                    )
                }
            }
        }

        return results
            .sortedWith(
                compareByDescending<RankedResult> { it.score }
                    .thenByDescending { it.candidate.isUserCreated }
                    .thenByDescending { it.candidate.isVerified }
                    .thenByDescending { it.candidate.popularity }
                    .thenBy { it.candidate.name.length },
            )
            .take(limit)
    }

    /** Better-ranked sources float to the top for equal text scores. */
    private fun qualityBoost(c: SearchCandidate): Double {
        var boost = 0.0
        if (c.isUserCreated) boost += 0.35
        if (c.isVerified) boost += 0.15
        boost += (c.popularity.coerceIn(0, 100) / 100.0) * 0.20
        boost += when (c.source) {
            SearchCandidate.Source.USER -> 0.10
            SearchCandidate.Source.RECIPE -> 0.05
            SearchCandidate.Source.CORE -> 0.03
            else -> 0.0
        }
        return boost
    }

    private data class Doc(
        val normalizedName: String,
        val tokens: List<String>,
        val tokenCount: Int,
        val frequencies: Map<String, Int>,
    )

    private fun candidateDoc(c: SearchCandidate): Doc {
        val text = normalize(buildString {
            append(c.name)
            c.brand?.let { append(' ').append(it) }
        })
        val toks = text.split(' ').filter { it.isNotBlank() }
        val freq = toks.groupingBy { it }.eachCount()
        return Doc(text, toks, max(1, toks.size), freq)
    }

    private fun bm25(queryTokens: List<String>, doc: Doc, avgLength: Double): Double {
        var score = 0.0
        for (t in queryTokens) {
            val tf = doc.frequencies[t] ?: 0
            if (tf == 0) {
                // Partial token containment still earns credit (e.g. "chick" -> "chicken").
                val partial = doc.tokens.count { it.startsWith(t) && t.length >= 3 }
                if (partial > 0) score += 0.5 * partial
                continue
            }
            val numerator = tf * (K1 + 1.0)
            val denominator = tf + K1 * (1.0 - B + B * (doc.tokenCount / avgLength))
            score += numerator / denominator
        }
        return score
    }

    private fun classifyMatch(
        query: String,
        tokens: List<String>,
        doc: Doc,
    ): RankedResult.MatchType = when {
        doc.normalizedName == query -> RankedResult.MatchType.EXACT
        doc.normalizedName.startsWith(query) -> RankedResult.MatchType.PREFIX
        tokens.all { doc.frequencies.containsKey(it) } -> RankedResult.MatchType.TOKEN
        else -> RankedResult.MatchType.SUBSTRING
    }

    /**
     * Normalised similarity in 0..1 using Levenshtein distance, discounted by
     * length so short queries do not match everything.
     */
    fun fuzzyScore(query: String, target: String): Double {
        if (query.isEmpty() || target.isEmpty()) return 0.0
        val distance = levenshtein(query, target)
        val maxLen = max(query.length, target.length)
        val similarity = 1.0 - distance.toDouble() / maxLen
        val threshold = when {
            query.length <= 3 -> 0.80
            query.length <= 5 -> 0.66
            else -> 0.55
        }
        return if (similarity >= threshold) similarity else 0.0
    }

    /** Standard DP Levenshtein with two rolling rows. */
    fun levenshtein(a: String, b: String): Int {
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(
                    min(curr[j - 1] + 1, prev[j] + 1),
                    prev[j - 1] + cost,
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }

    /** Lowercase, strip diacritics, punctuation and collapse whitespace. */
    fun normalize(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input.lowercase()) {
            // Accents must be mapped BEFORE the letter check: accented characters
            // are letters, so testing isLetterOrDigit first would keep them intact.
            val replacement = when (ch) {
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
                else -> null
            }
            when {
                replacement != null -> sb.append(replacement)
                ch.isLetterOrDigit() -> sb.append(ch)
                ch == ' ' || ch == '-' || ch == '_' || ch == '/' -> sb.append(' ')
                else -> sb.append(' ')
            }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    /** Autocomplete suggestions built from distinct leading tokens. */
    fun suggestions(prefix: String, candidates: List<SearchCandidate>, limit: Int = 8): List<String> {
        val p = normalize(prefix)
        if (p.length < 2) return emptyList()
        return candidates
            .filter { normalize(it.name).contains(p) }
            .map { it.name }
            .distinct()
            .take(limit)
    }
}
