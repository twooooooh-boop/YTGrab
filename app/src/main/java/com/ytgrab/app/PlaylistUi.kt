@file:OptIn(ExperimentalMaterial3Api::class)

package com.ytgrab.app

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// ---------------------------------------------------------------- shared choices

private val VIDEO_QUALITIES = listOf(0, 2160, 1440, 1080, 720, 480, 360, 240, 144)
private val AUDIO_QUALITIES = listOf("Best", "256", "192", "128", "96", "48")

private fun videoQ(h: Int) = if (h == 0) "Best quality" else "${h}p"
private fun audioQ(b: String) = if (b == "Best") "Best quality" else "$b kbps"

/** "3 h 12 min" for a total number of seconds (empty when unknown). */
private fun fmtTotal(sec: Long): String {
    if (sec <= 0) return ""
    val h = sec / 3600
    val m = sec % 3600 / 60
    return when {
        h > 0 -> "$h h $m min"
        m > 0 -> "$m min"
        else -> "$sec s"
    }
}

private fun plural(n: Int, one: String, many: String) = if (n == 1) one else many

// ---------------------------------------------------------------- header (name, count, select all / none)

/** Top card of a playlist: its name, how many videos it has, loading progress and the select buttons. */
@Composable
fun PlaylistHeader() {
    val pl = SearchState.playlist ?: return
    val loaded = SearchState.results.size
    val loading = SearchState.loadingAll
    val total = if (pl.count > 0) pl.count else loaded.toLong()
    val countText = when {
        loading -> "$total videos"
        pl.count > 0 && pl.count != loaded.toLong() -> "$loaded of ${pl.count} videos available"
        else -> "$loaded ${plural(loaded, "video", "videos")}"
    }
    val length = if (loading) "" else fmtTotal(SearchState.results.sumOf { it.durationSec })

    AppCard(
        Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(28.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("PLAYLIST", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(
                pl.name.ifBlank { "Playlist" }, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                listOf(countText, length).filter { it.isNotBlank() }.joinToString("  ·  "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            if (loading) {
                LinearProgressIndicator(
                    progress = { if (total > 0) (loaded.toFloat() / total).coerceIn(0f, 1f) else 0f },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                )
                Text("Loading $loaded of $total…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${SearchState.picked.size} of $loaded selected",
                    Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                TextButton(onClick = { SearchState.pickAll() }) { Text("Select all") }
                TextButton(onClick = { SearchState.pickNone() }) { Text("None") }
            }
        }
    }
}

// ---------------------------------------------------------------- the small "Download (x)" box

/** Small box above the bottom bar: "Download 12 audio tracks". Tapping it opens the sheet where type and quality are chosen. */
@Composable
fun PlaylistBar(onOpen: () -> Unit) {
    val n = SearchState.picked.size
    if (n == 0) return
    val video = SearchState.plMode == Mode.VIDEO
    val what = if (video) plural(n, "video", "videos") else plural(n, "audio track", "audio tracks")
    val quality = if (video) videoQ(SearchState.plHeight) else audioQ(SearchState.plAudio)

    Surface(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) { Text(if (video) "🎬" else "🎵") }
            Column(Modifier.weight(1f)) {
                Text("Download $n $what", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "$quality  ·  tap to change",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text("▲", color = MaterialTheme.colorScheme.primary)
        }
    }
}

// ---------------------------------------------------------------- the sheet: video or audio, which quality

/** Bottom sheet: choose Video or Audio and a quality for all ticked videos, then add them to the queue. */
@Composable
fun PlaylistSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val n = SearchState.picked.size
    val video = SearchState.plMode == Mode.VIDEO
    var confirmBig by remember { mutableStateOf(false) }
    val length = fmtTotal(SearchState.pickedItems().sumOf { it.durationSec })

    val go = {
        val added = SearchState.downloadPicked(ctx)
        Toast.makeText(ctx, "Added $added to queue", Toast.LENGTH_SHORT).show()
        if (Prefs.openQueueAfterAdd) Nav.tab = 1
        onDismiss()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column {
                Text("Download $n ${plural(n, "video", "videos")}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (length.isNotBlank()) {
                    Text("About $length of content", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Text("Download as", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = video, onClick = { SearchState.plMode = Mode.VIDEO },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                ) { Text("🎬  Video") }
                SegmentedButton(
                    selected = !video, onClick = { SearchState.plMode = Mode.AUDIO },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                ) { Text("🎵  Audio") }
            }

            Text(if (video) "Video quality" else "Audio quality", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                Column(Modifier.padding(vertical = 4.dp)) {
                    if (video) {
                        VIDEO_QUALITIES.forEach { h ->
                            QualityRow(videoQ(h), if (h == 0) "Highest each video offers" else null, SearchState.plHeight == h) { SearchState.plHeight = h }
                        }
                    } else {
                        AUDIO_QUALITIES.forEach { b ->
                            QualityRow(audioQ(b), if (b == "Best") "Highest each video offers · m4a" else "m4a", SearchState.plAudio == b) { SearchState.plAudio = b }
                        }
                    }
                }
            }
            Text(
                if (Prefs.fallbackBest) "If a video does not have this quality, its best quality is used."
                else "If a video does not have this quality, the closest lower one is used.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(
                "Downloads run one at a time, in playlist order.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = { if (n >= 50) confirmBig = true else go() },
                enabled = n > 0,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("⬇  Add $n to queue") }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        }
    }

    if (confirmBig) {
        ConfirmDialog(
            title = "Add $n downloads?",
            text = "This puts $n items in the queue. You can pause them, or cancel them all, from the Downloads tab.",
            confirmLabel = "Add $n",
            dismissLabel = "Back",
            danger = false,
            onConfirm = { go() },
            onDismiss = { confirmBig = false },
        )
    }
}

@Composable
private fun QualityRow(title: String, sub: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(8.dp))
        Column(Modifier.padding(vertical = 6.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
