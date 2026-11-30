package com.kdbroskii.fmodelmobile.search

import kotlin.math.max
import kotlin.math.min

/**
 * Typo-tolerant token matching used by [AssetSearcher].
 *
 * Two tokens are considered a match if:
 *  - one is an exact match, OR
 *  - one contains the other as a substring (handles run-together compounds
 *    like "buildplaceddown" containing "build"), OR
 *  - their edit distance is within a length-scaled tolerance (handles typos
 *    like "stiar" vs "stair").
 */
object FuzzyMatcher {

    /** Max allowed edit distance scales with query word length so short words stay strict. */
    private fun maxEditDistanceFor(queryWordLength: Int): Int = when {
        queryWordLength <= 3 -> 0   // too short to safely fuzz ("sm", "pak") — require exact/substring
        queryWordLength <= 5 -> 1
        queryWordLength <= 8 -> 2
        else -> 3
    }

    fun tokensMatch(token: String, queryWord: String): Boolean {
        if (token.isEmpty() || queryWord.isEmpty()) return false
        if (token == queryWord) return true
        if (token.contains(queryWord) || queryWord.contains(token)) return true

        val maxDistance = maxEditDistanceFor(queryWord.length)
        if (maxDistance == 0) return false

        // Cheap length-based short-circuit before paying for the DP table.
        if (kotlin.math.abs(token.length - queryWord.length) > maxDistance) return false

        return levenshtein(token, queryWord) <= maxDistance
    }

    /** Standard iterative Levenshtein edit distance (insert/delete/substitute). */
    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        var previousRow = IntArray(b.length + 1) { it }
        var currentRow = IntArray(b.length + 1)

        for (i in 1..a.length) {
            currentRow[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                currentRow[j] = min(
                    min(currentRow[j - 1] + 1, previousRow[j] + 1),
                    previousRow[j - 1] + cost
                )
            }
            val tmp = previousRow
            previousRow = currentRow
            currentRow = tmp
        }
        return previousRow[b.length]
    }
}
