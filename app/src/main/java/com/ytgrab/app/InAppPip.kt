@file:OptIn(UnstableApi::class)

package com.ytgrab.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Where the in-app picture-in-picture window sits (kept while the app is open). NaN = not placed yet. */
object PipWindow {
    var x by mutableFloatStateOf(Float.NaN)
    var y by mutableFloatStateOf(Float.NaN)
    var scale by mutableFloatStateOf(1f)   // pinch to resize, double-tap to switch small / large
}

/** Screen measurements for the window, all in px. Plain numbers, refreshed on every layout. */
private class PipGeo {
    var baseW = 1f       // width at scale 1
    var aspect = 16f / 9f
    var minS = 1f
    var maxS = 1f
    var maxW = 0f
    var maxH = 0f
    var margin = 0f
    var top = 0f         // highest the window may go
    var bottom = 0f      // space kept free at the bottom

    fun w(s: Float) = baseW * s
    fun h(s: Float) = baseW * s / aspect
    fun minX() = margin
    fun maxX(s: Float) = (maxW - w(s) - margin).coerceAtLeast(margin)
    fun minY() = top
    fun maxY(s: Float) = (maxH - h(s) - bottom).coerceAtLeast(top)
    /** The side the window glides to: whichever is nearer to its centre. */
    fun edgeX(centerX: Float, s: Float) = if (centerX < maxW / 2f) minX() else maxX(s)
}

/** A little past the limits while the fingers pull, with growing resistance (rubber band). */
private fun rubber(v: Float, lo: Float, hi: Float): Float = when {
    v > hi -> hi + hi * 0.12f * (1f - exp(-(v - hi) / (hi * 0.25f)))
    v < lo -> lo - lo * 0.10f * (1f - exp(-(lo - v) / (lo * 0.25f)))
    else -> v
}

/**
 * Small floating video over the app while the player is minimized, like Android's own window.
 * Drag it and let go: it glides to the nearest side. Pinch to resize (it stretches a little past the
 * limit and eases back when you let go). Double-tap switches small / large. Tap for the buttons.
 */
