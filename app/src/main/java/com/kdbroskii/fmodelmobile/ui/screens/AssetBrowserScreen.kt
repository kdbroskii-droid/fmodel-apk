package com.kdbroskii.fmodelmobile.ui.screens

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kdbroskii.fmodelmobile.AppContainer
import com.kdbroskii.fmodelmobile.data.DetectedGame
import com.kdbroskii.fmodelmobile.database.IndexedAssetEntity
import com.kdbroskii.fmodelmobile.parser.AesKeys
import com.kdbroskii.fmodelmobile.parser.ExtractException
import com.kdbroskii.fmodelmobile.parser.PakExtractor
import com.kdbroskii.fmodelmobile.parser.StaticKeyProvider
import com.kdbroskii.fmodelmobile.ui.components.AssetDetailsDialog
import com.kdbroskii.fmodelmobile.ui.components.ScreenHeader
import com.kdbroskii.fmodelmobile.ui.components.formatBytes
import kotlinx.coroutines.launch
import java.io.IOException

/** Walks the indexed file tree of one game, folder by folder, and can save a file's original bytes. */
@Composable
fun AssetBrowserScreen(app: AppContainer, game: DetectedGame) {
    val context: Context = LocalContext.current
    val scope = rememberCoroutineScope()

    var current by remember(game.folderPath) { mutableStateOf("") }
    var folders by remember(game.folderPath) { mutableStateOf<List<String>>(emptyList()) }
    var files by remember(game.folderPath) { mutableStateOf<List<IndexedAssetEntity>>(emptyList()) }
    var selected by remember { mutableStateOf<IndexedAssetEntity?>(null) }
    var saveTarget by remember { mutableStateOf<IndexedAssetEntity?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }

    LaunchedEffect(game.folderPath, current) {
        val prefix = if (current.isEmpty()) "" else "$current/"
        folders = app.assetRepository.directoriesForGame(game.folderPath)
            .filter { it.startsWith(prefix) && it.length > prefix.length }
            .map { it.removePrefix(prefix).substringBefore('/') }
            .distinct()
            .sorted()
        files = app.assetRepository.filesInDir(game.folderPath, current, 500)
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val asset = saveTarget
        saveTarget = null
        if (uri == null || asset == null) return@rememberLauncherForActivityResult
        val container = game.containers.firstOrNull { it.path == asset.containerSource }
        if (container == null) {
            status = "This file's container is no longer part of the game. Re-scan and try again."
            statusIsError = true
            return@rememberLauncherForActivityResult
        }
        status = "Saving ${asset.assetName}..."
        statusIsError = false
        scope.launch {
            try {
                val out = context.contentResolver.openOutputStream(uri)
                    ?: throw ExtractException("Could not open the chosen location for writing.")
                val extractor = PakExtractor(app.ftp, StaticKeyProvider(AesKeys.parse(app.settings.aesKeyHex)))
                val bytes = out.use { extractor.extract(container, asset.internalPath, it) }
                status = "Saved ${asset.assetName} (${formatBytes(bytes)})."
                statusIsError = false
            } catch (e: ExtractException) {
                status = e.message ?: "Could not save this file."
                statusIsError = true
            } catch (e: IOException) {
                status = "Saving failed: ${e.message}"
                statusIsError = true
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item { ScreenHeader(game.displayName, "/" + current) }
        status?.let {
            item {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }
        }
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

    selected?.let { asset ->
        AssetDetailsDialog(
            asset = asset,
            onDismiss = { selected = null },
            onSave = if (asset.containerSource.endsWith(".pak", ignoreCase = true)) {
                {
                    saveTarget = asset
                    selected = null
                    saveLauncher.launch(asset.internalPath.substringAfterLast('/'))
                }
            } else {
                null
            }
        )
    }
}
