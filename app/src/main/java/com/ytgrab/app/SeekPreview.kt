package com.ytgrab.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlin.math.roundToInt
import org.schabi.newpipe.extractor.stream.Frameset
import org.schabi.newpipe.extractor.stream.StreamInfo

/**
 * The picture that floats above the seek bar while you drag, like YouTube.
 * YouTube keeps small pictures of the whole video in a few big sheets ("storyboards"). We load the sheet
 * for the spot under your finger (and the ones next to it), and cut the right little picture out of it.
 */
object SeekPreview {
    class Frame(val url: String, val left: Int, val top: Int, val w: Int, val h: Int)

    // sheets are big, so keep only a few (RGB_565 halves the size)
    private val cache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.asAndroidBitmap().byteCount
    }

    /** Goes up whenever a sheet arrives, so the card redraws. */
    var version by mutableIntStateOf(0)
        private set

    fun cached(url: String): ImageBitmap? = cache.get(url)

    suspend fun load(ctx: Context, url: String) {
        if (cache.get(url) != null) return
        val app = ctx.applicationContext
        val req = ImageRequest.Builder(app).data(url).allowHardware(false).bitmapConfig(Bitmap.Config.RGB_565).build()
        val res = Coil.imageLoader(app).execute(req)
        val bmp = ((res as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap ?: return
        cache.put(url, bmp.asImageBitmap())
        version++
    }

    /** The smallest set that is still sharp (160 px wide or more). Otherwise the biggest there is. */
    fun pick(list: List<Frameset>): Frameset? {
        val ok = list.filter {
            it.urls.isNotEmpty() && it.totalCount > 0 && it.durationPerFrame > 0 &&
                it.frameWidth > 0 && it.frameHeight > 0 && it.framesPerPageX > 0 && it.framesPerPageY > 0
        }
        if (ok.isEmpty()) return null
        return ok.filter { it.frameWidth >= 160 }.minByOrNull { it.frameWidth } ?: ok.maxByOrNull { it.frameWidth }
    }

    fun frameAt(fs: Frameset, posMs: Long): Frame {
        val perPage = fs.framesPerPageX * fs.framesPerPageY
        val idx = (posMs / fs.durationPerFrame).toInt().coerceIn(0, fs.totalCount - 1)
        val page = (idx / perPage).coerceIn(0, fs.urls.size - 1)
        val rel = idx % perPage
        val col = rel % fs.framesPerPageX
        val row = rel / fs.framesPerPageX
        return Frame(fs.urls[page], col * fs.frameWidth, row * fs.frameHeight, fs.frameWidth, fs.frameHeight)
    }

    /** The chapter title at this spot, if the video has chapters. */
    fun chapterAt(info: StreamInfo?, posMs: Long): String? {
        val segs = info?.streamSegments ?: return null
        return segs.lastOrNull { it.startTimeSeconds * 1000L <= posMs }?.title?.takeIf { it.isNotBlank() }
    }
}

/** Frame + time + chapter. With no frames (audio, downloads) it is just the time. */
@Composable
fun SeekPreviewCard(posMs: Long, timeText: String) {
    val ctx = LocalContext.current
    val info = Playback.opts?.info
    val fs = remember(info, Playback.mode) {
        if (Playback.mode == Mode.VIDEO) SeekPreview.pick(info?.previewFrames.orEmpty()) else null
    }
    val frame = fs?.let { SeekPreview.frameAt(it, posMs) }
    LaunchedEffect(fs, frame?.url) {
        if (fs != null && frame != null) {
            SeekPreview.load(ctx, frame.url)
            // the sheets on either side, so sliding on stays smooth
            val i = fs.urls.indexOf(frame.url)
            fs.urls.getOrNull(i + 1)?.let { SeekPreview.load(ctx, it) }
            fs.urls.getOrNull(i - 1)?.let { SeekPreview.load(ctx, it) }
        }
    }
    val tick = SeekPreview.version   // read, so a sheet that just arrived shows
    // keep the last picture on screen until the next one is ready (no flicker while sliding)
    val hold = remember { arrayOfNulls<Pair<ImageBitmap, SeekPreview.Frame>>(1) }
    val now = frame?.let { f -> SeekPreview.cached(f.url)?.let { it to f } }
    if (now != null) hold[0] = now
    val shown = hold[0]
    val chapter = SeekPreview.chapterAt(info, posMs)
    val cardW = if (Playback.fullscreen) 220.dp else 160.dp

    Column(Modifier.width(cardW), horizontalAlignment = Alignment.CenterHorizontally) {
        if (fs != null && shown != null && tick >= 0) {
            val (bmp, f) = shown
            val shape = RoundedCornerShape(10.dp)
            Canvas(
                Modifier.fillMaxWidth().aspectRatio(f.w.toFloat() / f.h).clip(shape).border(1.5.dp, Color.White, shape),
            ) {
                drawImage(
                    bmp,
                    srcOffset = IntOffset(f.left, f.top),
                    srcSize = IntSize(f.w, f.h),
                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                    filterQuality = FilterQuality.Low,
                )
            }
            Spacer(Modifier.height(4.dp))
        }
        Text(
            timeText, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xCC000000)).padding(horizontal = 8.dp, vertical = 3.dp),
        )
        if (chapter != null) {
            Spacer(Modifier.height(3.dp))
            Text(
                chapter, color = Color.White, fontSize = 11.sp, textAlign = TextAlign.Center,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x99000000)).padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}
