@file:OptIn(ExperimentalMaterial3Api::class)

package com.ytgrab.app

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

private fun optLabel(o: DownloadOptions): String =
    if (o.mode == Mode.VIDEO)
        "Video · " + (if (o.videoHeight == 0) "Best" else "${o.videoHeight}p") + " · ${o.threads} threads"
    else "Audio · m4a · " + (if (o.audioBitrate == "Best") "Best" else "${o.audioBitrate} kbps") + " · ${o.threads} threads"

private fun statusOf(t: DownloadTask): String = when (t.state) {
    TaskState.QUEUED -> "Queued"
    TaskState.PAUSED -> "⏸  Paused" + if (t.progress > 0f) " · ${(t.progress * 100).toInt()}%" else ""
    TaskState.RUNNING ->
        if (t.message.isNotEmpty()) t.message
        else {
            val size = if (t.totalBytes > 1) "${fmtSize(t.doneBytes)} / ${fmtSize(t.totalBytes)} · " else ""
            size + "${(t.progress * 100).toInt()}%" + if (t.etaSec > 0) " · ${fmtEta(t.etaSec)} left" else ""
        }
    TaskState.DONE -> "✓  " + t.message
    TaskState.FAILED -> "Failed: ${t.message}"
    TaskState.CANCELLED -> "Cancelled"
}

private fun toastCancelled(ctx: android.content.Context, n: Int) {
    Toast.makeText(ctx, if (n == 0) "Nothing to cancel" else "Cancelled $n ${if (n == 1) "download" else "downloads"}", Toast.LENGTH_SHORT).show()
}

/** Same player for everything: a saved file plays from the phone, anything else streams. */
private fun openInPlayer(ctx: android.content.Context, t: DownloadTask) {
    val audio = t.options.mode == Mode.AUDIO
    if (t.state == TaskState.DONE && t.fileUri.isNotBlank()) {
        Playback.openLocal(ctx, t.item.title, t.item.thumb, t.fileUri, audio)
    } else {
        Playback.open(ctx, t.item, if (audio) Mode.AUDIO else Mode.VIDEO)
    }
}

@Composable
fun QueueScreen(tasks: List<DownloadTask>) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val active = tasks.count { it.state == TaskState.QUEUED || it.state == TaskState.RUNNING }
    val paused = tasks.count { it.state == TaskState.PAUSED }
    val done = tasks.count { it.state == TaskState.DONE }
    var confirmCancelAll by remember { mutableStateOf(false) }

    if (confirmCancelAll) {
        val n = active + paused
        ConfirmDialog(
            title = "Cancel all downloads?",
            text = "This stops $n ${if (n == 1) "download" else "downloads"} that are waiting, running or paused. Finished files stay on your phone. You can retry any of them later.",
            confirmLabel = "Cancel all",
            dismissLabel = "Keep",
            onConfirm = { toastCancelled(ctx, DownloadCenter.cancelAll()) },
            onDismiss = { confirmCancelAll = false },
        )
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            "Downloads",
            if (tasks.isEmpty()) "Nothing yet"
            else "$active active" + (if (paused > 0) " · $paused paused" else "") + " · $done finished",
        ) {
            if (active + paused > 0) {
                TextButton(onClick = { confirmCancelAll = true }) {
                    Text("Cancel all", color = MaterialTheme.colorScheme.error)
                }
            }
            if (tasks.any { !DownloadCenter.isActive(it) }) {
                ClearMenu(
                    what = "downloads",
                    note = "Files already saved on your phone are not deleted.",
                    onAll = { toastCleared(ctx, DownloadCenter.clear("all"), "all", "download") },
                    onFinished = { toastCleared(ctx, DownloadCenter.clear("finished"), "finished", "download") },
                    onUnfinished = { toastCleared(ctx, DownloadCenter.clear("unfinished"), "unfinished", "download") },
                )
            }
        }

        if (tasks.isEmpty()) {
            EmptyState("📥", "Your queue is empty", "Tap a result on the Search tab, choose a quality, and it will show up here.")
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(tasks.reversed(), key = { it.id }) { t ->
                Card(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).clickable { openInPlayer(ctx, t) },
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 14.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            Modifier.padding(end = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (Prefs.showThumbs) {
                                AsyncImage(
                                    model = t.item.thumb,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.width(88.dp).height(50.dp).clip(RoundedCornerShape(10.dp)),
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    t.item.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    optLabel(t.options), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                                )
                            }
                        }

                        if (DownloadCenter.isActive(t)) {
                            LinearProgressIndicator(
                                progress = { t.progress },
                                modifier = Modifier.fillMaxWidth().padding(end = 8.dp).height(6.dp).clip(RoundedCornerShape(3.dp)),
                            )
                        }

                        Text(
                            statusOf(t),
                            Modifier.padding(end = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = when (t.state) {
                                TaskState.FAILED -> MaterialTheme.colorScheme.error
                                TaskState.DONE -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )

                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            when (t.state) {
                                TaskState.QUEUED, TaskState.RUNNING -> {
                                    FilledTonalButton(onClick = { DownloadCenter.pause(t.id) }, modifier = Modifier.weight(1f)) {
                                        Text("⏸  Pause", maxLines = 1, softWrap = false)
                                    }
                                    OutlinedButton(onClick = { DownloadCenter.cancel(t.id) }, modifier = Modifier.weight(1f)) {
                                        Text("Cancel", maxLines = 1, softWrap = false)
                                    }
                                }
                                TaskState.PAUSED -> {
                                    Button(onClick = { DownloadCenter.resume(ctx, t.id) }, modifier = Modifier.weight(1f)) {
                                        Text("▶  Resume", maxLines = 1, softWrap = false)
                                    }
                                    OutlinedButton(onClick = { DownloadCenter.cancel(t.id) }, modifier = Modifier.weight(1f)) {
                                        Text("Cancel", maxLines = 1, softWrap = false)
                                    }
                                }
                                TaskState.FAILED, TaskState.CANCELLED -> {
                                    Button(onClick = { DownloadCenter.retry(ctx, t.id) }, modifier = Modifier.weight(1f)) {
                                        Text("Retry", maxLines = 1, softWrap = false)
                                    }
                                    if (t.state == TaskState.FAILED && t.details.isNotBlank()) {
                                        OutlinedButton(
                                            onClick = {
                                                clip.setText(AnnotatedString(t.details + "\nResult: " + t.message))
                                                Toast.makeText(ctx, "Error report copied", Toast.LENGTH_SHORT).show()
                                            },
                                            modifier = Modifier.weight(1f),
                                        ) { Text("Copy error", maxLines = 1, softWrap = false) }
                                    }
                                }
                                TaskState.DONE -> {
                                    Button(
                                        onClick = {
                                            Playback.openLocal(
                                                ctx, t.item.title, t.item.thumb, t.fileUri,
                                                audio = t.options.mode == Mode.AUDIO,
                                            )
                                        },
                                        enabled = t.fileUri.isNotBlank(),
                                        modifier = Modifier.weight(1f),
                                    ) { Text("▶  Play", maxLines = 1, softWrap = false) }
                                }
                            }
                            if (!DownloadCenter.isActive(t)) {
                                IconButton(onClick = {
                                    DownloadCenter.remove(t.id)
                                    Toast.makeText(ctx, "Removed", Toast.LENGTH_SHORT).show()
                                }) {
                                    Icon(Icons.Default.Close, "Remove")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
