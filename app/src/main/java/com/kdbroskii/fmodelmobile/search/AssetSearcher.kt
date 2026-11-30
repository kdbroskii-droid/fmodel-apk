package com.kdbroskii.fmodelmobile.search

import com.kdbroskii.fmodelmobile.data.AssetMetadata

/**
 * Multi-keyword, typo-tolerant search over indexed assets.
 *
 * Entirely data-driven: it searches whatever [AssetMetadata] the parser has
 * already populated in Room (via AssetDao) — there is no hardcoded list of
 * asset or game names anywhere in this file. Add a new game, a new container,
 * a new asset type, and search works on it automatically because it's reading
 * from the same source of truth the rest of the app uses.
 *
 * Matching rule: every word in the query must match at least one token in
 * the asset's name or internal path (AND across query words, OR across
 * tokens within a word) — see FuzzyMatcher for what counts as a "match"
 * (exact, substring, or small edit distance).
 *
 * Example: query "build stair" matches an asset named "BuildPlacedDown_Stair"
 * because "build" matches the "build" token and "stair" matches the "stair"
 * token — the extra "placed"/"down" tokens in between don't need to match
 * anything in the query.
 */
object AssetSearcher {

    /** A single scored result, ready to render. Higher score = better match. */
    data class SearchResult(
        val asset: AssetMetadata,
        val score: Double
    )

    /** Precomputed token set for one asset, so re-searching doesn't re-tokenize every time. */
    data class IndexedAsset(
        val asset: AssetMetadata,
        val nameTokens: List<String>,
        val pathTokens: List<String>
    )

    fun buildIndex(assets: List<AssetMetadata>): List<IndexedAsset> =
        assets.map { asset ->
            IndexedAsset(
                asset = asset,
                nameTokens = AssetTokenizer.tokenize(asset.assetName),
                pathTokens = AssetTokenizer.tokenize(asset.internalPath)
            )
        }

    /**
     * Searches [index] for [query], returning matches sorted best-first.
     * An empty or blank query returns an empty list rather than "everything",
     * so callers can distinguish "no query yet" from "no results".
     */
    fun search(index: List<IndexedAsset>, query: String, limit: Int = 200): List<SearchResult> {
        val queryWords = AssetTokenizer.tokenize(query)
        if (queryWords.isEmpty()) return emptyList()

        val results = mutableListOf<SearchResult>()

        for (indexed in index) {
            val allTokens = indexed.nameTokens + indexed.pathTokens
            if (allTokens.isEmpty()) continue

            var totalScore = 0.0
            var allWordsMatched = true

            for (queryWord in queryWords) {
                val bestForWord = bestTokenScore(allTokens, queryWord)
                if (bestForWord == null) {
                    allWordsMatched = false
                    break
                }
                totalScore += bestForWord
            }

            if (allWordsMatched) {
                // Slight boost for matches in the asset name itself vs. just the path,
                // since the name is usually the more meaningful identifier to the user.
                val nameBoost = if (queryWords.any { qw -> indexed.nameTokens.any { FuzzyMatcher.tokensMatch(it, qw) } }) 0.25 else 0.0
                results.add(SearchResult(indexed.asset, totalScore + nameBoost))
            }
        }

        return results.sortedByDescending { it.score }.take(limit)
    }

    /** Returns the best (highest) match score among [tokens] for [queryWord], or null if none match. */
    private fun bestTokenScore(tokens: List<String>, queryWord: String): Double? {
        var best: Double? = null
        for (token in tokens) {
            if (!FuzzyMatcher.tokensMatch(token, queryWord)) continue
            val score = scoreMatch(token, queryWord)
            if (best == null || score > best) best = score
        }
        return best
    }

    private fun scoreMatch(token: String, queryWord: String): Double {
        if (token == queryWord) return 3.0
        if (token.startsWith(queryWord) || queryWord.startsWith(token)) return 2.0
        if (token.contains(queryWord) || queryWord.contains(token)) return 1.5
        // Fuzzy (edit-distance) match — score inversely to distance so closer typos rank higher.
        val distance = FuzzyMatcher.levenshtein(token, queryWord)
        return (1.0 - (distance.toDouble() / max(token.length, queryWord.length))).coerceAtLeast(0.1)
    }

    private fun max(a: Int, b: Int) = if (a > b) a else b
}