@Composable
fun InAppPip() {
    if (Playback.current == null) return
    var controls by remember { mutableStateOf(false) }
    var touch by remember { mutableIntStateOf(0) }
    var held by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val aspect = if (Playback.videoW > 0 && Playback.videoH > 0)
        (Playback.videoW.toFloat() / Playback.videoH).coerceIn(0.5f, 2f) else 16f / 9f
    val baseDp = if (aspect >= 1f) 240f else 150f
    val busy = Playback.loading || Playback.buffering
    val g = remember { PipGeo() }
    val job = remember { arrayOfNulls<Job>(1) }
    val tapAt = remember { LongArray(1) }
    val appear = remember { Animatable(0f) }
    val pick by animateFloatAsState(if (held) 1.04f else 1f, spring(dampingRatio = 0.7f, stiffness = 500f), label = "pipPick")
    val lift by animateDpAsState(if (held) 20.dp else 10.dp, tween(160), label = "pipLift")
    val topInset = WindowInsets.systemBars.getTop(density).toFloat()
    val bottomInset = WindowInsets.systemBars.getBottom(density).toFloat()

    LaunchedEffect(Unit) { appear.animateTo(1f, tween(220, easing = FastOutSlowInEasing)) }
    LaunchedEffect(controls, touch, Playback.isPlaying) {
        if (controls && Playback.isPlaying) {
            delay(3000)
            controls = false
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }
        // smallest: still fits the buttons. largest: nearly the screen width, at most 60% of its height
        val minS = minOf(1f, 170f / baseDp)
        val maxS = maxOf(minS, minOf((maxWidth.value - 24f) / baseDp, maxHeight.value * 0.6f * aspect / baseDp))
        g.baseW = with(density) { baseDp.dp.toPx() }
        g.aspect = aspect
        g.minS = minS; g.maxS = maxS
        g.maxW = maxW; g.maxH = maxH
        g.margin = with(density) { 12.dp.toPx() }
        g.top = topInset + with(density) { 8.dp.toPx() }
        g.bottom = bottomInset + with(density) { 8.dp.toPx() }

        /** Springs the window to its resting place: the nearest side, back inside the size limits. */
        fun settle(vx0: Float, vy0: Float, targetScale: Float? = null) {
            job[0]?.cancel()
            job[0] = scope.launch {
                val vx = vx0.coerceIn(-4000f, 4000f)
                val vy = vy0.coerceIn(-4000f, 4000f)
                val s0 = PipWindow.scale
                val s1 = (targetScale ?: s0).coerceIn(g.minS, g.maxS)
                val x0 = PipWindow.x
                val y0 = PipWindow.y
                // keep the centre while the size changes, then add a short glide from the throw
                val bx = x0 - (g.w(s1) - g.w(s0)) / 2f
                val by = y0 - (g.h(s1) - g.h(s0)) / 2f
                val xt = g.edgeX(bx + vx * 0.12f + g.w(s1) / 2f, s1)
                val yt = (by + vy * 0.12f).coerceIn(g.minY(), g.maxY(s1))
                coroutineScope {
                    launch {
                        animate(x0, xt, vx, spring(dampingRatio = 0.8f, stiffness = 380f)) { v, _ -> PipWindow.x = v }
                    }
                    launch {
                        animate(y0, yt, vy, spring(dampingRatio = 0.8f, stiffness = 380f)) { v, _ -> PipWindow.y = v }
                    }
                    if (s1 != s0) {
                        launch {
                            animate(s0, s1, 0f, spring(dampingRatio = 0.85f, stiffness = 320f)) { v, _ -> PipWindow.scale = v }
                        }
                    }
                }
            }
        }

        val sc = PipWindow.scale
        val w = g.w(sc)
        val h = g.h(sc)
        val wDp = with(density) { w.toDp() }
        val hDp = with(density) { h.toDp() }
        val startX = g.maxX(sc)
        val startY = (maxH - h - bottomInset - with(density) { 150.dp.toPx() }).coerceIn(g.minY(), g.maxY(sc))
        val px = if (PipWindow.x.isNaN()) startX else PipWindow.x
        val py = if (PipWindow.y.isNaN()) startY else PipWindow.y

        // first placement, and again when the screen turns or the picture shape changes
        LaunchedEffect(maxW, maxH, aspect, topInset, bottomInset) {
            if (PipWindow.x.isNaN() || PipWindow.y.isNaN()) {
                PipWindow.x = startX
                PipWindow.y = startY
            } else if (!held) {
                settle(0f, 0f)
            }
        }

        Box(
            Modifier
                .offset { IntOffset(px.roundToInt(), py.roundToInt()) }
                .size(wDp, hDp)
                .graphicsLayer {
                    val k = (0.9f + 0.1f * appear.value) * pick
                    scaleX = k
                    scaleY = k
                    alpha = appear.value
                }
                .shadow(lift, RoundedCornerShape(14.dp))
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        job[0]?.cancel()
                        held = true
                        val vt = VelocityTracker()
                        var vpos = Offset.Zero
                        vt.addPosition(down.uptimeMillis, vpos)
                        var total = Offset.Zero
                        var moved = false
                        var pinched = false
                        var raw = PipWindow.scale
                        var go = true
                        while (go) {
                            val ev = awaitPointerEvent()
                            val fingers = ev.changes.count { it.pressed }
                            if (fingers >= 2) {
                                pinched = true
                                moved = true
                                val zoom = ev.calculateZoom()
                                val pan = ev.calculatePan()
                                raw *= zoom
                                val os = PipWindow.scale
                                val ns = rubber(raw, g.minS, g.maxS)
                                PipWindow.x = (PipWindow.x + pan.x - (g.w(ns) - g.w(os)) / 2f).coerceIn(g.minX(), g.maxX(ns))
                                PipWindow.y = (PipWindow.y + pan.y - (g.h(ns) - g.h(os)) / 2f).coerceIn(g.minY(), g.maxY(ns))
                                PipWindow.scale = ns
                                ev.changes.forEach { if (it.positionChange() != Offset.Zero) it.consume() }
                            } else if (fingers == 1) {
                                val pan = ev.calculatePan()
                                total += pan
                                if (!moved && total.getDistance() > viewConfiguration.touchSlop) moved = true
                                if (moved && !pinched) {
                                    val s = PipWindow.scale
                                    PipWindow.x = (PipWindow.x + pan.x).coerceIn(g.minX(), g.maxX(s))
                                    PipWindow.y = (PipWindow.y + pan.y).coerceIn(g.minY(), g.maxY(s))
                                    vpos += pan
                                    vt.addPosition(ev.changes[0].uptimeMillis, vpos)
                                    ev.changes.forEach { if (it.positionChange() != Offset.Zero) it.consume() }
                                }
                            }
                            if (ev.changes.none { it.pressed }) go = false
                        }
                        held = false
                        when {
                            pinched -> settle(0f, 0f)
                            moved -> {
                                val v = vt.calculateVelocity()
                                settle(v.x, v.y)
                            }
                            else -> {
                                val now = System.currentTimeMillis()
                                controls = !controls
                                touch++
                                if (now - tapAt[0] < 300L) {
                                    // second tap: undo the first tap's button toggle and switch small / large
                                    tapAt[0] = 0L
                                    val big = PipWindow.scale >= g.maxS - 0.02f
                                    settle(0f, 0f, if (big) 1f else g.maxS)
                                } else {
                                    tapAt[0] = now
                                    settle(0f, 0f)      // a tap in mid-glide lets it finish gliding
                                }
                            }
                        }
                    }
                },
        ) {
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

            // loading / buffering is visible even when the buttons are hidden
            if (busy && !controls) {
                CircularProgressIndicator(
                    Modifier.align(Alignment.Center).size(28.dp), color = Color.White, strokeWidth = 3.dp,
                )
            }

            AnimatedVisibility(
                visible = controls,
                enter = fadeIn(tween(160)) + scaleIn(tween(160), initialScale = 0.96f),
                exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.98f),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(Modifier.fillMaxSize().background(Color(0x66000000))) {
                    Box(
                        Modifier.align(Alignment.TopCenter).fillMaxWidth().height(44.dp)
                            .background(Brush.verticalGradient(listOf(Color(0x66000000), Color.Transparent))),
                    )
                    Box(Modifier.align(Alignment.TopStart).padding(4.dp)) {
                        RoundTap(30.dp, Color.Transparent, { Playback.expanded = true }) { FullscreenIcon(false, 18.dp) }
                    }
                    Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                        RoundTap(30.dp, Color.Transparent, { Playback.close() }) {
                            Icon(Icons.Default.Close, "Close", Modifier.size(18.dp), tint = Color.White)
                        }
                    }
                    Row(
                        Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RoundTap(36.dp, Color.Transparent, { Playback.seekBy(-Prefs.buttonSeek * 1000L); touch++ }) {
                            SeekIcon(false, 28.dp, label = secLabel(Prefs.buttonSeek))
                        }
                        RoundTap(46.dp, Color(0x66000000), { if (!Playback.loading) { Playback.togglePlay(); touch++ } }) {
                            if (busy) {
                                CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.5.dp)
                            } else {
                                PlayPauseIcon(Playback.isPlaying, 26.dp)
                            }
                        }
                        RoundTap(36.dp, Color.Transparent, { Playback.seekBy(Prefs.buttonSeek * 1000L); touch++ }) {
                            SeekIcon(true, 28.dp, label = secLabel(Prefs.buttonSeek))
                        }
                    }
                }
            }
        }
    }
}
