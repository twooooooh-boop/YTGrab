package com.ytgrab.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** What a restore would do, shown before anything changes. Merge is the safe default. */
@Composable
fun RestoreDialog(p: Backup.Parsed, onConfirm: (replace: Boolean) -> Unit, onDismiss: () -> Unit) {
    var replace by remember { mutableStateOf(false) }
    val keys = remember(p) { p.history.map { it.key }.toSet() }
    val lost = if (replace) WatchHistory.items.count { it.key !in keys } else 0
    val n = if (replace) p.history.size else p.historyNew
    val label = when {
        p.hasSettings && n > 0 -> "Restore settings and $n history ${if (n == 1) "item" else "items"}"
        p.hasSettings -> "Restore settings"
        n > 0 -> "Restore $n history ${if (n == 1) "item" else "items"}"
        else -> "Restore"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Restore from backup") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Backup made ${p.exported}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (p.hasSettings) Text("+ Settings are restored")
                Text("+ ${p.historyNew} watch history ${if (p.historyNew == 1) "item" else "items"} " + if (replace) "in the file" else "added")
                if (!replace && p.historyDup > 0) Text("= ${p.historyDup} already here, skipped")
                ModeRow("Merge (recommended)", "Keeps what you have and adds what is missing.", !replace, false) { replace = false }
                ModeRow("Replace everything", "Your history becomes exactly what is in the file.", replace, true) { replace = true }
                if (replace && lost > 0) {
                    Text(
                        "! $lost history ${if (lost == 1) "item" else "items"} not in the file will be removed.",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text("You can undo this right after.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        confirmButton = {
            TextButton(onClick = { onConfirm(replace) }) {
                Text(label, color = if (replace) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
    )
}

@Composable
private fun ModeRow(title: String, sub: String, selected: Boolean, danger: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(end = 10.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
