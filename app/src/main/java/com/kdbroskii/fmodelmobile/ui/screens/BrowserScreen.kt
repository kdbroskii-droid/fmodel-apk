package com.kdbroskii.fmodelmobile.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kdbroskii.fmodelmobile.AppContainer
import com.kdbroskii.fmodelmobile.data.FtpEntry
import com.kdbroskii.fmodelmobile.ftp.FtpListResult
import com.kdbroskii.fmodelmobile.ui.components.MessageCard
import com.kdbroskii.fmodelmobile.ui.components.formatBytes

@Composable
fun BrowserScreen(app: AppContainer, onScan: (String) -> Unit) {
    var path by remember { mutableStateOf("/user/app") }
    var entries by remember { mutableStateOf<List<FtpEntry>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var reloadTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(path, reloadTick) {
        loading = true
        error = null
        when (val result = app.browser.listDirectory(path)) {
            is FtpListResult.Success -> entries = result.entries
            is FtpListResult.Failure -> {
                entries = emptyList()
                error = result.message
            }
        }
        loading = false
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(path, style = MaterialTheme.typography.titleMedium)

        Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            for (suggested in app.browser.suggestedStartPaths) {
                TextButton(onClick = { path = suggested }) { Text(suggested) }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onScan(path) }, modifier = Modifier.weight(1f)) {
                Text("Scan this folder for games")
            }
            IconButton(onClick = { reloadTick++ }) { Icon(Icons.Rounded.Refresh, contentDescription = "Refresh") }
        }
        Text(
            "Scanning looks through this folder and its subfolders for .pak and .utoc files, then indexes them in the background.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (loading) CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        error?.let { MessageCard(it, isError = true) }

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            if (path != "/") {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { path = path.trimEnd('/').substringBeforeLast('/', "").ifEmpty { "/" } }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Folder, contentDescription = null)
                        Text("  ..", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            items(entries, key = { it.fullPath }) { entry ->
                val canOpen = entry.isDirectory || entry.isSymbolicLink
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = canOpen) { path = entry.fullPath }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (canOpen) Icons.Rounded.Folder else Icons.Rounded.InsertDriveFile,
                        contentDescription = null
                    )
                    Column(modifier = Modifier.padding(start = 12.dp)) {
                        Text(entry.name, style = MaterialTheme.typography.bodyLarge)
                        if (!entry.isDirectory && !entry.isSymbolicLink) {
                            Text(
                                (entry.sizeBytes?.let { formatBytes(it) } ?: "size unknown") +
                                    (entry.extension?.let { "  .$it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
