@file:OptIn(ExperimentalMaterial3Api::class, UnstableApi::class)

package com.ytgrab.app

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.layout
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.filled.KeyboardArrowDown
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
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
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/**
 * Fullscreen like YouTube: upright videos stay portrait and fill the screen,
 * wide videos turn the phone to landscape. System bars are hidden in both.
 */
@Composable
private fun FullscreenEffect(fullscreen: Boolean, portrait: Boolean) {
    val view = LocalView.current
    val activity = LocalContext.current as? Activity
    DisposableEffect(fullscreen, portrait) {
        if (activity != null) {
            val c = WindowCompat.getInsetsController(activity.window, view)
            if (fullscreen) {
                activity.requestedOrientation =
                    if (portrait) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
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

// ---------------------------------------------------------------- drawn icons (crisp at any size)

@Composable
fun PlayPauseIcon(playing: Boolean, dp: Dp, tint: Color = Color.White) {
    Canvas(Modifier.size(dp)) {
        val w = this.size.width
        val h = this.size.height
        if (playing) {
            val barW = w * 0.2f
            val gap = w * 0.17f
            val barH = h * 0.6f
            val left = (w - (2 * barW + gap)) / 2f
            val top = (h - barH) / 2f
            drawRoundRect(tint, Offset(left, top), Size(barW, barH), CornerRadius(barW * 0.3f))
            drawRoundRect(tint, Offset(left + barW + gap, top), Size(barW, barH), CornerRadius(barW * 0.3f))
        } else {
            val tri = Path().apply {
                moveTo(w * 0.32f, h * 0.2f)
                lineTo(w * 0.32f, h * 0.8f)
                lineTo(w * 0.80f, h * 0.5f)
                close()
            }
            drawPath(tri, tint)
            drawPath(tri, tint, style = Stroke(width = w * 0.09f, join = StrokeJoin.Round))
        }
    }
}

/** Circular arrow with "10" inside: forward = clockwise, back = counter-clockwise. */
@Composable
fun SeekIcon(forward: Boolean, dp: Dp, tint: Color = Color.White, label: String = "10") {
    Box(Modifier.size(dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val s = this.size.minDimension
            val stroke = s * 0.075f
            val r = s * 0.40f
            val cx = s / 2f
            val cy = s / 2f
            val a0 = if (forward) -65f else -115f
            val sweep = if (forward) 300f else -300f
            drawArc(
                color = tint, startAngle = a0, sweepAngle = sweep, useCenter = false,
                topLeft = Offset(cx - r, cy - r), size = Size(2 * r, 2 * r),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            // arrow head at the end of the arc
            val end = Math.toRadians((a0 + sweep).toDouble())
            val ex = cx + r * cos(end).toFloat()
            val ey = cy + r * sin(end).toFloat()
            val tx = if (forward) -sin(end).toFloat() else sin(end).toFloat()   // direction of travel
            val ty = if (forward) cos(end).toFloat() else -cos(end).toFloat()
            val nx = cos(end).toFloat()                                         // across the arc
            val ny = sin(end).toFloat()
            val head = s * 0.17f
            val tri = Path().apply {
                moveTo(ex + tx * head, ey + ty * head)
                lineTo(ex + nx * head * 0.8f, ey + ny * head * 0.8f)
                lineTo(ex - nx * head * 0.8f, ey - ny * head * 0.8f)
                close()
            }
            drawPath(tri, tint)
            drawPath(tri, tint, style = Stroke(width = stroke * 0.6f, join = StrokeJoin.Round))
        }
        Text(label, color = tint, fontSize = (dp.value * (if (label.length >= 3) 0.21f else 0.28f)).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun FullscreenIcon(exit: Boolean, dp: Dp, tint: Color = Color.White) {
    Canvas(Modifier.size(dp)) {
        val w = this.size.width
        val pad = w * 0.18f
        val len = w * 0.26f
        val st = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun corner(px: Float, py: Float, dx: Float, dy: Float) {
            val p = Path().apply {
                moveTo(px + dx * len, py)
                lineTo(px, py)
                lineTo(px, py + dy * len)
            }
            drawPath(p, tint, style = st)
        }
        if (!exit) {
            corner(pad, pad, 1f, 1f)
            corner(w - pad, pad, -1f, 1f)
            corner(pad, w - pad, 1f, -1f)
            corner(w - pad, w - pad, -1f, -1f)
        } else {
            val k = len * 0.9f
            corner(pad + k, pad + k, -1f, -1f)
            corner(w - pad - k, pad + k, 1f, -1f)
            corner(pad + k, w - pad - k, -1f, 1f)
            corner(w - pad - k, w - pad - k, 1f, 1f)
        }
    }
}

/** Picture-in-picture icon: a screen with a small window in the corner. */
@Composable
private fun PipIcon(dp: Dp, tint: Color = Color.White) {
    Canvas(Modifier.size(dp)) {
        val w = this.size.width
        val st = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            tint, Offset(w * 0.12f, w * 0.2f), Size(w * 0.76f, w * 0.58f),
            CornerRadius(w * 0.08f), style = st,
        )
        drawRoundRect(tint, Offset(w * 0.5f, w * 0.44f), Size(w * 0.3f, w * 0.22f), CornerRadius(w * 0.04f))
    }
}

@Composable
fun RoundTap(dp: Dp, background: Color, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(dp).clip(CircleShape).background(background).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun Pill(text: String, onClick: () -> Unit) {
    Text(
        text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0x55000000))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** Thin YouTube-style seek bar: grows while dragging, shows how much is buffered and the time under the finger. */
@Composable
private fun SeekBar(
    frac: Float, buffered: Float, preview: String?, posMs: Long,
    onDrag: (Float) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier,
) {
    var width by remember { mutableIntStateOf(1) }
    var dragging by remember { mutableStateOf(false) }
    val accent = MaterialTheme.colorScheme.primary
    val thick by animateDpAsState(if (dragging) 6.dp else 4.dp, tween(120), label = "seekThick")
    val knob by animateDpAsState(if (dragging) 9.dp else 6.dp, tween(120), label = "seekKnob")
    Box(
        modifier
            .height(30.dp)
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                detectTapGestures { o ->
                    onDrag((o.x / width).coerceIn(0f, 1f))
                    onDone()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> dragging = true; onDrag((o.x / width).coerceIn(0f, 1f)) },
                    onDragEnd = { dragging = false; onDone() },
                    onDragCancel = { dragging = false; onDone() },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        onDrag((change.position.x / width).coerceIn(0f, 1f))
                    },
                )
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val h = thick.toPx()
            val y = this.size.height / 2f
            val w = this.size.width
            val top = y - h / 2f
            val pad = 1.dp.toPx()
            // soft dark backing so the white stays readable on bright pictures
            drawRoundRect(Color(0x66000000), Offset(-pad, top - pad), Size(w + 2 * pad, h + 2 * pad), CornerRadius(h / 2f + pad))
            // not loaded yet: dim
            drawRoundRect(Color(0x33FFFFFF), Offset(0f, top), Size(w, h), CornerRadius(h / 2f))
            // already loaded: faded white, like YouTube
            drawRoundRect(Color(0x99FFFFFF), Offset(0f, top), Size(w * buffered.coerceIn(0f, 1f), h), CornerRadius(h / 2f))
            drawRoundRect(accent, Offset(0f, top), Size(w * frac.coerceIn(0f, 1f), h), CornerRadius(h / 2f))
            drawCircle(accent, knob.toPx(), Offset(w * frac.coerceIn(0f, 1f), y))
        }
        // the picture, time and chapter above the finger while dragging (like YouTube)
        if (dragging && preview != null) {
            Box(
                Modifier.layout { m, c ->
                    val p = m.measure(c.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity))
                    layout(p.width, 0) {
                        val x = (frac.coerceIn(0f, 1f) * width - p.width / 2f).toInt()
                            .coerceIn(0, (width - p.width).coerceAtLeast(0))
                        p.place(x, -p.height - 10.dp.roundToPx())
                    }
                },
            ) { SeekPreviewCard(posMs, preview) }
        }
    }
}

@Composable
private fun AudioArt(item: PlayItem) {
    // the cover grows a little while it plays and settles back when paused
    val k by animateFloatAsState(if (Playback.isPlaying) 1f else 0.9f, spring(dampingRatio = 0.75f, stiffness = 300f), label = "artScale")
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF202026), Color.Black))),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = item.thumb,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxHeight(0.74f)
                .aspectRatio(1f)
                .graphicsLayer { scaleX = k; scaleY = k }
                .shadow(18.dp, RoundedCornerShape(20.dp))
                .clip(RoundedCornerShape(20.dp)),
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
    var flashSide by remember { mutableIntStateOf(0) }      // -1 left, 1 right, 0 none
    var flashKey by remember { mutableIntStateOf(0) }
    var flashStep by remember { mutableIntStateOf(10) }
    var flashBtn by remember { mutableStateOf(false) }          // last skip came from a button, not a double tap
    var accum by remember { mutableIntStateOf(0) }              // seconds skipped so far while tapping on
    var lastSeekAt by remember { mutableLongStateOf(0L) }
    var seeking by remember { mutableStateOf(false) }           // tap-to-skip window is open (YouTube style)
    val seekWindow = 1000L                                      // ms; every skip restarts it

    /** One skip. Skips in the same direction within a moment add up: 10, 20, 30 ... */
    fun doSeek(forward: Boolean, step: Int, fromButton: Boolean) {
        val now = System.currentTimeMillis()
        val side = if (forward) 1 else -1
        accum = if (flashSide == side && now - lastSeekAt < seekWindow) accum + step else step
        lastSeekAt = now
        flashStep = step
        flashBtn = fromButton
        seeking = !fromButton
        Playback.seekBy(side * step * 1000L)
        flashSide = side
        flashKey++
        touch++
    }
    var drag by remember { mutableStateOf<Float?>(null) }
    // while the seek bar is dragged the other buttons fade away, so the preview is not covered
    val uiAlpha by animateFloatAsState(if (drag != null) 0f else 1f, tween(Motion.SMALL), label = "scrubUi")
    var speedOpen by remember { mutableStateOf(false) }
    var qualityOpen by remember { mutableStateOf(false) }
    var sleepOpen by remember { mutableStateOf(false) }

    LaunchedEffect(controls, Playback.isPlaying, touch, drag, speedOpen, qualityOpen, sleepOpen) {
        if (controls && Playback.isPlaying && drag == null && !speedOpen && !qualityOpen && !sleepOpen) {
            delay(3500)
            controls = false
        }
    }
    LaunchedEffect(flashKey) {
        if (flashKey > 0) {
            delay(seekWindow)
            flashSide = 0
            accum = 0
            seeking = false
        }
    }

    Box(
        modifier
            .background(Color.Black)
            .pointerInput(seeking) {
                if (seeking) {
                    // skip window open: every single tap skips at once, each one restarts the window
                    detectTapGestures(
                        onPress = {
                            tryAwaitRelease()
                            Playback.holdBoost(false)
                        },
                        onLongPress = {
                            if (Playback.holdBoost(true)) controls = false
                        },
                        onTap = { o -> doSeek(o.x >= size.width / 2f, Prefs.doubleTapSeek, false) },
                    )
                } else {
                    // window closed: a double tap starts skipping, a single tap shows / hides the controls
                    detectTapGestures(
                        onPress = {
                            tryAwaitRelease()
                            Playback.holdBoost(false)      // finger up: back to the set speed
                        },
                        onLongPress = {
                            if (Playback.holdBoost(true)) controls = false   // hold: 2x like YouTube
                        },
                        onTap = {
                            controls = !controls
                            touch++
                        },
                        onDoubleTap = { o -> doSeek(o.x >= size.width / 2f, Prefs.doubleTapSeek, false) },
                    )
                }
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

        // shown while the finger is held down
        if (Playback.holding && !Playback.inPip) {
            Text(
                "2x  ▶▶", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp)
                    .clip(RoundedCornerShape(50)).background(Color(0x99000000))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }

        // double-tap feedback on the side that was tapped
        if (flashSide != 0 && !flashBtn) {
            Box(
                Modifier
                    .align(if (flashSide < 0) Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(horizontal = 40.dp)
                    .size(96.dp).clip(CircleShape).background(Color(0x55000000)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    SeekIcon(flashSide > 0, 38.dp, label = secLabel(flashStep))
                    Text("$accum seconds", color = Color.White, fontSize = 10.sp)
                }
            }
        }

        AnimatedVisibility(
            visible = (controls || Playback.error != null) && !Playback.inPip && !Playback.holding,
            enter = fadeIn(tween(Motion.SMALL)), exit = fadeOut(tween(Motion.FADE_OUT)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize().background(Color(0x22000000))) {
                // soft shadows so white controls stay readable on bright pictures
                Box(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().height(90.dp)
                        .background(Brush.verticalGradient(listOf(Color(0xAA000000), Color.Transparent))),
                )
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(120.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))),
                )

                // top: minimize on the left, speed and quality on the right
                Row(
                    Modifier.align(Alignment.TopStart).fillMaxWidth().graphicsLayer { alpha = uiAlpha }.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = { if (Playback.fullscreen) Playback.fullscreen = false else Playback.expanded = false }) {
                        Icon(Icons.Default.KeyboardArrowDown, "Minimize", Modifier.size(32.dp), tint = Color.White)
                    }
                    if (Playback.fullscreen) {
                        Text(
                            item.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    Pill(if (Playback.loop) "🔁 On" else "🔁") { Playback.changeLoop(!Playback.loop); touch++ }
                    Box {
                        Pill(if (Playback.sleepEndsAt > 0L) "😴 ${fmtLeft(Playback.sleepLeftMs)}" else "😴") { sleepOpen = true; touch++ }
                        SleepMenu(sleepOpen) { sleepOpen = false }
                    }
                    Box {
                        Pill(if (Playback.speed == 1f) "1x" else "${Playback.speed}x") { speedOpen = true; touch++ }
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
                            Pill(if (Playback.height == 0) "Auto" else "${Playback.height}p") { qualityOpen = true; touch++ }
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

                // centre: back 10, play / pause, forward 10
                Row(
                    Modifier.align(Alignment.Center).graphicsLayer { alpha = uiAlpha },
                    horizontalArrangement = Arrangement.spacedBy(36.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundTap(52.dp, Color.Transparent, { doSeek(false, Prefs.buttonSeek, true) }) {
                        SeekIcon(false, 40.dp, label = secLabel(Prefs.buttonSeek))
                    }
                    RoundTap(72.dp, Color(0x66000000), { if (!Playback.loading) { Playback.togglePlay(); touch++ } }) {
                        if (Playback.loading || Playback.buffering) {
                            CircularProgressIndicator(Modifier.size(38.dp), color = Color.White, strokeWidth = 3.dp)
                        } else {
                            Crossfade(targetState = Playback.isPlaying, label = "playpause") { playing ->
                                PlayPauseIcon(playing, 38.dp)
                            }
                        }
                    }
                    RoundTap(52.dp, Color.Transparent, { doSeek(true, Prefs.buttonSeek, true) }) {
                        SeekIcon(true, 40.dp, label = secLabel(Prefs.buttonSeek))
                    }
                }

                // bottom: time + fullscreen, then the seek bar along the edge
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp)) {
                    val frac = drag ?: if (Playback.durationMs > 0) Playback.positionMs.toFloat() / Playback.durationMs else 0f
                    val shown = if (drag != null) (frac * Playback.durationMs).toLong() else Playback.positionMs
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            clock(shown) + "  /  " + clock(Playback.durationMs),
                            color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                        )
                        Spacer(Modifier.weight(1f))
                        if (Playback.mode == Mode.VIDEO) {
                            RoundTap(40.dp, Color.Transparent, { (ctx as? MainActivity)?.enterPip(); touch++ }) {
                                PipIcon(24.dp)
                            }
                            RoundTap(40.dp, Color.Transparent, { Playback.fullscreen = !Playback.fullscreen; touch++ }) {
                                FullscreenIcon(Playback.fullscreen, 24.dp)
                            }
                        }
                    }
                    SeekBar(
                        frac = frac,
                        preview = clock(shown),
                        posMs = shown,
                        buffered = if (Playback.durationMs > 0) Playback.bufferedMs.toFloat() / Playback.durationMs else 0f,
                        onDrag = { drag = it; touch++ },
                        onDone = {
                            drag?.let { Playback.seekTo((it * Playback.durationMs).toLong()) }
                            drag = null
                        },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    )
                }
            }
        }

        // running total while the back / forward buttons are tapped again and again
        if (flashSide != 0 && flashBtn && !Playback.inPip) {
            Text(
                (if (flashSide < 0) "−" else "+") + "$accum s", color = Color.White, fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.Center).offset(y = (-84).dp)
                    .clip(RoundedCornerShape(50)).background(Color(0x99000000))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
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
                        UndoToast.toast(ctx, "Error copied", ToastKind.SUCCESS)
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
    var vSel by remember(item.pageUrl) { mutableStateOf<Int?>(null) }          // null = same quality as playing
    var qMenu by remember { mutableStateOf(false) }
    // a downloaded file: the link, channel and quality were noted when it was saved
    val saved = remember(item.localUri) { item.localUri?.let { Origins.get(it) } }
    val local = item.localUri != null
    val page = item.pageUrl ?: saved?.url
    val channel = item.channel.ifBlank { saved?.channel.orEmpty() }
    val duration = if (item.durationSec > 0) item.durationSec else saved?.durationSec ?: 0L
    // "Download again" uses the same quality as the first time
    val vHeight = if (saved != null) {
        if (saved.mode == Mode.VIDEO) saved.videoHeight else Prefs.options().videoHeight
    } else vSel ?: Playback.height
    var aSel by remember(item.pageUrl, item.localUri) {
        mutableStateOf(if (saved?.mode == Mode.AUDIO) saved.audioBitrate else Prefs.audioBitrate)
    }
    val bytes = o?.let {
        if (Playback.mode == Mode.VIDEO) pickVideo(it, vHeight, fallbackBest = false)?.bytes
        else pickAudio(it, aSel, fallbackBest = false)?.bytes
    } ?: 0L

    Column(
        Modifier.fillMaxSize().thumbScroll().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(item.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(
            listOf(channel, fmtDur(duration)).filter { it.isNotBlank() }.joinToString(" • "),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeChip("🎬  Video", Playback.mode == Mode.VIDEO, Modifier.weight(1f)) { Playback.setMode(ctx, Mode.VIDEO) }
            ModeChip("🎵  Audio", Playback.mode == Mode.AUDIO, Modifier.weight(1f)) { Playback.setMode(ctx, Mode.AUDIO) }
        }

        LoopSleepRow()

        if (page != null) {
            if (!local) {
                // what quality to download (video: heights with sizes, audio: bitrates)
                val choices = if (Playback.mode == Mode.VIDEO) videoChoices(o) else audioChoices(o)
                val qLabel = if (Playback.mode == Mode.VIDEO) (if (vHeight == 0) "Best" else "${vHeight}p")
                else (if (aSel == "Best") "Best" else "$aSel kbps")
                Box(Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { qMenu = true }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                        Text("Download quality:  $qLabel  ▾")
                    }
                    DropdownMenu(expanded = qMenu, onDismissRequest = { qMenu = false }) {
                        if (choices.isEmpty()) {
                            DropdownMenuItem(text = { Text("Loading…") }, onClick = { qMenu = false })
                        }
                        choices.forEach { c ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(c.title)
                                        Text(c.sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                },
                                onClick = {
                                    if (Playback.mode == Mode.VIDEO) vSel = c.key.toIntOrNull() ?: 0 else aSel = c.key
                                    qMenu = false
                                },
                            )
                        }
                    }
                }
            }
            Button(
                onClick = {
                    val s = SearchItem(page, item.title, channel, duration, page, item.thumb)
                    DownloadCenter.enqueue(
                        ctx, listOf(s),
                        Prefs.options().copy(mode = Playback.mode, videoHeight = vHeight, audioBitrate = aSel),
                    )
                    UndoToast.toast(ctx, "Added to queue")
                    if (Prefs.openQueueAfterAdd) {
                        Playback.expanded = false
                        Nav.tab = 1
                    }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(
                    "⬇  Download " + (if (local) "again · " else "") + (if (Playback.mode == Mode.VIDEO) "video" else "audio") +
                        (if (Playback.mode == Mode.VIDEO && vHeight > 0) " ${vHeight}p" else "") +
                        (if (Playback.mode == Mode.AUDIO && aSel != "Best") " $aSel kbps" else "") +
                        (if (bytes > 0) "  ·  ${fmtSize(bytes)}" else "")
                )
            }
            if (local && Playback.error == null) {
                Text(
                    "✓ Already on your device",
                    modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "${item.title}\n$page")
                        }
                        (ctx as? MainActivity)?.skipPip = true
                        ctx.startActivity(Intent.createChooser(send, "Share"))
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Share", maxLines = 1) }
                FilledTonalButton(
                    onClick = {
                        clip.setText(AnnotatedString(page))
                        UndoToast.toast(ctx, "Link copied")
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
/**
 * Keeps Android's own picture-in-picture ready whenever a video is playing or loading,
 * whether the full player or our small in-app window is showing.
 */
@Composable
fun PipAutoEffect() {
    val host = LocalContext.current as? MainActivity
    val ok = Playback.canPip
    DisposableEffect(ok, Playback.videoW, Playback.videoH) {
        host?.setAutoPip(ok)
        onDispose { host?.setAutoPip(false) }
    }
    LaunchedEffect(Playback.isPlaying, Playback.inPip, Playback.videoW, Playback.videoH, Playback.loading, Playback.buffering) {
        host?.refreshPip()
    }
}

@Composable
fun FullPlayer() {
    val item = Playback.current ?: return
    FullscreenEffect(Playback.fullscreen, Playback.portrait)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (Playback.fullscreen || Playback.inPip) {
            VideoArea(item, Modifier.fillMaxSize())
        } else {
            // upright videos get a taller picture, like YouTube
            val ratio = if (Playback.mode == Mode.VIDEO && Playback.portrait) 0.8f else 16f / 9f
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding()) {
                    VideoArea(item, Modifier.fillMaxWidth().aspectRatio(ratio))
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
    if (Playback.expanded || Playback.mode == Mode.VIDEO) return
    Surface(
        Modifier.fillMaxWidth().clickable { if (NavGuard.allow()) Playback.expanded = true },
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
                    if (Playback.loading || Playback.buffering) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
                    } else {
                        PlayPauseIcon(Playback.isPlaying, 26.dp, MaterialTheme.colorScheme.onSurface)
                    }
                }
                IconButton(onClick = { Playback.close() }) { Icon(Icons.Default.Close, "Close player") }
            }
        }
    }
}
