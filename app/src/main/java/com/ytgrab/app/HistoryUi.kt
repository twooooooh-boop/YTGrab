@file:OptIn(ExperimentalMaterial3Api::class)

package com.ytgrab.app

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

/** Clear button that drops down: All / Finished / Unfinished. Used by Downloads and Watch history. */
@Composable
fun ClearMenu(
    what: String,
    note: String,
    onAll: () -> Unit,
    onFinished: () -> Unit,
    onUnfinished: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<String?>(null) }   // which kind is waiting for a yes
    pending?.let { kind ->
        ConfirmDialog(
            title = if (kind == "all") "Clear all $what?" else "Clear $kind $what?",
            text = "This removes ${if (kind == "all") "everything" else "all $kind ones"} from the list. $note".trim(),
            confirmLabel = "Clear",
            onConfirm = { when (kind) { "all" -> onAll(); "finished" -> onFinished(); else -> onUnfinished() } },
            onDismiss = { pending = null },
        )
    }
    Box {
        TextButton(onClick = { open = true }) { Text("Clear  ▾") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("All") }, onClick = { open = false; pending = "all" })
            DropdownMenuItem(text = { Text("Finished") }, onClick = { open = false; pending = "finished" })
            DropdownMenuItem(text = { Text("Unfinished") }, onClick = { open = false; pending = "unfinished" })
        }
    }
}

fun toastCleared(ctx: android.content.Context, n: Int, kind: String, what: String, onUndo: (() -> Unit)? = null) {
    val msg = if (n == 0) "Nothing to clear"
    else "Cleared $n " + (if (kind == "all") "" else "$kind ") + what + (if (n == 1) "" else "s")
    if (n == 0) UndoToast.toast(ctx, msg, ToastKind.INFO) else UndoToast.show(msg, ToastKind.SUCCESS, onUndo)
}

/** Small clock for the History tab (the icon pack in this project has no clock). */
@Composable
fun ClockIcon(dp: Dp = 24.dp) {
    val tint = LocalContentColor.current
    Canvas(Modifier.size(dp)) {
        val w = this.size.width
        val sw = w * 0.09f
        drawCircle(tint, radius = w * 0.38f, center = Offset(w / 2f, w / 2f), style = Stroke(width = sw, join = StrokeJoin.Round))
        drawLine(tint, Offset(w / 2f, w / 2f), Offset(w / 2f, w * 0.28f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w / 2f, w / 2f), Offset(w * 0.66f, w * 0.58f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

private fun clockText(ms: Long): String = fmtDur((ms / 1000).coerceAtLeast(0)).ifBlank { "0:00" }

@Composable
fun WatchHistoryScreen(listState: LazyListState) {
    val ctx = LocalContext.current
    val list = WatchHistory.items
    val finished = list.count { it.done }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            "Watch history",
            if (list.isEmpty()) "Nothing yet" else "${list.size} watched · $finished finished",
        ) {
            if (list.isNotEmpty()) {
                ClearMenu(
                    what = "watch history",
                    note = "Nothing is deleted from your phone.",
                    onAll = { toastCleared(ctx, WatchHistory.clear("all"), "all", "item") { WatchHistory.undoClear() } },
                    onFinished = { toastCleared(ctx, WatchHistory.clear("finished"), "finished", "item") { WatchHistory.undoClear() } },
                    onUnfinished = { toastCleared(ctx, WatchHistory.clear("unfinished"), "unfinished", "item") { WatchHistory.undoClear() } },
                )
            }
        }

        if (list.isEmpty()) {
            EmptyState("🕘", "No watch history yet", "Videos and songs you play in YTGrab will show up here.")
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.thumbFor(listState),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(list, key = { it.key }) { e ->
                AppCard(
                    modifier = Modifier.fillMaxWidth().animateItem(),
                    onClick = {
                        // unfinished: carry on where it stopped. finished (or barely started): from the start
                        val resume = if (e.done || e.posMs < 3000L || (e.durMs > 0 && e.posMs >= e.durMs - 5000L)) 0L else e.posMs
                        if (e.pageUrl != null) {
                            val s = SearchItem(e.pageUrl, e.title, e.channel, e.durationSec, e.pageUrl, e.thumb)
                            Playback.open(ctx, s, if (e.audio) Mode.AUDIO else Mode.VIDEO, resumeMs = resume)
                        } else if (e.localUri != null) {
                            Playback.openLocal(ctx, e.title, e.thumb, e.localUri, e.audio, resume)
                        }
                    },
                ) {
                    Row(
                        Modifier.padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (Prefs.showThumbs) {
                            AsyncImage(
                                model = e.thumb,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.width(96.dp).height(54.dp).clip(RoundedCornerShape(14.dp)),
                            )
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                e.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            val status = if (e.done) "✓ Finished" else "Unfinished · " + clockText(e.posMs)
                            Text(
                                listOf(e.channel.ifBlank { if (e.audio) "Audio" else "Video" }, status).joinToString(" • "),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (e.done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            if (e.durMs > 0) {
                                LinearProgressIndicator(
                                    progress = { if (e.done) 1f else (e.posMs.toFloat() / e.durMs).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                )
                            }
                        }
                        IconButton(onClick = {
                            val gone = WatchHistory.remove(e.key)
                            UndoToast.show("Removed from history", ToastKind.SUCCESS) { gone?.let { WatchHistory.restore(it) } }
                        }) { Icon(Icons.Default.Close, "Remove") }
                    }
                }
            }
        }
    }
}
