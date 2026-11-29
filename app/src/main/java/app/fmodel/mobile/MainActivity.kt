package app.fmodel.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { FModelHome() } } }
    }
}

@Composable
private fun FModelHome() {
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("2121") }
    var username by remember { mutableStateOf("anonymous") }
    var password by remember { mutableStateOf("") }
    var startPath by remember { mutableStateOf("/user/app") }
    var query by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Enter your PS4 FTP details to scan.") }
    var busy by remember { mutableStateOf(false) }
    var summary by remember { mutableStateOf<ScanSummary?>(null) }
    val scope = rememberCoroutineScope()
    val visible = summary?.findings.orEmpty().filter { query.isBlank() || it.path.contains(query, true) }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("FModel Mobile", style = MaterialTheme.typography.headlineMedium)
        Text("PS4 game container scanner", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("FTP connection", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(host, { host = it }, label = { Text("PS4 IP address") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(port, { port = it.filter(Char::isDigit) }, label = { Text("Port") }, modifier = Modifier.weight(1f),
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(username, { username = it }, label = { Text("Username") }, modifier = Modifier.weight(1.5f), singleLine = true)
                }
                OutlinedTextField(password, { password = it }, label = { Text("Password (if required)") }, modifier = Modifier.fillMaxWidth(),
                    singleLine = true, visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(startPath, { startPath = it }, label = { Text("Folder to scan") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Button(onClick = {
                    val p = port.toIntOrNull()
                    if (p == null) status = "Enter a valid port."
                    else scope.launch {
                        busy = true; summary = null; status = "Connecting and scanning…"
                        try {
                            summary = FtpContainerScanner().scan(host, p, username, password, startPath)
                            status = "Scan complete."
                        } catch (e: Exception) {
                            status = e.message ?: "Scan failed. Check the FTP details."
                        } finally { busy = false }
                    }
                }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    if (busy) CircularProgressIndicator()
                    else Text("Scan for PAK / UTOC / UCAS")
                }
                Text("Read-only: lists folders and file metadata. It does not change PS4 files.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(status, style = MaterialTheme.typography.bodyMedium)
        summary?.let { result ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("Containers", result.findings.size.toString(), Modifier.weight(1f))
                StatCard("Folders", result.directoriesVisited.toString(), Modifier.weight(1f))
                StatCard("Files checked", result.filesChecked.toString(), Modifier.weight(1f))
            }
            OutlinedTextField(query, { query = it }, label = { Text("Search results") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            if (visible.isEmpty()) Text("No matching containers found.")
            else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(visible) { item ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(item.name, style = MaterialTheme.typography.titleSmall)
                            Text(item.path, style = MaterialTheme.typography.bodySmall)
                            Text("${item.extension.uppercase(Locale.ROOT)} · ${formatBytes(item.sizeBytes)}",
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier) { Column(Modifier.padding(10.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge)
        Text(label, style = MaterialTheme.typography.labelSmall)
    } }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = -1
    do { value /= 1024.0; index++ } while (value >= 1024 && index < units.lastIndex)
    return String.format(Locale.ROOT, "%.1f %s", value, units[index])
}
