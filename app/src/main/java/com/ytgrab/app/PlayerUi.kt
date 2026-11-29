@file:OptIn(ExperimentalMaterial3Api::class, UnstableApi::class)

package com.ytgrab.app

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** Rotates to landscape and hides the system bars while the player is fullscreen. */
@Composable
private fun FullscreenEffect(fullscreen: Boolean) {
    val view = LocalView.current
    val activity = LocalContext.current as? Activity
    DisposableEffect(fullscreen) {
        if (activity != null) {
            val c = WindowCompat.getInsetsController(activity.window, view)
            if (fullscreen) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                c.hide(WindowInsetsCompat.Type.systemBars())
                c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                c.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (activity != null) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                WindowCompat.getInsetsController(activity.window, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}

@Composable
private fun CtlButton(label: String, size: Dp, fontSize: Int = 22, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(Color(0x55000000)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Color.White, fontSize = fontSize.sp) }
}

@Composable
private fun AudioArt(item: PlayItem) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AsyncImage(
            model = item.thumb,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxHeight(0.78f).aspectRatio(1f).clip(RoundedCornerShape(18.dp)),
        )
    }
}

/** The black picture area with YouTube-style gestures and controls on top. */
@Composable
private fun VideoArea(item: PlayItem, modifier: Modifier) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var controls by remember { mutableStateOf(true) }
    var touch by remember { mutableIntStateOf(0) }
    var flash by remember { mutableStateOf<String?>(null) }
    var drag by remember { mutableStateOf<Float?>(null) }
    var speedOpen by remember { mutableStateOf(false) }
    var qualityOpen by remember { mutableStateOf(false) }

    LaunchedEffect(controls, Playback.isPlaying, touch) {
        if (controls && Playback.isPlaying && !speedOpen && !qualityOpen) {
            delay(3500)
            controls = false
        }
    }
    LaunchedEffect(flash) {
        if (flash != null) {
            delay(600)
            flash = null
        }
    }

    Box(
        modifier
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { controls = !controls; touch++ },
                    onDoubleTap = { o ->
                        if (o.x < size.width / 2f) {
                            Playback.seekBy(-10_000)
                            flash = "⏪  10 s"
                        } else {
                            Playback.seekBy(10_000)
                            flash = "10 s  ⏩"
                        }
                        touch++
                    },
                )
            },
    ) {
        if (Playback.mode == Mode.VIDEO) {
            AndroidView(
                factory = { c ->
                    PlayerView(c).apply {
                        useController = false
                        player = Playback.exo(c)
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        keepScreenOn = true
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            AudioArt(item)
        }

        flash?.let {
            Text(
                it, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(24.dp))
                    .background(Color(0x99000000)).padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }

        AnimatedVisibility(
            visible = controls || Playback.error != null,
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize().background(Color(0x66000000))) {
                // top: minimize, speed, quality
                Row(
                    Modifier.align(Alignment.TopStart).fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { if (Playback.fullscreen) Playback.fullscreen = false else Playback.expanded = false }) {
                        Text("⌄", color = Color.White, fontSize = 26.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    Box {
                        TextButton(onClick = { speedOpen = true; touch++ }) {
                            Text(if (Playback.speed == 1f) "1x" else "${Playback.speed}x", color = Color.White)
                        }
                        DropdownMenu(expanded = speedOpen, onDismissRequest = { speedOpen = false }) {
                            listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                                DropdownMenuItem(
                                    text = { Text(if (s == Playback.speed) "✓  ${s}x" else "${s}x") },
                                    onClick = { Playback.changeSpeed(s); speedOpen = false },
                                )
                            }
                        }
                    }
                    if (Playback.mode == Mode.VIDEO && item.pageUrl != null) {
                        Box {
                            TextButton(onClick = { qualityOpen = true; touch++ }) {
                                Text(if (Playback.height == 0) "Auto" else "${Playback.height}p", color = Color.White)
                            }
                            DropdownMenu(expanded = qualityOpen, onDismissRequest = { qualityOpen = false }) {
                                val list = Playback.opts?.video.orEmpty()
                                if (list.isEmpty()) {
                                    DropdownMenuItem(text = { Text("Loading…") }, onClick = { qualityOpen = false })
                                }
                                list.forEach { v ->
                                    DropdownMenuItem(
                                        text = { Text((if (v.height == Playback.height) "✓  " else "") + "${v.height}p" + (if (v.webm) " · WebM" else "")) },
                                        onClick = { Playback.setHeight(ctx, v.height); qualityOpen = false },
                                    )
                                }
                            }
                        }
                    }
                }

                // centre: back 10, play / pause (or spinner), forward 10
                Row(
                    Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CtlButton("⏪", 46.dp) { Playback.seekBy(-10_000); touch++ }
                    if (Playback.loading || Playback.buffering) {
                        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Color.White)
                        }
                    } else {
                        CtlButton(if (Playback.isPlaying) "⏸" else "▶", 64.dp, 28) { Playback.togglePlay(); touch++ }
                    }
                    CtlButton("⏩", 46.dp) { Playback.seekBy(10_000); touch++ }
                }

                // bottom: time, seek bar, fullscreen
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val frac = drag ?: if (Playback.durationMs > 0) Playback.positionMs.toFloat() / Playback.durationMs else 0f
                    Text(clock((frac * Playback.durationMs).toLong()), color = Color.White, fontSize = 12.sp)
                    Slider(
                        value = frac.coerceIn(0f, 1f),
                        onValueChange = { drag = it; touch++ },
                        onValueChangeFinished = {
                            drag?.let { Playback.seekTo((it * Playback.durationMs).toLong()) }
                            drag = null
                        },
                        modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                    )
                    Text(clock(Playback.durationMs), color = Color.White, fontSize = 12.sp)
                    TextButton(onClick = { Playback.fullscreen = !Playback.fullscreen; touch++ }) {
                        Text(if (Playback.fullscreen) "⤡" else "⛶", color = Color.White, fontSize = 20.sp)
                    }
                }
            }
        }

        // something went wrong: say it and offer a retry
        Playback.error?.let { msg ->
            Column(
                Modifier.align(Alignment.Center).padding(24.dp).clip(RoundedCornerShape(18.dp))
                    .background(Color(0xCC000000)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Couldn't play this", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text(msg, color = Color(0xFFDDDDDD), fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { Playback.retry(ctx) }) { Text("Retry") }
                    OutlinedButton(onClick = {
                        clip.setText(AnnotatedString("YTGrab $APP_VERSION player error\n${item.pageUrl}\n$msg"))
                        Toast.makeText(ctx, "Error copied", Toast.LENGTH_SHORT).show()
                    }) { Text("Copy error", color = Color.White) }
                }
            }
        }
    }
}

