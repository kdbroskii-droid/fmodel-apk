package com.kdbroskii.fmodelmobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.kdbroskii.fmodelmobile.data.*
import kotlinx.coroutines.launch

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
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("2121") }
    var username by remember { mutableStateOf("anonymous") }
    var password by remember { mutableStateOf("") }
    var startPath by remember { mutableStateOf("/user/app") }
    var query by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf<ScanSummary?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf(false) }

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
                                supportingText = { Text("Change this to the PS4 folder that contains installed applications.") })
                            Button(
                                onClick = {
                                    error = null; summary = null; scanning = true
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
                    item {
                        Text("Scan results", style = MaterialTheme.typography.headlineSmall)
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
                    val filtered = result.items.filter {
                        val q = query.trim()
                        q.isEmpty() || it.appFolder.contains(q, true) ||
                            it.fileName.contains(q, true) || it.path.contains(q, true)
                    }
                    if (filtered.isEmpty()) item {
                        Text("No matching PAK, UTOC or UCAS files were found.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(filtered) { item -> ContainerRow(item) }
                    items(result.warnings) { warning ->
                        Text("Note: $warning", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall)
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
                Text(item.appFolder, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                SuggestionChip(onClick = {}, label = { Text(item.kind.name) })
            }
            Text(item.fileName, style = MaterialTheme.typography.bodyMedium)
            Text(item.path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(item.sizeBytes?.let { formatBytes(it) } ?: "Size unavailable",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024) return "%.1f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}
