package com.kdbroskii.fmodelmobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.kdbroskii.fmodelmobile.data.*
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { FModelMobileApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FModelMobileApp() {
    val scanner = remember { ReadOnlyFtpScanner() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("2121") }
    var username by remember { mutableStateOf("anonymous") }
    var password by remember { mutableStateOf("") }
    var startPath by remember { mutableStateOf("/user/app") }
    var query by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf<ScanSummary?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var selectedGame by remember { mutableStateOf<String?>(null) }
    var pendingExport by remember { mutableStateOf("") }
    var exportStatus by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val output = context.contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("Could not open the selected save location.")
                output.bufferedWriter().use { it.write(pendingExport) }
            }.onSuccess {
                exportStatus = "Export saved successfully."
            }.onFailure {
                exportStatus = "Export failed: ${it.message ?: "unknown error"}"
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = androidx.compose.ui.graphics.Color(0xFF9BBEFF),
        secondary = androidx.compose.ui.graphics.Color(0xFFB7C9E8),
        background = androidx.compose.ui.graphics.Color(0xFF0D1422),
        surface = androidx.compose.ui.graphics.Color(0xFF172235)
    )) {
        Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = RoundedCornerShape(15.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                            Icon(Icons.Rounded.Folder, null, modifier = Modifier.padding(12.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("FModel Mobile", style = MaterialTheme.typography.headlineSmall)
                            Text("PS4 game container scanner", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        AssistChip(onClick = {}, label = { Text("Read-only") },
                            leadingIcon = { Icon(Icons.Rounded.SettingsEthernet, null) })
                    }
                }
                item {
                    ElevatedCard {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("FTP connection", style = MaterialTheme.typography.titleLarge)
                            OutlinedTextField(host, { host = it }, Modifier.fillMaxWidth(),
                                label = { Text("PS4 IP address") }, singleLine = true,
                                placeholder = { Text("192.168.1.100") })
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(port, { port = it.filter(Char::isDigit) },
                                    Modifier.weight(0.7f), label = { Text("Port") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                                OutlinedTextField(username, { username = it },
                                    Modifier.weight(1.3f), label = { Text("Username") }, singleLine = true)
                            }
                            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(),
                                label = { Text("Password (if required)") }, singleLine = true,
                                visualTransformation = PasswordVisualTransformation())
                            OutlinedTextField(startPath, { startPath = it }, Modifier.fillMaxWidth(),
                                label = { Text("Start folder") }, singleLine = true,
                                supportingText = { Text("Choose the PS4 directory that contains installed applications.") })
                            Button(
                                onClick = {
                                    error = null; summary = null; selectedGame = null; scanning = true
                                    scope.launch {
                                        try {
                                            summary = scanner.scan(FtpSettings(host, port.toIntOrNull() ?: 2121, username, password, startPath))
                                        } catch (e: Exception) {
                                            error = e.message ?: "Connection or scan failed."
                                        } finally { scanning = false }
                                    }
                                },
                                enabled = !scanning && host.isNotBlank(),
                                modifier = Modifier.fillMaxWidth().height(52.dp)
                            ) {
                                if (scanning) CircularProgressIndicator(Modifier.size(19.dp), strokeWidth = 2.dp)
                                else Icon(Icons.Rounded.Search, null)
                                Spacer(Modifier.width(8.dp))
                                Text(if (scanning) "Scanning folders…" else "Connect and scan for containers")
                            }
                            Text("This app only lists folders and reads file metadata. It does not transfer or change console files.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (error != null) item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Text(error!!, Modifier.padding(14.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
                summary?.let { result ->
                    if (selectedGame == null) {
                        item {
                            Text("Detected games", style = MaterialTheme.typography.headlineSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatCard("Apps found", result.appCount.toString(), Modifier.weight(1f))
                                StatCard("Containers", result.items.size.toString(), Modifier.weight(1f))
                                StatCard("Folders", result.directoriesVisited.toString(), Modifier.weight(1f))
                            }
                        }
                        item {
                            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(),
                                label = { Text("Filter by game, filename or path") }, singleLine = true,
                                leadingIcon = { Icon(Icons.Rounded.Search, null) })
                        }
                        val groups = result.items.groupBy { it.appFolder }.toSortedMap()
                            .filter { (game, files) ->
                                val q = query.trim()
                                q.isEmpty() || game.contains(q, true) ||
                                    files.any { it.fileName.contains(q, true) || it.path.contains(q, true) }
                            }
                        if (groups.isEmpty()) item {
                            Text("No matching PAK, UTOC or UCAS files were found.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        items(groups.entries.toList()) { (game, files) ->
                            Card(onClick = { selectedGame = game; exportStatus = null }) {
                                Row(Modifier.fillMaxWidth().padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                                        Icon(Icons.Rounded.Folder, null, Modifier.padding(11.dp))
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(game, style = MaterialTheme.typography.titleMedium)
                                        Text("${files.size} Unreal container file(s)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(files.joinToString(" · ") { it.kind.name }.take(70),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary)
                                    }
                                    Text("›", style = MaterialTheme.typography.headlineSmall)
                                }
                            }
                        }
                        items(result.warnings) { warning ->
                            Text("Note: $warning", color = MaterialTheme.colorScheme.tertiary,
                                style = MaterialTheme.typography.bodySmall)
                        }
                    } else {
                        val game = selectedGame!!
                        val gameItems = result.items.filter { it.appFolder == game }
                        item {
                            TextButton(onClick = { selectedGame = null; exportStatus = null }) {
                                Icon(Icons.Rounded.ArrowBack, null)
                                Spacer(Modifier.width(6.dp))
                                Text("All detected games")
                            }
                            Text(game, style = MaterialTheme.typography.headlineSmall)
                            Text("${gameItems.size} container file(s)",
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        item {
                            ElevatedCard {
                                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("Export scan metadata", style = MaterialTheme.typography.titleMedium)
                                    Text("Save the detected file names, paths, types and sizes. This is container metadata, not decoded Unreal asset data.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        listOf("json", "txt", "csv").forEach { format ->
                                            OutlinedButton(onClick = {
                                                pendingExport = buildMetadataExport(game, gameItems, format)
                                                val safeName = game.replace(Regex("[^A-Za-z0-9._-]"), "_")
                                                exportLauncher.launch("FModel-$safeName-metadata.$format")
                                            }, modifier = Modifier.weight(1f)) {
                                                Text(format.uppercase(Locale.ROOT))
                                            }
                                        }
                                    }
                                    exportStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                        }
                        item {
                            ElevatedCard {
                                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Low-lag asset loading", style = MaterialTheme.typography.titleMedium)
                                    Text("The loading scheduler is in place for the parser: one container at a time, largest files first, in short batches. Selecting a game will move its remaining containers to the front of the queue. Actual Unreal asset decoding and previews are still to be integrated.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        items(gameItems) { container -> ContainerRow(container) }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    ElevatedCard(modifier) {
        Column(Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ContainerRow(item: ScanItem) {
    ElevatedCard {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.fileName, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                SuggestionChip(onClick = {}, label = { Text(item.kind.name) })
            }
            Text(item.path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(item.sizeBytes?.let { formatBytes(it) } ?: "Size unavailable",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
        }
    }
}

private fun buildMetadataExport(game: String, items: List<ScanItem>, format: String): String {
    return when (format) {
        "json" -> {
            val rows = items.joinToString(",\n") { item ->
                "    {\n" +
                    "      \"fileName\": \"${jsonEscape(item.fileName)}\",\n" +
                    "      \"path\": \"${jsonEscape(item.path)}\",\n" +
                    "      \"type\": \"${item.kind.name}\",\n" +
                    "      \"sizeBytes\": ${item.sizeBytes ?: "null"}\n" +
                    "    }"
            }
            "{\n  \"gameFolder\": \"${jsonEscape(game)}\",\n  \"containers\": [\n$rows\n  ]\n}\n"
        }
        "csv" -> {
            val rows = items.joinToString("\n") { item ->
                listOf(item.fileName, item.path, item.kind.name, item.sizeBytes?.toString() ?: "")
                    .joinToString(",") { csvEscape(it) }
            }
            "fileName,path,type,sizeBytes\n$rows\n"
        }
        else -> buildString {
            appendLine("FModel Mobile — container scan")
            appendLine("Game folder: $game")
            appendLine("Container count: ${items.size}")
            appendLine()
            items.forEach { item ->
                appendLine("[${item.kind.name}] ${item.fileName}")
                appendLine("Path: ${item.path}")
                appendLine("Size: ${item.sizeBytes?.let { formatBytes(it) } ?: "Unavailable"}")
                appendLine()
            }
        }
    }
}

private fun jsonEscape(value: String): String = value
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
    .replace("\n", "\\n")
    .replace("\r", "\\r")

private fun csvEscape(value: String): String = "\"" + value.replace("\"", "\"\"") + "\""

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024) return "%.1f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}