@Composable
private fun ModeChip(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    if (selected) Button(onClick = onClick, modifier = modifier) { Text(label) }
    else OutlinedButton(onClick = onClick, modifier = modifier) { Text(label) }
}

/** Title, channel, Video/Audio switch, Download and Share under the picture. */
@Composable
private fun PlayerInfo(item: PlayItem) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val o = Playback.opts
    val bytes = o?.let {
        if (Playback.mode == Mode.VIDEO) pickVideo(it, Playback.height, fallbackBest = false)?.bytes
        else pickAudio(it, "Best")?.bytes
    } ?: 0L

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(item.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(
            listOf(item.channel, fmtDur(item.durationSec)).filter { it.isNotBlank() }.joinToString(" • "),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeChip("🎬  Video", Playback.mode == Mode.VIDEO, Modifier.weight(1f)) { Playback.setMode(ctx, Mode.VIDEO) }
            ModeChip("🎵  Audio", Playback.mode == Mode.AUDIO, Modifier.weight(1f)) { Playback.setMode(ctx, Mode.AUDIO) }
        }

        val page = item.pageUrl
        if (page != null) {
            Button(
                onClick = {
                    val s = SearchItem(page, item.title, item.channel, item.durationSec, page, item.thumb)
                    DownloadCenter.enqueue(
                        ctx, listOf(s),
                        Prefs.options().copy(mode = Playback.mode, videoHeight = Playback.height, audioBitrate = "Best"),
                    )
                    Toast.makeText(ctx, "Added to queue", Toast.LENGTH_SHORT).show()
                    if (Prefs.openQueueAfterAdd) {
                        Playback.expanded = false
                        Nav.tab = 1
                    }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(
                    "⬇  Download " + (if (Playback.mode == Mode.VIDEO) "video" else "audio") +
                        (if (Playback.mode == Mode.VIDEO && Playback.height > 0) " ${Playback.height}p" else "") +
                        (if (bytes > 0) "  ·  ${fmtSize(bytes)}" else "")
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "${item.title}\n$page")
                        }
                        ctx.startActivity(Intent.createChooser(send, "Share"))
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Share", maxLines = 1) }
                FilledTonalButton(
                    onClick = {
                        clip.setText(AnnotatedString(page))
                        Toast.makeText(ctx, "Link copied", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Copy link", maxLines = 1) }
            }
        } else {
            Text(
                "Playing from your phone",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The full player: picture on top, details below. Fullscreen shows only the picture. */
@Composable
fun FullPlayer() {
    val item = Playback.current ?: return
    FullscreenEffect(Playback.fullscreen)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (Playback.fullscreen) {
            VideoArea(item, Modifier.fillMaxSize())
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding()) {
                    VideoArea(item, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                }
                PlayerInfo(item)
            }
        }
    }
}

/** Small bar above the tabs while a video or song is open but minimized. */
@Composable
fun MiniPlayer() {
    val item = Playback.current ?: return
    if (Playback.expanded) return
    Surface(
        Modifier.fillMaxWidth().clickable { Playback.expanded = true },
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
    ) {
        Column {
            val frac = if (Playback.durationMs > 0) Playback.positionMs.toFloat() / Playback.durationMs else 0f
            LinearProgressIndicator(progress = { frac.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(2.dp))
            Row(
                Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = item.thumb,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.width(64.dp).height(36.dp).clip(RoundedCornerShape(8.dp)),
                )
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    Text(
                        item.channel.ifBlank { if (Playback.mode == Mode.AUDIO) "Audio" else "Video" },
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { Playback.togglePlay() }) {
                    Text(if (Playback.isPlaying) "⏸" else "▶", fontSize = 20.sp)
                }
                IconButton(onClick = { Playback.close() }) { Icon(Icons.Default.Close, "Close player") }
            }
        }
    }
}
