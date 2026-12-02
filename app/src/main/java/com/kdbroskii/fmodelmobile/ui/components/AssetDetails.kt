package com.kdbroskii.fmodelmobile.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kdbroskii.fmodelmobile.database.IndexedAssetEntity

/**
 * Everything the index knows about one file. It says plainly that the contents have not been decoded.
 * [onSave] adds a "Save file" button when given; the caller decides how the save happens.
 */
@Composable
fun AssetDetailsDialog(
    asset: IndexedAssetEntity,
    onDismiss: () -> Unit,
    onSave: (() -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text(asset.assetName.ifEmpty { asset.internalPath.substringAfterLast('/') }) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                DetailLine("Path", asset.internalPath)
                DetailLine("Type", asset.assetType ?: "Unknown")
                DetailLine("Extension", asset.extension?.let { ".$it" } ?: "None")
                DetailLine("Size", asset.originalSize?.let { formatBytes(it) } ?: "Not available")
                DetailLine("Compressed size", asset.compressedSize?.let { formatBytes(it) } ?: "Not compressed / not available")
                DetailLine("Container", asset.containerSource.substringAfterLast('/'))
                DetailLine("Status", "Indexed (listed in the archive index). Contents are not decoded.")
                if (asset.requiresEncryptionKey) {
                    DetailLine("Encryption", "This file's data is encrypted; an AES key would be needed to read it.")
                }
                if (onSave != null) {
                    Button(onClick = onSave, modifier = Modifier.padding(top = 8.dp)) { Text("Save file") }
                }
            }
        }
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column(modifier = Modifier.padding(bottom = 8.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
