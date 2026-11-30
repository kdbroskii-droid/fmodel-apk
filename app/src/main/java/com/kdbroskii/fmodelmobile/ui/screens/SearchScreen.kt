package com.kdbroskii.fmodelmobile.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kdbroskii.fmodelmobile.data.AssetRepository
import com.kdbroskii.fmodelmobile.search.AssetSearcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Lets the user search across every asset the parser has indexed so far,
 * across all scanned games and containers. Matching is multi-keyword and
 * typo-tolerant (see search/AssetSearcher.kt) — e.g. "build stair" will find
 * an asset named "BuildPlacedDown_Stair".
 *
 * The underlying corpus is whatever AssetRepository currently holds, which is
 * populated exclusively by parser output — there's nothing game-specific
 * hardcoded here.
 */
@Composable
fun SearchScreen(assetRepository: AssetRepository) {
    var query by remember { mutableStateOf("") }
    var index by remember { mutableStateOf<List<AssetSearcher.IndexedAsset>>(emptyList()) }
    var results by remember { mutableStateOf<List<AssetSearcher.SearchResult>>(emptyList()) }
    var isLoadingIndex by remember { mutableStateOf(true) }
    var isSearching by remember { mutableStateOf(false) }
    var totalIndexedCount by remember { mutableStateOf(0) }

    // Build (or rebuild) the search index from whatever the parser has written so far.
    LaunchedEffect(Unit) {
        isLoadingIndex = true
        val assets = assetRepository.getAllIndexedAssets()
        totalIndexedCount = assets.size
        index = withContext(Dispatchers.Default) { AssetSearcher.buildIndex(assets) }
        isLoadingIndex = false
    }

    // Debounce: wait for the user to pause typing before actually searching,
    // so every keystroke doesn't trigger a full re-score of the index.
    LaunchedEffect(query, index) {
        if (query.isBlank()) {
            results = emptyList()
            return@LaunchedEffect
        }
        isSearching = true
        delay(250)
        val computed = withContext(Dispatchers.Default) { AssetSearcher.search(index, query) }
        results = computed
        isSearching = false
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Search Assets", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 12.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search by name or path (typos OK)") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        Text(
            if (isLoadingIndex) "Loading index…" else "$totalIndexedCount asset(s) indexed so far",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 8.dp, bottom = 12.dp)
        )

        if (isSearching) {
            CircularProgressIndicator(modifier = Modifier.padding(bottom = 12.dp))
        }

        if (query.isNotBlank() && !isSearching && results.isEmpty()) {
            Text("No matches for \"$query\".")
        }

        LazyColumn {
            items(results) { result ->
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                    Text(result.asset.assetName, style = MaterialTheme.typography.bodyLarge)
                    Text(result.asset.internalPath, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "${result.asset.assetType ?: "unknown type"} · " +
                            "${result.asset.originalSize ?: "?"} bytes · " +
                            "from ${result.asset.containerSource.substringAfterLast('/')}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}
