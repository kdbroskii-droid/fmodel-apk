package com.kdbroskii.fmodelmobile.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kdbroskii.fmodelmobile.AppContainer
import com.kdbroskii.fmodelmobile.data.ContainerInfo
import com.kdbroskii.fmodelmobile.data.ContainerLoadState
import com.kdbroskii.fmodelmobile.data.DetectedGame
import com.kdbroskii.fmodelmobile.data.isPending
import com.kdbroskii.fmodelmobile.data.isRunning
import com.kdbroskii.fmodelmobile.export.ExportFormat
import com.kdbroskii.fmodelmobile.export.ExportResult
import com.kdbroskii.fmodelmobile.ui.components.MessageCard
import com.kdbroskii.fmodelmobile.ui.components.ScreenHeader
import com.kdbroskii.fmodelmobile.ui.components.formatBytes
import com.kdbroskii.fmodelmobile.ui.components.stateColor
import com.kdbroskii.fmodelmobile.ui.components.stateLabel
import kotlinx.coroutines.launch

@Composable
fun GameDetailScreen(app: AppContainer, game: DetectedGame, onBrowseAssets: () -> Unit) {
    val infoMap by app.scheduler.containerInfo.collectAsState()
    val scope = rememberCoroutineScope()
    var exportMessage by remember { mutableStateOf<String?>(null) }
    var exportIsError by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }

    // Opening a game puts its pending containers at the front of the queue.
    LaunchedEffect(game.folderPath) {
        val known = app.scheduler.containerInfo.value
        app.scheduler.enqueue(game.containers.filter { it.path !in known })
        app.scheduler.prioritizeGame(game.folderPath)
    }

    fun runExport(uri: Uri?, format: ExportFormat) {
        if (uri == null) return
        exporting = true
        exportMessage = null
        scope.launch {
            when (val r = app.exportManager.exportGame(uri, format, game)) {
                is ExportResult.Success -> {
                    exportMessage = "Exported ${r.assetCount} files."
                    exportIsError = false
                }
                is ExportResult.Failure -> {
                    exportMessage = r.message
                    exportIsError = true
                }
            }
            exporting = false
        }
    }

    val jsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.JSON.mimeType)
    ) { runExport(it, ExportFormat.JSON) }
    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.CSV.mimeType)
    ) { runExport(it, ExportFormat.CSV) }
    val txtLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.TXT.mimeType)
    ) { runExport(it, ExportFormat.TXT) }

    val containers = remember(game) { game.containers.sortedByDescending { it.sizeBytes ?: -1L } }
    val indexedFiles = game.containers.sumOf { infoMap[it.path]?.assetCount ?: it.assetCount }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            ScreenHeader(game.displayName, game.folderPath)
            val identity = game.identity
            if (identity?.titleId != null || identity?.appVersion != null) {
                Text(
                    listOfNotNull(
                        identity?.titleId?.let { "Title ID: $it" },
                        identity?.appVersion?.let { "Version: $it" }
                    ).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${game.containers.size} container(s) · ${formatBytes(game.totalBytes)} · $indexedFiles files indexed",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Button(onClick = onBrowseAssets, enabled = indexedFiles > 0, modifier = Modifier.fillMaxWidth()) {
                        Text("Browse indexed files")
                    }
                    Text("Export the file list (names, paths, types, sizes):", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { jsonLauncher.launch(app.exportManager.suggestedFileName(game, ExportFormat.JSON)) },
                            enabled = indexedFiles > 0 && !exporting,
                            modifier = Modifier.weight(1f)
                        ) { Text("JSON") }
                        OutlinedButton(
                            onClick = { csvLauncher.launch(app.exportManager.suggestedFileName(game, ExportFormat.CSV)) },
                            enabled = indexedFiles > 0 && !exporting,
                            modifier = Modifier.weight(1f)
                        ) { Text("CSV") }
                        OutlinedButton(
                            onClick = { txtLauncher.launch(app.exportManager.suggestedFileName(game, ExportFormat.TXT)) },
                            enabled = indexedFiles > 0 && !exporting,
                            modifier = Modifier.weight(1f)
                        ) { Text("TXT") }
                    }
                    if (exporting) Text("Exporting...", style = MaterialTheme.typography.bodySmall)
                    exportMessage?.let { MessageCard(it, isError = exportIsError) }
                }
            }
        }

        item { Text("Containers", style = MaterialTheme.typography.titleMedium) }

        items(containers, key = { it.path }) { c ->
            val info = infoMap[c.path] ?: ContainerInfo(c.state, null, c.assetCount)
            Card(
                onClick = { app.scheduler.prioritize(c.path) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row {
                        Text(c.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text(c.type.name, style = MaterialTheme.typography.labelMedium)
                    }
                    Text(
                        "${c.sizeBytes?.let { formatBytes(it) } ?: "size unknown"} · ${stateLabel(info.state)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = stateColor(info.state)
                    )
                    info.message?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val canRetry = info.state == ContainerLoadState.FAILED ||
                        info.state == ContainerLoadState.ENCRYPTED ||
                        info.state == ContainerLoadState.CANCELLED
                    if (canRetry) {
                        OutlinedButton(onClick = { app.scheduler.retry(c.path) }) { Text("Retry") }
                    } else if (info.state.isPending || info.state.isRunning) {
                        OutlinedButton(onClick = { app.scheduler.cancel(c.path) }) { Text("Cancel") }
                    }
                }
            }
        }
    }
}
