@file:OptIn(UnstableApi::class)

package com.ytgrab.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Where the in-app picture-in-picture window sits (kept while the app is open). */
object PipWindow {
    var x by mutableFloatStateOf(-1f)     // -1 = not placed yet
    var y by mutableFloatStateOf(-1f)
    var scale by mutableFloatStateOf(1f)  // pinch to resize, double-tap to switch small / large
}

/**
 * Resizes the window around its centre (and moves it by the finger's pan) without leaving the screen.
 * cur: 0 w, 1 h (px now), 2 min scale, 3 max scale, 4 screen w, 5 screen h, 6 x, 7 y, 8 w and 9 h at scale 1
 */
private fun resizeWindow(cur: FloatArray, newScale: Float, panX: Float, panY: Float) {
    val s = newScale.coerceIn(cur[2], cur[3])
    val nw = cur[8] * s
    val nh = cur[9] * s
    val nx = (cur[6] + panX - (nw - cur[0]) / 2f).coerceIn(0f, (cur[4] - nw).coerceAtLeast(0f))
    val ny = (cur[7] + panY - (nh - cur[1]) / 2f).coerceIn(0f, (cur[5] - nh).coerceAtLeast(0f))
    PipWindow.scale = s
    PipWindow.x = nx
    PipWindow.y = ny
    cur[0] = nw; cur[1] = nh; cur[6] = nx; cur[7] = ny
}

/**
 * Small floating video over the app while the player is minimized, like YouTube.
 * Drag it anywhere. Tap it for back / play-pause (or loading) / forward, expand and close.
 */
@Composable
fun InAppPip() {
    if (Playback.current == null) return
    var controls by remember { mutableStateOf(false) }
    var touch by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val aspect = if (Playback.videoW > 0 && Playback.videoH > 0)
        (Playback.videoW.toFloat() / Playback.videoH).coerceIn(0.5f, 2f) else 16f / 9f
    val baseDp = if (aspect >= 1f) 240f else 150f
    val busy = Playback.loading || Playback.buffering
    val cur = remember { FloatArray(10) }              // see resizeWindow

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
        val minScale = minOf(1f, 170f / baseDp)
        val maxScale = maxOf(minScale, minOf((maxWidth.value - 16f) / baseDp, maxHeight.value * 0.6f * aspect / baseDp))
        val sc = PipWindow.scale.coerceIn(minScale, maxScale)
        val wDp = (baseDp * sc).dp
        val hDp = wDp / aspect
        val w = with(density) { wDp.toPx() }
        val h = with(density) { hDp.toPx() }
        val startX = maxW - w - with(density) { 12.dp.toPx() }
        val startY = maxH - h - with(density) { 150.dp.toPx() }
        val x = (if (PipWindow.x < 0f) startX else PipWindow.x).coerceIn(0f, (maxW - w).coerceAtLeast(0f))
        val y = (if (PipWindow.y < 0f) startY else PipWindow.y).coerceIn(0f, (maxH - h).coerceAtLeast(0f))
        cur[0] = w; cur[1] = h; cur[2] = minScale; cur[3] = maxScale; cur[4] = maxW; cur[5] = maxH
        cur[6] = x; cur[7] = y; cur[8] = w / sc; cur[9] = h / sc

        Box(
            Modifier
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .size(wDp, hDp)
                .shadow(10.dp, RoundedCornerShape(12.dp))
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { controls = !controls; touch++ },
                        // like Android's own window: double-tap switches between normal and large
                        onDoubleTap = {
                            val big = cur[0] >= cur[8] * cur[3] - 2f
                            resizeWindow(cur, if (big) 1f else cur[3], 0f, 0f)
                        },
                    )
                }
                .pointerInput(Unit) {
                    // one finger drags, two fingers pinch to resize
                    detectTransformGestures { _, pan, zoom, _ ->
                        resizeWindow(cur, cur[0] / cur[8] * zoom, pan.x, pan.y)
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
                visible = controls, enter = fadeIn(), exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(Modifier.fillMaxSize().background(Color(0x77000000))) {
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
