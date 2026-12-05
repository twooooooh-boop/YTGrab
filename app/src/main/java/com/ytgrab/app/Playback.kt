@file:OptIn(UnstableApi::class)

package com.ytgrab.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Something the player can play: a YouTube page (streamed) or a file on the phone. */
class PlayItem(
    val title: String,
    val channel: String,
    val thumb: String,
    val pageUrl: String?,     // YouTube link when streaming
    val localUri: String?,    // file Uri when playing a download
    val durationSec: Long,
)

/** One shared ExoPlayer plus everything the player screens show. All calls happen on the main thread. */
object Playback {
    var current by mutableStateOf<PlayItem?>(null)
    var expanded by mutableStateOf(false)       // full player (true) or mini bar (false)
    var fullscreen by mutableStateOf(false)
    var mode by mutableStateOf(Mode.VIDEO)
    var height by mutableIntStateOf(0)          // 0 = automatic
    var speed by mutableStateOf(1f)
    var isPlaying by mutableStateOf(false)
    var buffering by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var bufferedMs by mutableLongStateOf(0L)
    var videoW by mutableIntStateOf(0)          // real picture size, filled in once the first frame is known
    var videoH by mutableIntStateOf(0)
    var holding by mutableStateOf(false)        // true while a finger is held down for 2x
    var inPip by mutableStateOf(false)          // true while the picture-in-picture window is showing

    /** Auto picture-in-picture only for a playing video whose full player is open. */
    val canPip: Boolean
        get() = current != null && expanded && mode == Mode.VIDEO && isPlaying && error == null

    /** True for upright videos (phone-shaped), so fullscreen can stay portrait. */
    val portrait: Boolean get() = videoW in 1 until videoH
    var opts by mutableStateOf<StreamOptions?>(null)

