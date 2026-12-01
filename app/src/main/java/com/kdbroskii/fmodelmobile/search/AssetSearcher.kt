package com.kdbroskii.fmodelmobile.search

import com.kdbroskii.fmodelmobile.database.IndexedAssetEntity
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.PriorityQueue

/**
 * Multi-word search over the parser-built asset index.
 *
 * Every typed word must match at least one word of the asset's path (AND across typed words).
 * "build stair" therefore finds "buildplaceddown-stair": "build" is inside the first word and
 * "stair" is the last. Pages are read from the database one at a time and only the best results
 * are kept, so memory stays flat even for games with hundreds of thousands of files.
 *
 * EXACT mode is fast (equal / prefix / substring). FUZZY mode additionally accepts typos and is
 * slower, so the UI runs EXACT first and FUZZY only when that finds few results.
 */
object AssetSearcher {

    enum class Mode { EXACT, FUZZY }

    data class SearchResult(val asset: IndexedAssetEntity, val score: Double)

    suspend fun search(
        query: String,
        mode: Mode,
        limit: Int = 200,
        pageSize: Int = 4000,
        fetchPage: suspend (afterId: Long, pageSize: Int) -> List<IndexedAssetEntity>
    ): List<SearchResult> {
        val words = AssetTokenizer.tokenize(query).distinct()
        if (words.isEmpty()) return emptyList()

        val heap = PriorityQueue<SearchResult>(limit + 1, compareBy<SearchResult> { it.score })
        var afterId = 0L
        while (true) {
            val page = fetchPage(afterId, pageSize)
            if (page.isEmpty()) break
            for (entity in page) {
                val score = scoreEntity(entity, words, mode) ?: continue
                if (heap.size < limit) {
                    heap.add(SearchResult(entity, score))
                } else {
                    val worst = heap.peek()
                    if (worst != null && score > worst.score) {
                        heap.poll()
                        heap.add(SearchResult(entity, score))
                    }
                }
            }
            afterId = page[page.size - 1].id
            currentCoroutineContext().ensureActive()
            if (page.size < pageSize) break
        }
        return heap.sortedByDescending { it.score }
    }

    private fun scoreEntity(e: IndexedAssetEntity, words: List<String>, mode: Mode): Double? {
        val tokens = e.searchTokens.split(' ')
        var total = 0.0
        for (w in words) {
            var best: Double? = null
            for (t in tokens) {
                if (t.isEmpty()) continue
                val s = FuzzyMatcher.exactScore(t, w)
                if (s != null && (best == null || s > best)) best = s
            }
            if (best == null && mode == Mode.FUZZY) {
                for (t in tokens) {
                    if (t.isEmpty()) continue
                    val s = FuzzyMatcher.fuzzyScore(t, w)
                    if (s != null && (best == null || s > best)) best = s
                }
            }
            if (best == null) return null
            total += best
        }
        val name = e.assetName.lowercase()
        if (words.any { name.contains(it) }) total += 0.25
        total -= e.internalPath.length * 0.001
        return total
    }
}
