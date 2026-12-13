@file:OptIn(UnstableApi::class)

package com.ytgrab.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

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
    var wantsPlay by mutableStateOf(false)      // true unless the video is paused or finished

    /** Auto picture-in-picture for a video that is not paused (playing or still loading), in the full player or our small window. */
    val canPip: Boolean
        get() = current != null && mode == Mode.VIDEO && error == null &&
            (isPlaying || buffering || loading || wantsPlay)

    /** True for upright videos (phone-shaped), so fullscreen can stay portrait. */
    val portrait: Boolean get() = videoW in 1 until videoH
    var opts by mutableStateOf<StreamOptions?>(null)

    var loop by mutableStateOf(false)               // repeat the current video / song
    var sleepEndsAt by mutableLongStateOf(0L)       // 0 = no sleep timer
    var sleepLeftMs by mutableLongStateOf(0L)
    private var sleepJob: Job? = null

    private var player: ExoPlayer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    fun exo(ctx: Context): ExoPlayer {
        player?.let { return it }
        val p = ExoPlayer.Builder(ctx.applicationContext).build()
        // proper media behaviour: audio focus, pause when headphones are pulled, keep playing with the screen off
        p.setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true,
        )
        p.setHandleAudioBecomingNoisy(true)
        p.setWakeMode(C.WAKE_MODE_NETWORK)
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                wantsPlay = playWhenReady && p.playbackState != Player.STATE_ENDED
            }

            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                wantsPlay = state != Player.STATE_ENDED && p.playWhenReady
                if (state == Player.STATE_ENDED) {
                    isPlaying = false
                    WatchHistory.markDone()
                }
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

    // everything that is played is also kept on disk, so switching Video <-> Audio (or seeking back)
    // reuses what was already loaded instead of downloading it again
    private var cache: SimpleCache? = null

    private fun cacheOf(ctx: Context): SimpleCache? {
        cache?.let { return it }
        return try {
            val app = ctx.applicationContext
            SimpleCache(
                File(app.cacheDir, "play"),
                LeastRecentlyUsedCacheEvictor(512L * 1024 * 1024),
                StandaloneDatabaseProvider(app),
            ).also { cache = it }
        } catch (e: Throwable) {
            null
        }
    }

    /** Same video + same stream = same cache entry, even after the link was refreshed. */
    private fun cacheKey(uri: Uri): String {
        val id = uri.getQueryParameter("id")
        val itag = uri.getQueryParameter("itag")
        if (id == null || itag == null) return uri.toString()
        return "yt:$id:$itag:${uri.getQueryParameter("xtags").orEmpty()}:${uri.getQueryParameter("acont").orEmpty()}"
    }

    private fun factory(ctx: Context): DataSource.Factory {
        val c = cacheOf(ctx) ?: return upstream
        return CacheDataSource.Factory()
            .setCache(c)
            .setUpstreamDataSourceFactory(upstream)
            .setCacheKeyFactory { spec -> cacheKey(spec.uri) }
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    // every request goes out with the User-Agent of the YouTube app that made the link
    private val upstream: DataSource.Factory by lazy {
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

    private fun source(ctx: Context, url: String): MediaSource =
        ProgressiveMediaSource.Factory(factory(ctx)).createMediaSource(MediaItem.fromUri(url))

    // ---------------------------------------------------------------- opening

    /** [startMode] / [startHeight] carry what was chosen on the result card (null / 0 = use the defaults). */
    fun open(ctx: Context, item: SearchItem, startMode: Mode? = null, startHeight: Int = 0, resumeMs: Long = 0L) {
        start(
            ctx, PlayItem(item.title, item.channel, item.thumb, item.url, null, item.durationSec),
            startMode ?: Prefs.mode, startHeight, resumeMs,
        )
    }

    fun openLocal(ctx: Context, title: String, thumb: String, uri: String, audio: Boolean, resumeMs: Long = 0L) {
        start(ctx, PlayItem(title, "", thumb, null, uri, 0L), if (audio) Mode.AUDIO else Mode.VIDEO, 0, resumeMs)
    }

    private fun start(ctx: Context, item: PlayItem, startMode: Mode, startHeight: Int, resumeMs: Long = 0L) {
        WatchHistory.flush()
        job?.cancel()
        current = item
        WatchHistory.record(item, startMode == Mode.AUDIO, resumeMs)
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
        positionMs = resumeMs
        durationMs = item.durationSec * 1000
        val p = exo(ctx)
        p.stop()
        p.clearMediaItems()
        p.setPlaybackParameters(PlaybackParameters(1f))
        changeLoop(Prefs.loopDefault)
        if (sleepEndsAt == 0L && Prefs.sleepDefaultMin > 0) setSleep(Prefs.sleepDefaultMin)
        if (item.localUri != null) {
            p.setMediaItem(MediaItem.fromUri(item.localUri), resumeMs)
            p.prepare()
            p.playWhenReady = true
        } else {
            load(ctx, item, resumeMs)
        }
        PlaybackService.sync(ctx)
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
                    source(ctx, a.stream.content)
                } else {
                    val wanted = if (height == 0) Prefs.playHeight else height
                    val v = pickVideo(o, wanted, fallbackBest = false) ?: throw IllegalStateException("No video stream found")
                    height = v.height
                    if (v.audio == null) source(ctx, v.video.content)
                    else MergingMediaSource(source(ctx, v.video.content), source(ctx, v.audio.content))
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

    fun play() {
        val p = player ?: return
        if (p.playbackState == Player.STATE_ENDED) p.seekTo(0)
        p.play()
    }

    fun pause() {
        player?.pause()
    }

    /** Repeat the current video / song forever (on) or play it once (off). */
    fun changeLoop(on: Boolean) {
        loop = on
        player?.repeatMode = if (on) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    /** Pauses playback after [minutes]; 0 turns the timer off. */
    fun setSleep(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            sleepEndsAt = 0L
            sleepLeftMs = 0L
            return
        }
        val ms = minutes * 60_000L
        sleepEndsAt = System.currentTimeMillis() + ms
        sleepLeftMs = ms
        sleepJob = scope.launch {
            delay(ms)
            player?.pause()
            sleepEndsAt = 0L
            sleepLeftMs = 0L
        }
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
        PlaybackService.sync(ctx)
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
        if (sleepEndsAt > 0L) sleepLeftMs = (sleepEndsAt - System.currentTimeMillis()).coerceAtLeast(0L)
        WatchHistory.tick(positionMs, durationMs)
    }

    fun close() {
        WatchHistory.flush()
        WatchHistory.stop()
        wantsPlay = false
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
        setSleep(0)
        changeLoop(false)
        PlaybackService.sync(null)
    }
}
