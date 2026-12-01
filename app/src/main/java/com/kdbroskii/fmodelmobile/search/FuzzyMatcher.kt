package com.kdbroskii.fmodelmobile.search

import kotlin.math.abs

/**
 * Word-level matching that tolerates run-together names and typos.
 *
 * "build" matches the token "buildplaceddown" (substring), "stiar" matches "stair" (one swap),
 * and "biuld" still finds "buildplaceddown" (a swap inside a longer word).
 */
object FuzzyMatcher {

    /** Allowed typos grow with the length of the typed word; very short words must match exactly. */
    fun maxEdits(length: Int): Int = when {
        length <= 3 -> 0
        length <= 5 -> 1
        length <= 8 -> 2
        else -> 3
    }

    /** Cheap checks only: equal, prefix, substring, or a plural/shortened form. Higher is better. */
    fun exactScore(token: String, word: String): Double? {
        if (token == word) return 3.0
        if (token.startsWith(word)) return 2.2
        if (token.contains(word)) return 2.0
        if (word.length >= 4 && token.length >= 4 &&
            word.length > token.length && word.length - token.length <= 2 && word.startsWith(token)
        ) return 1.8
        return null
    }

    /** Typo-tolerant check. Call it only after [exactScore] found nothing. */
    fun fuzzyScore(token: String, word: String): Double? {
        val maxD = maxEdits(word.length)
        if (maxD == 0) return null

        if (abs(token.length - word.length) <= maxD) {
            val d = osaDistance(token, word, maxD)
            if (d <= maxD) return 1.5 - 0.3 * d
        }
        if (token.length > word.length) {
            if (containsSwapped(token, word)) return 1.4
            if (token.length <= 40 && sharesEnoughBigrams(token, word, maxD)) {
                val d = approxSubstringDistance(token, word)
                if (d <= maxD) return 1.2 - 0.3 * d
            }
        }
        return null
    }

    fun score(token: String, word: String): Double? = exactScore(token, word) ?: fuzzyScore(token, word)

    /**
     * Optimal string alignment distance: insert, delete, substitute, and swapping two neighbouring
     * letters each cost 1. Gives up early once the distance must exceed [limit].
     */
    fun osaDistance(a: String, b: String, limit: Int = Int.MAX_VALUE): Int {
        val n = a.length
        val m = b.length
        if (n == 0) return m
        if (m == 0) return n
        var prev2 = IntArray(m + 1)
        var prev = IntArray(m + 1) { it }
        var cur = IntArray(m + 1)
        for (i in 1..n) {
            cur[0] = i
            var rowMin = cur[0]
            for (j in 1..m) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    v = minOf(v, prev2[j - 2] + 1)
                }
                cur[j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > limit) return limit + 1
            val t = prev2
            prev2 = prev
            prev = cur
            cur = t
        }
        return prev[m]
    }

    /** Smallest edit distance between [word] and any substring of [token] (Sellers' algorithm). */
    fun approxSubstringDistance(token: String, word: String): Int {
        val m = word.length
        var prev = IntArray(m + 1) { it }
        var cur = IntArray(m + 1)
        var best = m
        for (i in 1..token.length) {
            cur[0] = 0
            for (j in 1..m) {
                val cost = if (token[i - 1] == word[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            if (cur[m] < best) best = cur[m]
            val t = prev
            prev = cur
            cur = t
        }
        return best
    }

    /** True if [token] contains [word] with one pair of neighbouring letters swapped. */
    private fun containsSwapped(token: String, word: String): Boolean {
        for (k in 0 until word.length - 1) {
            val chars = word.toCharArray()
            val t = chars[k]
            chars[k] = chars[k + 1]
            chars[k + 1] = t
            if (token.contains(String(chars))) return true
        }
        return false
    }

    /** Cheap filter before the slower substring search (q-gram lemma, so it never rejects a real match). */
    private fun sharesEnoughBigrams(token: String, word: String, maxD: Int): Boolean {
        val need = (word.length - 1) - 2 * maxD
        if (need <= 0) return true
        var count = 0
        for (i in 0 until word.length - 1) {
            if (token.contains(word.substring(i, i + 2))) count++
        }
        return count >= need
    }
}
