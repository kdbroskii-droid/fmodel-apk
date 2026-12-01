package com.kdbroskii.fmodelmobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kdbroskii.fmodelmobile.AppContainer
import com.kdbroskii.fmodelmobile.data.ContainerLoadState
import com.kdbroskii.fmodelmobile.data.DetectedGame
import com.kdbroskii.fmodelmobile.scanner.GameScanner
import com.kdbroskii.fmodelmobile.ui.components.MessageCard
import com.kdbroskii.fmodelmobile.ui.components.ScreenHeader
import com.kdbroskii.fmodelmobile.ui.components.formatBytes

@Composable
fun GamesScreen(
    app: AppContainer,
    games: List<DetectedGame>,
    scanProgress: GameScanner.ScanProgress?,
    onOpenGame: (DetectedGame) -> Unit,
    onCancelScan: () -> Unit
) {
    val progress by app.scheduler.progress.collectAsState()
    val infoMap by app.scheduler.containerInfo.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { ScreenHeader("Games", "Detected Unreal Engine games and their indexing progress") }

        item {
            when (val s = scanProgress) {
                is GameScanner.ScanProgress.Scanning -> Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("  Scanning folders (${s.directories} so far, ${s.containersFound} containers found)")
                        }
                        Text(s.currentPath, style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = onCancelScan) { Text("Cancel scan") }
                    }
                }
                is GameScanner.ScanProgress.Identifying -> MessageCard(s.message)
                is GameScanner.ScanProgress.Completed -> MessageCard(
                    "Scan finished: ${s.gameCount} game(s), ${s.containerCount} container(s)." +
                        if (s.warnings.isNotEmpty()) "\nNotes: " + s.warnings.take(3).joinToString("; ") else ""
                )
                is GameScanner.ScanProgress.Failed -> MessageCard(s.message, isError = true)
                GameScanner.ScanProgress.Cancelled -> MessageCard("Scan cancelled.")
                null -> {}
            }
        }

        if (progress.total > 0) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Indexing containers", style = MaterialTheme.typography.titleSmall)
                        LinearProgressIndicator(
                            progress = { progress.completed.toFloat() / progress.total.toFloat() },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "${progress.completed} of ${progress.total} containers finished" +
                                if (progress.failed > 0) " (${progress.failed} failed)" else "",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (progress.runningFiles.isNotEmpty()) {
                            Text(
                                "Working on: " + progress.runningFiles.joinToString(", "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        for (err in progress.errors.take(3)) {
                            Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }

        if (games.isEmpty()) {
            item {
                Text(
                    "No games yet. Connect to the PS4, browse to a folder, and choose \"Scan this folder for games\".",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        items(games, key = { it.folderPath }) { game ->
            val infos = game.containers.map { infoMap[it.path]?.state ?: it.state }
            val done = infos.count { it == ContainerLoadState.COMPLETE }
            val files = game.containers.sumOf { infoMap[it.path]?.assetCount ?: it.assetCount }
            Card(onClick = { onOpenGame(game) }, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(game.displayName, style = MaterialTheme.typography.titleMedium)
                    game.identity?.titleId?.let { Text("Title ID: $it", style = MaterialTheme.typography.bodySmall) }
                    Text(
                        game.folderPath,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "${game.containers.size} container(s) · ${formatBytes(game.totalBytes)} · " +
                            game.containers.map { it.type.name }.distinct().joinToString("/"),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "$done of ${game.containers.size} indexed · $files files",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
