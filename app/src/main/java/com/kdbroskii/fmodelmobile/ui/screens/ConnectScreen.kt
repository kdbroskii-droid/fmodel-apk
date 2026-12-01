package com.kdbroskii.fmodelmobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.kdbroskii.fmodelmobile.AppContainer
import com.kdbroskii.fmodelmobile.ftp.FtpConnectionResult
import com.kdbroskii.fmodelmobile.ftp.FtpCredentials
import com.kdbroskii.fmodelmobile.ui.components.MessageCard
import com.kdbroskii.fmodelmobile.ui.components.ScreenHeader
import kotlinx.coroutines.launch

@Composable
fun ConnectScreen(app: AppContainer, isConnected: Boolean, onConnected: () -> Unit, onDisconnected: () -> Unit) {
    val settings = app.settings
    var host by remember { mutableStateOf(settings.host) }
    var port by remember { mutableStateOf(settings.port.toString()) }
    var username by remember { mutableStateOf(settings.username) }
    var password by remember { mutableStateOf("") }
    var keep by remember { mutableStateOf(settings.rememberConnection) }
    var connecting by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ScreenHeader("Connect to PS4", "GoldHEN FTP server. The default port is 2121.")

        OutlinedTextField(
            value = host,
            onValueChange = { host = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("PS4 IP address") },
            placeholder = { Text("192.168.1.100") },
            singleLine = true
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = port,
                onValueChange = { port = it.filter(Char::isDigit) },
                modifier = Modifier.weight(0.7f),
                label = { Text("Port") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true
            )
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                modifier = Modifier.weight(1.3f),
                label = { Text("Username (optional)") },
                singleLine = true
            )
        }
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Password (optional)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = keep, onCheckedChange = { keep = it })
            Text("Remember IP, port and username (the password is never saved)")
        }

        Button(
            onClick = {
                connecting = true
                status = null
                statusIsError = false
                scope.launch {
                    val result = app.ftp.connect(
                        FtpCredentials(
                            host = host.trim(),
                            port = port.toIntOrNull() ?: 2121,
                            username = username.ifBlank { null },
                            password = password.ifBlank { null }
                        )
                    )
                    connecting = false
                    when (result) {
                        is FtpConnectionResult.Success -> {
                            settings.rememberConnection = keep
                            if (keep) {
                                settings.host = host.trim()
                                settings.port = port.toIntOrNull() ?: 2121
                                settings.username = username
                            } else {
                                settings.clearConnection()
                            }
                            if (!result.supportsRestart) {
                                status = "Connected, but this FTP server does not support partial reads (REST). Folder browsing works, but large archives cannot be indexed over it."
                                statusIsError = true
                            }
                            onConnected()
                        }
                        is FtpConnectionResult.Failure -> {
                            status = result.message
                            statusIsError = true
                        }
                    }
                }
            },
            enabled = !connecting && host.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (connecting) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Text("  Connecting...")
            } else {
                Text(if (isConnected) "Reconnect" else "Connect")
            }
        }

        if (isConnected) {
            OutlinedButton(
                onClick = {
                    scope.launch {
                        app.ftp.disconnect()
                        onDisconnected()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Disconnect") }
        }

        status?.let { MessageCard(it, isError = statusIsError) }

        Text(
            "This app is read-only. It lists folders and reads parts of archive files; it never uploads, deletes, renames or changes anything on the PS4.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
