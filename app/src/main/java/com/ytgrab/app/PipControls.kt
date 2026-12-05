package com.ytgrab.app

import android.app.PendingIntent
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Icon
import kotlin.math.cos
import kotlin.math.sin

/** The three buttons shown on the picture-in-picture window: back 10, play / pause, forward 10. */
object PipControls {
    const val ACTION = "com.ytgrab.app.PIP_ACTION"
    const val EXTRA = "op"          // 0 = back 10, 1 = play / pause, 2 = forward 10

    private fun pending(ctx: Context, op: Int): PendingIntent {
        val i = Intent(ACTION).setPackage(ctx.packageName).putExtra(EXTRA, op)
        return PendingIntent.getBroadcast(ctx, op, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun actions(ctx: Context): List<RemoteAction> = listOf(
        RemoteAction(seekIcon(false, secLabel(Prefs.buttonSeek)), "Back ${Prefs.buttonSeek} seconds", "Back ${Prefs.buttonSeek} seconds", pending(ctx, 0)),
        RemoteAction(
            if (Playback.loading || Playback.buffering) loadingIcon() else playIcon(!Playback.isPlaying),
            if (Playback.loading || Playback.buffering) "Loading" else if (Playback.isPlaying) "Pause" else "Play",
            if (Playback.loading || Playback.buffering) "Loading" else if (Playback.isPlaying) "Pause" else "Play",
            pending(ctx, 1),
        ),
        RemoteAction(seekIcon(true, secLabel(Prefs.buttonSeek)), "Forward ${Prefs.buttonSeek} seconds", "Forward ${Prefs.buttonSeek} seconds", pending(ctx, 2)),
    )

    private const val S = 96

    private fun fill() = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }

    /** Shown instead of play / pause while the video is loading or buffering. */
    private fun loadingIcon(): Icon {
        val bmp = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = S * 0.09f; strokeCap = Paint.Cap.ROUND
        }
        Canvas(bmp).drawArc(RectF(S * 0.25f, S * 0.25f, S * 0.75f, S * 0.75f), -90f, 270f, false, line)
        return Icon.createWithBitmap(bmp)
    }

    private fun playIcon(showPlay: Boolean): Icon {
        val bmp = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = fill()
        if (showPlay) {
            val t = Path().apply {
                moveTo(S * 0.32f, S * 0.2f)
                lineTo(S * 0.32f, S * 0.8f)
                lineTo(S * 0.80f, S * 0.5f)
                close()
            }
            c.drawPath(t, p)
        } else {
            c.drawRoundRect(RectF(S * 0.28f, S * 0.2f, S * 0.45f, S * 0.8f), 4f, 4f, p)
            c.drawRoundRect(RectF(S * 0.55f, S * 0.2f, S * 0.72f, S * 0.8f), 4f, 4f, p)
        }
        return Icon.createWithBitmap(bmp)
    }

    /** Same look as the player's own 10-second arrows. */
    private fun seekIcon(forward: Boolean, label: String): Icon {
        val bmp = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val s = S.toFloat()
        val stroke = s * 0.075f
        val r = s * 0.40f
        val cx = s / 2f
        val cy = s / 2f
        val a0 = if (forward) -65f else -115f
        val sweep = if (forward) 300f else -300f
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND
        }
        c.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), a0, sweep, false, line)
        val end = Math.toRadians((a0 + sweep).toDouble())
        val ex = cx + r * cos(end).toFloat()
        val ey = cy + r * sin(end).toFloat()
        val tx = if (forward) -sin(end).toFloat() else sin(end).toFloat()
        val ty = if (forward) cos(end).toFloat() else -cos(end).toFloat()
        val nx = cos(end).toFloat()
        val ny = sin(end).toFloat()
        val head = s * 0.17f
        val tri = Path().apply {
            moveTo(ex + tx * head, ey + ty * head)
            lineTo(ex + nx * head * 0.8f, ey + ny * head * 0.8f)
            lineTo(ex - nx * head * 0.8f, ey - ny * head * 0.8f)
            close()
        }
        c.drawPath(tri, fill())
        val text = fill().apply {
            textSize = s * (if (label.length >= 3) 0.22f else 0.28f)
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        c.drawText(label, cx, cy - (text.ascent() + text.descent()) / 2f, text)
        return Icon.createWithBitmap(bmp)
    }
}
