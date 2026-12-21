@file:OptIn(ExperimentalMaterial3Api::class)

package com.ytgrab.app

import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

private fun optLabel(o: DownloadOptions): String =
    if (o.mode == Mode.VIDEO)
        "Video · " + (if (o.videoHeight == 0) "Best" else "${o.videoHeight}p") + " · ${o.threads} threads"
    else "Audio · m4a · " + (if (o.audioBitrate == "Best") "Best" else "${o.audioBitrate} kbps") + " · ${o.threads} threads"

/** [place] is 1 for the next download in line, 2 for the one after, and so on (only used while waiting). */
private fun statusOf(t: DownloadTask, place: Int): String = when (t.state) {
    TaskState.QUEUED -> if (place <= 1) "Up next" else "In line · #$place"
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
    UndoToast.toast(ctx, if (n == 0) "Nothing to cancel" else "Cancelled $n ${if (n == 1) "download" else "downloads"}")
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

/** One line of the list: a small heading, or one download. */
private sealed class QItem(val key: String) {
    class Head(key: String, val text: String) : QItem(key)
    class Entry(val task: DownloadTask) : QItem(task.id)
}

@Composable
fun QueueScreen(tasks: List<DownloadTask>, listState: LazyListState) {
    val ctx = LocalContext.current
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

    // downloads run one at a time in the order they were added: the running one first, then the line
    val inLine = tasks.filter { DownloadCenter.isActive(it) }.sortedBy { if (it.state == TaskState.RUNNING) 0 else 1 }
    val waitingIds = tasks.filter { it.state == TaskState.QUEUED }.map { it.id }
    val finished = tasks.filterNot { DownloadCenter.isActive(it) }.reversed()
    val rows = buildList<QItem> {
        if (inLine.isNotEmpty()) {
            add(QItem.Head("h-line", "One at a time, in order · ${inLine.size}"))
            inLine.forEach { add(QItem.Entry(it)) }
        }
        if (finished.isNotEmpty()) {
            add(QItem.Head("h-done", "Finished and stopped · ${finished.size}"))
            finished.forEach { add(QItem.Entry(it)) }
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            "Downloads",
            if (tasks.isEmpty()) "Nothing yet"
            else "$active in line" + (if (paused > 0) " · $paused paused" else "") + " · $done finished",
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
                    onAll = { toastCleared(ctx, DownloadCenter.clear("all"), "all", "download") { DownloadCenter.undoClear() } },
                    onFinished = { toastCleared(ctx, DownloadCenter.clear("finished"), "finished", "download") { DownloadCenter.undoClear() } },
                    onUnfinished = { toastCleared(ctx, DownloadCenter.clear("unfinished"), "unfinished", "download") { DownloadCenter.undoClear() } },
                )
            }
        }

        if (tasks.isEmpty()) {
            EmptyState("📥", "Your queue is empty", "Tap a result on the Search tab, choose a quality, and it will show up here.")
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.thumbFor(listState),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(rows, key = { it.key }) { q ->
                when (q) {
                    is QItem.Head -> GroupLabel(q.text, Modifier.animateItem())
                    is QItem.Entry -> TaskCard(q.task, waitingIds.indexOf(q.task.id) + 1, Modifier.animateItem())
                }
            }
        }
    }
}

@Composable
private fun TaskCard(t: DownloadTask, place: Int, modifier: Modifier) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val shown by animateFloatAsState(t.progress.coerceIn(0f, 1f), tween(350), label = "progress")

    AppCard(modifier = modifier.fillMaxWidth(), onClick = { openInPlayer(ctx, t) }) {
        Column(
            Modifier.padding(start = 14.dp, end = 6.dp, top = 14.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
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
                        modifier = Modifier.width(96.dp).height(54.dp).clip(RoundedCornerShape(14.dp)),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        t.item.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        optLabel(t.options), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    )
                }
            }

            if (t.state == TaskState.RUNNING || t.state == TaskState.PAUSED) {
                LinearProgressIndicator(
                    progress = { shown },
                    modifier = Modifier.fillMaxWidth().padding(end = 8.dp).height(8.dp).clip(RoundedCornerShape(4.dp)),
                )
            }

            Text(
                statusOf(t, place),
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
                                    UndoToast.toast(ctx, "Error report copied", ToastKind.SUCCESS)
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
                        val gone = DownloadCenter.remove(t.id)
                        UndoToast.show("Removed", ToastKind.SUCCESS) { gone?.let { DownloadCenter.restore(it.first, it.second) } }
                    }) {
                        Icon(Icons.Default.Close, "Remove")
                    }
                }
            }
        }
    }
}
