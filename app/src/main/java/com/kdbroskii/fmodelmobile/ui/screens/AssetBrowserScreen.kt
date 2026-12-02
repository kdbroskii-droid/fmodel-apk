package com.kdbroskii.fmodelmobile.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kdbroskii.fmodelmobile.AppContainer
import com.kdbroskii.fmodelmobile.data.DetectedGame
import com.kdbroskii.fmodelmobile.database.IndexedAssetEntity
import com.kdbroskii.fmodelmobile.ui.components.AssetDetailsDialog
import com.kdbroskii.fmodelmobile.ui.components.ScreenHeader
import com.kdbroskii.fmodelmobile.ui.components.formatBytes

/** Walks the indexed file tree of one game, folder by folder. */
@Composable
fun AssetBrowserScreen(app: AppContainer, game: DetectedGame) {
    var current by remember(game.folderPath) { mutableStateOf("") }
    var folders by remember(game.folderPath) { mutableStateOf<List<String>>(emptyList()) }
    var files by remember(game.folderPath) { mutableStateOf<List<IndexedAssetEntity>>(emptyList()) }
    var selected by remember { mutableStateOf<IndexedAssetEntity?>(null) }

    LaunchedEffect(game.folderPath, current) {
        val prefix = if (current.isEmpty()) "" else "$current/"
        folders = app.assetRepository.directoriesForGame(game.folderPath)
            .filter { it.startsWith(prefix) && it.length > prefix.length }
            .map { it.removePrefix(prefix).substringBefore('/') }
            .distinct()
            .sorted()
        files = app.assetRepository.filesInDir(game.folderPath, current, 500)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item { ScreenHeader(game.displayName, "/" + current) }
        if (current.isNotEmpty()) {
            item {
                OutlinedButton(onClick = { current = current.substringBeforeLast('/', "") }) {
                    Text("Up one folder")
                }
            }
        }
        items(folders) { name ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { current = if (current.isEmpty()) name else "$current/$name" }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Folder, contentDescription = null)
                Text("  $name", style = MaterialTheme.typography.bodyLarge)
            }
        }
        items(files, key = { it.id }) { asset ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { selected = asset }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.InsertDriveFile, contentDescription = null)
                Column(modifier = Modifier.padding(start = 12.dp)) {
                    Text(asset.assetName, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        (asset.assetType ?: "unknown") + (asset.originalSize?.let { " · " + formatBytes(it) } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (folders.isEmpty() && files.isEmpty()) {
            item { Text("Nothing indexed in this folder yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }

    selected?.let { asset -> AssetDetailsDialog(asset) { selected = null } }
}
