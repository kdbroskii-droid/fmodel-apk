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
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kdbroskii.fmodelmobile.AppContainer
import com.kdbroskii.fmodelmobile.parser.AesKeys
import com.kdbroskii.fmodelmobile.ui.components.MessageCard
import com.kdbroskii.fmodelmobile.ui.components.ScreenHeader
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(app: AppContainer, onDataCleared: () -> Unit) {
    val scope = rememberCoroutineScope()
    var batch by remember { mutableIntStateOf(app.settings.batchSize) }
    var aesKey by remember { mutableStateOf(app.settings.aesKeyHex) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenHeader("Settings", "Everything here stays on this device.")

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Containers indexed at once", style = MaterialTheme.typography.titleSmall)
                Text(
                    "1 keeps the phone most responsive. Higher values finish sooner but use more memory and battery.",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (n in 1..4) {
                        if (n == batch) {
                            FilledTonalButton(onClick = {}) { Text("$n") }
                        } else {
                            OutlinedButton(onClick = {
                                batch = n
                                app.settings.batchSize = n
                                app.scheduler.setBatchSize(n)
                            }) { Text("$n") }
                        }
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("AES key (optional)", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Only needed for games whose archive indexes are encrypted. Paste the 64-character hex key or a base64 32-byte key. " +
                        "It is stored on this device only and never sent anywhere.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = aesKey,
                    onValueChange = { aesKey = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("AES key") },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val parsed = AesKeys.parse(aesKey)
                        if (aesKey.isNotBlank() && parsed == null) {
                            message = "That is not a valid key. Use 64 hex characters or a base64 32-byte key."
                            messageIsError = true
                        } else {
                            app.settings.aesKeyHex = aesKey
                            message = if (aesKey.isBlank()) "AES key removed." else "AES key saved. Retry any encrypted containers."
                            messageIsError = false
                        }
                    }) { Text("Save key") }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Saved data", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Clears the saved game list and every indexed file. Your PS4 files are not touched.",
                    style = MaterialTheme.typography.bodySmall
                )
                if (!confirmClear) {
                    OutlinedButton(onClick = { confirmClear = true }) { Text("Clear saved data") }
                } else {
                    Text("Are you sure?", color = MaterialTheme.colorScheme.error)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            scope.launch {
                                app.scheduler.reset()
                                app.database.clearAll()
                                confirmClear = false
                                message = "Saved data cleared."
                                messageIsError = false
                                onDataCleared()
                            }
                        }) { Text("Yes, clear") }
                        OutlinedButton(onClick = { confirmClear = false }) { Text("Cancel") }
                    }
                }
            }
        }

        message?.let { MessageCard(it, isError = messageIsError) }
    }
}
