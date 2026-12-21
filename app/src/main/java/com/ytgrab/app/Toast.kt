package com.ytgrab.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

enum class ToastKind { SUCCESS, ERROR, INFO }

private class ToastVisuals(
    override val message: String,
    val kind: ToastKind,
    override val actionLabel: String?,
) : SnackbarVisuals {
    override val withDismissAction: Boolean = false
    override val duration: SnackbarDuration = SnackbarDuration.Short
}

/** Every short message in the app goes through here: one bar, one look. */
object UndoToast {
    /** Set by the screen while the app is open. Null means no window, so the system Toast is used. */
    var host: SnackbarHostState? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Word lists used when the caller gives no kind. Easy to extend for other languages.
    private val errorWords = listOf("fail", "could not", "couldn't", "error", "invalid")
    private val successWords = listOf(
        "saved", "restored", "copied", "exported", "moved", "added", "removed", "cancelled", "cleared", "reset", "imported",
    )

    fun guess(message: String): ToastKind {
        val m = message.lowercase()
        return when {
            errorWords.any { m.contains(it) } -> ToastKind.ERROR
            successWords.any { m.contains(it) } -> ToastKind.SUCCESS
            else -> ToastKind.INFO
        }
    }

    fun toast(ctx: Context, message: String, kind: ToastKind? = null) {
        if (host == null) {
            val app = ctx.applicationContext
            Handler(Looper.getMainLooper()).post { Toast.makeText(app, message, Toast.LENGTH_SHORT).show() }
            return
        }
        show(message, kind)
    }

    /** A new message replaces the one on screen. With [onUndo] the bar gets an Undo button. */
    fun show(message: String, kind: ToastKind? = null, onUndo: (() -> Unit)? = null) {
        val h = host ?: return
        h.currentSnackbarData?.dismiss()
        scope.launch {
            val r = h.showSnackbar(ToastVisuals(message, kind ?: guess(message), if (onUndo != null) "Undo" else null))
            if (r == SnackbarResult.ActionPerformed) onUndo?.invoke()
        }
    }
}

/** The bar itself, with swipe-to-dismiss. */
@Composable
fun SwipeSnackbar(data: SnackbarData) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val offset = remember(data) { Animatable(0f) }
    val rise = remember(data) { Animatable(with(density) { 24.dp.toPx() }) }
    var width by remember { mutableIntStateOf(1) }
    LaunchedEffect(data) { rise.animateTo(0f, tween(Motion.SMALL, easing = FastOutSlowInEasing)) }

    fun release() {
        scope.launch {
            if (abs(offset.value) > width / 3f) {
                val away = if (offset.value > 0f) width * 1.2f else -width * 1.2f
                offset.animateTo(away, tween(140))
                data.dismiss()
            } else {
                offset.animateTo(0f, tween(160))
            }
        }
    }

    Box(
        Modifier
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .graphicsLayer {
                translationX = offset.value
                translationY = rise.value
                alpha = (1f - abs(offset.value) / width).coerceIn(0f, 1f)
            }
            .pointerInput(data) {
                detectHorizontalDragGestures(
                    onDragEnd = { release() },
                    onDragCancel = { release() },
                    onHorizontalDrag = { change, dx ->
                        change.consume()
                        scope.launch { offset.snapTo(offset.value + dx) }
                    },
                )
            },
    ) { ToastCard(data) }
}

@Composable
private fun ToastCard(data: SnackbarData) {
    val message = data.visuals.message
    val kind = (data.visuals as? ToastVisuals)?.kind ?: UndoToast.guess(message)
    val action = data.visuals.actionLabel
    val fg = MaterialTheme.colorScheme.inverseOnSurface
    val tint = when (kind) {
        ToastKind.SUCCESS -> Color(0xFF2E9E5B)
        ToastKind.ERROR -> Color(0xFFE5534B)
        ToastKind.INFO -> MaterialTheme.colorScheme.inversePrimary
    }
    val icon = when (kind) {
        ToastKind.SUCCESS -> Icons.Default.CheckCircle
        ToastKind.ERROR -> Icons.Default.Warning
        ToastKind.INFO -> Icons.Default.Info
    }
    Surface(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.88f),
        shadowElevation = 4.dp,
        modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = 420.dp),
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(
                start = 14.dp, end = if (action != null) 6.dp else 16.dp, top = 6.dp, bottom = 6.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(20.dp), tint = tint)
            Spacer(Modifier.width(10.dp))
            Text(
                message, style = MaterialTheme.typography.bodyMedium, color = fg,
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            if (action != null) {
                androidx.compose.material3.TextButton(onClick = { data.performAction() }) {
                    Text(action, color = MaterialTheme.colorScheme.inversePrimary)
                }
            }
        }
    }
}
