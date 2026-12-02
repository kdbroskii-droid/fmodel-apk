package com.kdbroskii.fmodelmobile.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kdbroskii.fmodelmobile.AppContainer
import com.kdbroskii.fmodelmobile.database.IndexedAssetEntity
import com.kdbroskii.fmodelmobile.search.AssetSearcher
import com.kdbroskii.fmodelmobile.ui.components.AssetDetailsDialog
import com.kdbroskii.fmodelmobile.ui.components.ScreenHeader
import kotlinx.coroutines.delay

/**
 * Searches every indexed file. Words may be typed out of order and may contain typos
 * ("build stair" finds "buildplaceddown-stair"). The fast exact pass runs first; the typo-tolerant
 * pass runs only when the exact pass finds few results.
 */
@Composable
fun SearchScreen(app: AppContainer) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<AssetSearcher.SearchResult>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var usedFuzzy by remember { mutableStateOf(false) }
    var total by remember { mutableStateOf(0) }
    var selected by remember { mutableStateOf<IndexedAssetEntity?>(null) }

    LaunchedEffect(Unit) { total = app.assetRepository.count() }

    LaunchedEffect(query) {
        if (query.isBlank()) {
            results = emptyList()
            searching = false
            usedFuzzy = false
            return@LaunchedEffect
        }
        searching = true
        delay(300)
        val fetch: suspend (Long, Int) -> List<IndexedAssetEntity> = { after, size ->
            app.assetRepository.page(after, size)
        }
        val exact = AssetSearcher.search(query, AssetSearcher.Mode.EXACT, fetchPage = fetch)
        if (exact.size >= 20) {
            results = exact
            usedFuzzy = false
        } else {
            results = AssetSearcher.search(query, AssetSearcher.Mode.FUZZY, fetchPage = fetch)
            usedFuzzy = true
        }
        searching = false
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { ScreenHeader("Search", "$total indexed files. Typos and out-of-order words are allowed.") }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Words from the file path") },
                placeholder = { Text("e.g. build stair") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true
            )
        }
        item {
            when {
                searching -> CircularProgressIndicator()
                query.isNotBlank() && results.isEmpty() -> Text("No matches for \"$query\".")
                results.isNotEmpty() -> Text(
                    "${results.size} result(s)" + if (usedFuzzy) " (typo-tolerant match)" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        items(results, key = { it.asset.id }) { r ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { selected = r.asset }
                    .padding(vertical = 8.dp)
            ) {
                Text(r.asset.assetName, style = MaterialTheme.typography.bodyLarge)
                Text(r.asset.internalPath, style = MaterialTheme.typography.bodySmall)
                Text(
                    "${r.asset.assetType ?: "unknown type"} · from ${r.asset.containerSource.substringAfterLast('/')}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    selected?.let { asset ->
        AssetDetailsDialog(asset = asset, onDismiss = { selected = null })
    }
}
