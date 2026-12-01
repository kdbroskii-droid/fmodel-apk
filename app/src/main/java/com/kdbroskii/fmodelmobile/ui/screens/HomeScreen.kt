package com.kdbroskii.fmodelmobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kdbroskii.fmodelmobile.AppContainer
import com.kdbroskii.fmodelmobile.ui.components.MessageCard
import com.kdbroskii.fmodelmobile.ui.components.ScreenHeader
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(app: AppContainer, isConnected: Boolean, gameCount: Int, onConnect: () -> Unit) {
    var indexedFiles by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            indexedFiles = app.assetRepository.count()
            delay(2000)
        }
    }
    val progress by app.scheduler.progress.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenHeader("FModel Mobile", "Unreal Engine archive explorer for PS4 (GoldHEN FTP, read-only)")

        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (isConnected) "Connected to the PS4" else "Not connected",
                    style = MaterialTheme.typography.titleMedium
                )
                if (!isConnected) {
                    Button(onClick = onConnect, modifier = Modifier.fillMaxWidth()) { Text("Connect to PS4") }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat("Games", gameCount.toString(), Modifier.weight(1f))
            Stat("Containers", "${progress.completed}/${progress.total}", Modifier.weight(1f))
            Stat("Files indexed", indexedFiles.toString(), Modifier.weight(1f))
        }

        MessageCard(
            "How it works: scan a folder on the PS4, and each .pak and .utoc container's file list is read in the background, " +
                "largest first. Open a game to move its containers to the front. Then browse or search the indexed files.\n\n" +
                "Not done yet: previews and decoding of asset contents (textures, audio, models). Only file lists and metadata are read."
        )
        MessageCard(
            "Tip: installed PS4 games are often only browsable over FTP while mounted (for example while the game is running). " +
                "If a scan finds nothing, check /mnt/sandbox on the PS4."
        )
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    ElevatedCard(modifier = modifier) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