    private var player: ExoPlayer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    fun exo(ctx: Context): ExoPlayer {
        player?.let { return it }
        val p = ExoPlayer.Builder(ctx.applicationContext).build()
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) isPlaying = false
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val turned = videoSize.unappliedRotationDegrees % 180 != 0
                videoW = if (turned) videoSize.height else videoSize.width
                videoH = if (turned) videoSize.width else videoSize.height
            }

            override fun onPlayerError(e: PlaybackException) {
                error = "${e.errorCodeName}: ${e.cause?.message ?: e.message}"
                loading = false
            }
        })
        player = p
        return p
    }

    // every request goes out with the User-Agent of the YouTube app that made the link
    private val factory: DataSource.Factory by lazy {
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
        ResolvingDataSource.Factory(
            http,
            ResolvingDataSource.Resolver { spec ->
                spec.withRequestHeaders(spec.httpRequestHeaders + ("User-Agent" to StreamUa.forUrl(spec.uri.toString())))
            },
        )
    }

    private fun source(url: String): MediaSource =
        ProgressiveMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(url))

    // ---------------------------------------------------------------- opening

    /** [startMode] / [startHeight] carry what was chosen on the result card (null / 0 = use the defaults). */
    fun open(ctx: Context, item: SearchItem, startMode: Mode? = null, startHeight: Int = 0) {
        start(
            ctx, PlayItem(item.title, item.channel, item.thumb, item.url, null, item.durationSec),
            startMode ?: Prefs.mode, startHeight,
        )
    }

    fun openLocal(ctx: Context, title: String, thumb: String, uri: String, audio: Boolean) {
        start(ctx, PlayItem(title, "", thumb, null, uri, 0L), if (audio) Mode.AUDIO else Mode.VIDEO, 0)
    }

    private fun start(ctx: Context, item: PlayItem, startMode: Mode, startHeight: Int) {
        job?.cancel()
        current = item
        expanded = true
        fullscreen = false
        mode = startMode
        height = startHeight
        videoW = 0
        videoH = 0
        bufferedMs = 0L
        speed = 1f
        holding = false
        error = null
        opts = null
        positionMs = 0L
        durationMs = item.durationSec * 1000
        val p = exo(ctx)
        p.stop()
        p.clearMediaItems()
        p.setPlaybackParameters(PlaybackParameters(1f))
        if (item.localUri != null) {
            p.setMediaItem(MediaItem.fromUri(item.localUri))
            p.prepare()
            p.playWhenReady = true
        } else {
            load(ctx, item, 0L)
        }
    }

    private fun load(ctx: Context, item: PlayItem, resumeMs: Long) {
        job?.cancel()
        loading = true
        error = null
        job = scope.launch {
            try {
                val pageUrl = item.pageUrl ?: return@launch
                val o = opts ?: buildOptions(Engine.streamInfo(pageUrl)).also { opts = it }
                val p = exo(ctx)
                val src: MediaSource = if (mode == Mode.AUDIO) {
                    val a = pickAudio(o, "Best") ?: throw IllegalStateException("No audio stream found")
                    source(a.stream.content)
                } else {
                    val wanted = if (height == 0) Prefs.playHeight else height
                    val v = pickVideo(o, wanted, fallbackBest = false) ?: throw IllegalStateException("No video stream found")
                    height = v.height
                    if (v.audio == null) source(v.video.content)
                    else MergingMediaSource(source(v.video.content), source(v.audio.content))
                }
                p.setMediaSource(src, resumeMs)
                p.prepare()
                p.playWhenReady = Prefs.autoPlay || resumeMs > 0
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = e.message?.lines()?.firstOrNull { it.isNotBlank() } ?: e.javaClass.simpleName
            } finally {
                loading = false
            }
        }
    }

    // ---------------------------------------------------------------- controls

    fun togglePlay() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else {
            if (p.playbackState == Player.STATE_ENDED) p.seekTo(0)
            p.play()
        }
    }

    fun pause() {
        player?.pause()
    }

    fun seekBy(ms: Long) {
        val p = player ?: return
        val dur = if (p.duration > 0) p.duration else Long.MAX_VALUE
        p.seekTo((p.currentPosition + ms).coerceIn(0L, dur))
        refresh()
    }

    fun seekTo(ms: Long) {
        player?.seekTo(ms.coerceAtLeast(0L))
        refresh()
    }

    fun changeSpeed(s: Float) {
        speed = s
        if (!holding) player?.setPlaybackParameters(PlaybackParameters(s))
    }

    /** Hold the picture = 2x, let go = back to the speed that was set. Returns true if 2x started. */
    fun holdBoost(on: Boolean): Boolean {
        val p = player ?: return false
        if (on) {
            if (holding || !p.isPlaying) return false
            holding = true
            p.setPlaybackParameters(PlaybackParameters(2f))
            return true
        }
        if (holding) {
            holding = false
            p.setPlaybackParameters(PlaybackParameters(speed))
        }
        return false
    }

    fun setHeight(ctx: Context, h: Int) {
        val item = current ?: return
        if (item.pageUrl == null) return
        val pos = player?.currentPosition ?: 0L
        height = h
        load(ctx, item, pos)
    }

    fun setMode(ctx: Context, m: Mode) {
        if (mode == m) return
        val item = current ?: return
        mode = m
        if (item.pageUrl != null) {
            val pos = player?.currentPosition ?: 0L
            load(ctx, item, pos)
        }
    }

    fun retry(ctx: Context) {
        val item = current ?: return
        val pageUrl = item.pageUrl ?: return
        StreamCache.remove(pageUrl)
        opts = null
        load(ctx, item, player?.currentPosition ?: 0L)
    }

    fun refresh() {
        val p = player ?: return
        positionMs = p.currentPosition
        bufferedMs = p.bufferedPosition
        val d = p.duration
        if (d > 0) durationMs = d
    }

    fun close() {
        job?.cancel()
        player?.stop()
        player?.clearMediaItems()
        current = null
        expanded = false
        fullscreen = false
        isPlaying = false
        buffering = false
        loading = false
        error = null
        opts = null
    }
}
