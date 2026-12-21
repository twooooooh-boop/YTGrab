package com.ytgrab.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the thumb needs to know about a scrolling area: how much of it is visible and where we are (both 0..1). */
private class ThumbMetrics(val fraction: Float, val progress: Float)

/**
 * The thin fast scroller: a slim bar on the end edge that shows while scrolling and can be dragged.
 * [metrics] gets the area height in px and returns null when the content cannot scroll. [jump] gets 0..1.
 */
private fun Modifier.thumbCore(
    scrolling: () -> Boolean,
    metrics: (Float) -> ThumbMetrics?,
    jump: (Float) -> Unit,
): Modifier = composed {
    val alpha = remember { Animatable(0f) }
    var dragging by remember { mutableStateOf(false) }
    val active = scrolling() || dragging
    LaunchedEffect(active) {
        if (active) {
            alpha.animateTo(1f, tween(150))
        } else {
            delay(700)
            alpha.animateTo(0f, tween(900))
        }
    }
    val base = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val metricsNow by rememberUpdatedState(metrics)
    val jumpNow by rememberUpdatedState(jump)

    this
        .drawWithContent {
            drawContent()
            val a = alpha.value
            if (a > 0.01f) {
                val m = metricsNow(size.height)
                if (m != null) {
                    val tw = 4.dp.toPx()
                    val edge = 3.dp.toPx()
                    val th = maxOf(32.dp.toPx(), size.height * m.fraction).coerceAtMost(size.height)
                    val ty = (size.height - th) * m.progress.coerceIn(0f, 1f)
                    val x = if (rtl) edge else size.width - tw - edge
                    drawRoundRect(
                        base.copy(alpha = base.alpha * a), Offset(x, ty), Size(tw, th), CornerRadius(tw / 2f),
                    )
                }
            }
        }
        .pointerInput(rtl) {
            awaitEachGesture {
                // watch first (Initial pass), so a touch on the thumb zone never reaches the list underneath
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val zone = 36.dp.toPx()
                val inZone = if (rtl) down.position.x <= zone else down.position.x >= size.width - zone
                if (alpha.value < 0.3f || !inZone || metricsNow(size.height.toFloat()) == null) {
                    return@awaitEachGesture
                }
                down.consume()
                dragging = true
                jumpNow((down.position.y / size.height).coerceIn(0f, 1f))
                var go = true
                while (go) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    val c = ev.changes.firstOrNull { it.id == down.id }
                    if (c == null || !c.pressed) {
                        go = false
                    } else {
                        jumpNow((c.position.y / size.height).coerceIn(0f, 1f))
                        c.consume()
                    }
                }
                dragging = false
            }
        }
}

/** Thumb for a Column with verticalScroll. Put it before verticalScroll in the chain. */
fun Modifier.thumbFor(state: ScrollState): Modifier = composed {
    thumbCore(
        scrolling = { state.isScrollInProgress },
        metrics = { viewport ->
            val max = state.maxValue
            if (max <= 0 || max == Int.MAX_VALUE) null
            else ThumbMetrics(viewport / (viewport + max), state.value.toFloat() / max)
        },
        jump = { f -> state.dispatchRawDelta(f * state.maxValue - state.value) },
    )
}

/** Same as verticalScroll(rememberScrollState()) plus the thumb. */
fun Modifier.thumbScroll(): Modifier = composed {
    val s = rememberScrollState()
    thumbFor(s).verticalScroll(s)
}

/** Thumb for a LazyColumn. Content length is estimated from the visible items. */
fun Modifier.thumbFor(state: LazyListState): Modifier = composed {
    val scope = rememberCoroutineScope()
    val job = remember { arrayOfNulls<Job>(1) }
    thumbCore(
        scrolling = { state.isScrollInProgress },
        metrics = { viewport ->
            val info = state.layoutInfo
            val n = info.totalItemsCount
            val vis = info.visibleItemsInfo
            if (n == 0 || vis.isEmpty()) {
                null
            } else {
                val avg = vis.sumOf { it.size }.toFloat() / vis.size
                val content = avg * n
                if (content <= viewport + 1f) {
                    null
                } else {
                    val at = state.firstVisibleItemIndex * avg + state.firstVisibleItemScrollOffset
                    ThumbMetrics(viewport / content, at / (content - viewport))
                }
            }
        },
        jump = { f ->
            val n = state.layoutInfo.totalItemsCount
            if (n > 0) {
                job[0]?.cancel()
                job[0] = scope.launch { state.scrollToItem((f * (n - 1)).toInt().coerceIn(0, n - 1)) }
            }
        },
    )
}
