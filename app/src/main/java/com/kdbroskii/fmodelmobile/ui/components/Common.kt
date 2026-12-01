package com.kdbroskii.fmodelmobile.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.kdbroskii.fmodelmobile.data.ContainerLoadState
import java.util.Locale

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

fun stateLabel(state: ContainerLoadState): String = when (state) {
    ContainerLoadState.WAITING -> "Waiting"
    ContainerLoadState.QUEUED -> "Queued"
    ContainerLoadState.PRIORITY_QUEUED -> "Priority queued"
    ContainerLoadState.LOADING -> "Loading"
    ContainerLoadState.INDEXING -> "Indexing"
    ContainerLoadState.PARSING -> "Parsing"
    ContainerLoadState.COMPLETE -> "Complete"
    ContainerLoadState.FAILED -> "Failed"
    ContainerLoadState.ENCRYPTED -> "Encrypted"
    ContainerLoadState.CANCELLED -> "Cancelled"
}

@Composable
fun stateColor(state: ContainerLoadState): Color = when (state) {
    ContainerLoadState.COMPLETE -> Color(0xFF4CAF7A)
    ContainerLoadState.FAILED -> MaterialTheme.colorScheme.error
    ContainerLoadState.ENCRYPTED -> Color(0xFFE0A030)
    ContainerLoadState.LOADING,
    ContainerLoadState.INDEXING,
    ContainerLoadState.PARSING -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
fun ScreenHeader(title: String, subtitle: String? = null) {
    Column(modifier = Modifier.padding(bottom = 8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun MessageCard(text: String, isError: Boolean = false) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isError) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Text(
            text,
            modifier = Modifier.padding(14.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = if (isError) MaterialTheme.colorScheme.onErrorContainer
            else MaterialTheme.colorScheme.onSecondaryContainer
        )
    }
}
