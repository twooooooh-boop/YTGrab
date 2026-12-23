@file:OptIn(UnstableApi::class)

package com.ytgrab.app

import android.content.Context
import android.net.ConnectivityManager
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
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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
    private var bufJob: Job? = null
    private var pendingResume = 0L

    fun exo(ctx: Context): ExoPlayer {
        player?.let { return it }
        // no time limit: keep loading ahead until 100 MB are held in memory (and keep the last minute behind you)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(10_800_000, 10_800_000, 500, 1_000)
            .setTargetBufferBytes(100 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(60_000, true)
            .build()
        val p = ExoPlayer.Builder(ctx.applicationContext).setLoadControl(loadControl).build()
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
                // the spinner only shows for a real wait, not for the blink of a seek inside what is already loaded
                bufJob?.cancel()
                if (state == Player.STATE_BUFFERING) {
                    bufJob = scope.launch {
                        delay(400)
                        if (p.playbackState == Player.STATE_BUFFERING) buffering = true
                    }
                } else {
                    buffering = false
                }
                // opened at a saved position: make sure it really started there
                if (state == Player.STATE_READY && pendingResume > 0L) {
                    val want = pendingResume
                    pendingResume = 0L
                    if (Math.abs(p.currentPosition - want) > 4_000L) p.seekTo(want)
                }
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
                // YouTube refuses an old or rejected stream link with 403 (or 410): ask for a fresh link and
                // carry on from the same spot, quietly. Only if that fails twice is the error shown.
                val code = (e.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                val linkRefused = e.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS && (code == 403 || code == 410)
                val item = current
                if (linkRefused && item?.pageUrl != null && autoRetries < 2) {
                    autoRetries++
                    retryFromMs = player?.currentPosition ?: 0L
                    retry(ctx.applicationContext)
                    return
                }
                error = "${e.errorCodeName}: ${e.cause?.message ?: e.message}"
                loading = false
            }
        })
        player = p
        return p
    }

    private var autoRetries = 0       // quiet link refreshes done for this video
    private var retryFromMs = 0L      // where the last refresh happened (a stretch of good playback after it resets the count)

    // everything that is played is also kept on disk, so switching Video <-> Audio (or seeking back)
    // reuses what was already loaded instead of downloading it again
    private var cache: SimpleCache? = null

    private fun cacheOf(ctx: Context): SimpleCache? {
        cache?.let { return it }
        return try {
            val app = ctx.applicationContext
            SimpleCache(
                File(app.cacheDir, "play"),
                LeastRecentlyUsedCacheEvictor(1024L * 1024 * 1024),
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

    // ---------------------------------------------------------------- loading the whole video in the background

    @Volatile private var preGen = 0
    private var preJobs: List<Job> = emptyList()
    private val writers = java.util.concurrent.CopyOnWriteArrayList<CacheWriter>()
    private var mainKey: String? = null     // cache entry of the stream the loaded-part bar is measured on
    private var mainLen = 0L

    private fun lenOf(s: org.schabi.newpipe.extractor.stream.Stream): Long = (s.itagItem?.contentLength ?: 0L).coerceAtLeast(0L)

    private fun stopPrecache() {
        preGen++
        preJobs.forEach { it.cancel() }
        preJobs = emptyList()
        writers.forEach { it.cancel() }
        writers.clear()
        mainKey = null
        mainLen = 0L
    }

    /**
     * While you watch, the rest of the video is also saved to the cache on disk (on Wi-Fi / unmetered
     * connections only), beginning a bit ahead of the playhead and then the part before it.
     * Seeking anywhere then plays at once, and nothing is downloaded twice.
     */
    private fun startPrecache(ctx: Context, streams: List<Pair<String, Long>>, resumeMs: Long, durationMs: Long) {
        stopPrecache()
        val main = streams.firstOrNull() ?: return
        if (main.second in 1L..(600L * 1024 * 1024)) {
            mainKey = cacheKey(Uri.parse(main.first))
            mainLen = main.second
        }
        val metered = try {
            (ctx.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
        } catch (e: Throwable) {
            true
        }
        if (metered) return
        val gen = preGen
        val startFrac = if (durationMs > 0) {
            val f = (resumeMs + 150_000L).toDouble() / durationMs
            if (f >= 0.98) 0.0 else f
        } else 0.0
        val dsf = factory(ctx)
        val targets = streams.filter { it.second in 1L..(600L * 1024 * 1024) }
        if (targets.isEmpty()) return
        // Playing comes first: the disk loader only runs while the live buffer is comfortably full,
        // and steps aside when it runs low, so it never slows down what you are watching.
        preJobs = listOf(
            scope.launch {
                var running: List<Job> = emptyList()
                var on = false
                while (isActive && gen == preGen) {
                    val pl = player
                    val ahead = if (pl != null) pl.bufferedPosition - pl.currentPosition else 0L
                    if (!on && ahead >= 45_000L) {
                        on = true
                        running = targets.map { (url, len) ->
                            scope.launch(Dispatchers.IO) { cacheStream(dsf, url, len, startFrac, gen) }
                        }
                    } else if (on && ahead < 15_000L && pl?.isPlaying == true) {
                        on = false
                        writers.forEach { it.cancel() }
                        running.forEach { it.cancel() }
                    } else if (on && running.all { it.isCompleted }) {
                        break
                    }
                    delay(1000)
                }
            }
        )
    }

    private fun cacheStream(dsf: DataSource.Factory, url: String, len: Long, startFrac: Double, gen: Int) {
        val start = (len * startFrac).toLong().coerceIn(0L, len - 1)
        for ((from, to) in listOf(start to len, 0L to start)) {
            if (to - from <= 0L || gen != preGen) continue
            val ds = dsf.createDataSource() as? CacheDataSource ?: return
            val spec = DataSpec.Builder().setUri(url).setPosition(from).setLength(to - from).build()
            val w = CacheWriter(ds, spec, null, null)
            writers.add(w)
            try {
                w.cache()
            } catch (e: Exception) {
                return
            } finally {
                writers.remove(w)
            }
        }
    }

    private fun source(ctx: Context, url: String): MediaSource =
        ProgressiveMediaSource.Factory(factory(ctx)).createMediaSource(MediaItem.fromUri(url))

    // ---------------------------------------------------------------- opening

    /** [startMode] / [startHeight] carry what was chosen on the result card (null / 0 = use the defaults). */
    fun open(ctx: Context, item: SearchItem, startMode: Mode? = null, startHeight: Int = 0, resumeMs: Long? = null) {
        start(
            ctx, PlayItem(item.title, item.channel, item.thumb, item.url, null, item.durationSec),
            startMode ?: Prefs.mode, startHeight, resumeMs,
        )
    }

    fun openLocal(ctx: Context, title: String, thumb: String, uri: String, audio: Boolean, resumeMs: Long? = null) {
        start(ctx, PlayItem(title, "", thumb, null, uri, 0L), if (audio) Mode.AUDIO else Mode.VIDEO, 0, resumeMs)
    }

    private fun start(ctx: Context, item: PlayItem, startMode: Mode, startHeight: Int, resumeIn: Long? = null) {
        WatchHistory.flush()
        // nothing asked for: carry on where you left off (like YouTube)
        val resumeMs = resumeIn ?: WatchHistory.resumeFor(item.pageUrl ?: item.localUri)
        job?.cancel()
        stopPrecache()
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
        autoRetries = 0
        positionMs = resumeMs
        durationMs = item.durationSec * 1000
        val p = exo(ctx)
        p.stop()
        p.clearMediaItems()
        p.setPlaybackParameters(PlaybackParameters(1f))
        changeLoop(Prefs.loopDefault)
        if (sleepEndsAt == 0L && Prefs.sleepDefaultMin > 0) setSleep(Prefs.sleepDefaultMin)
        if (item.localUri != null) {
            p.setSeekParameters(SeekParameters.EXACT)
            pendingResume = if (resumeMs > 3_000L) resumeMs else 0L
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
        stopPrecache()
        loading = true
        error = null
        job = scope.launch {
            try {
                val pageUrl = item.pageUrl ?: return@launch
                val o = opts ?: buildOptions(Engine.streamInfo(pageUrl)).also { opts = it }
                val p = exo(ctx)
                val toCache = ArrayList<Pair<String, Long>>()
                val src: MediaSource = if (mode == Mode.AUDIO) {
                    val a = pickAudio(o, "Best") ?: throw IllegalStateException("No audio stream found")
                    toCache.add(a.stream.content to lenOf(a.stream))
                    source(ctx, a.stream.content)
                } else {
                    val wanted = if (height == 0) Prefs.playHeight else height
                    val v = pickVideo(o, wanted, fallbackBest = false) ?: throw IllegalStateException("No video stream found")
                    height = v.height
                    toCache.add(v.video.content to lenOf(v.video))
                    if (v.audio == null) source(ctx, v.video.content)
                    else {
                        toCache.add(v.audio.content to lenOf(v.audio))
                        MergingMediaSource(source(ctx, v.video.content), source(ctx, v.audio.content))
                    }
                }
                p.setSeekParameters(SeekParameters.EXACT)
                pendingResume = if (resumeMs > 3_000L) resumeMs else 0L
                p.setMediaSource(src, resumeMs)
                p.prepare()
                p.playWhenReady = Prefs.autoPlay || resumeMs > 0
                startPrecache(ctx, toCache, resumeMs, if (item.durationSec > 0) item.durationSec * 1000 else durationMs)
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
        p.setSeekParameters(SeekParameters.CLOSEST_SYNC)
        p.seekTo((p.currentPosition + ms).coerceIn(0L, dur))
        refresh()
    }

    fun seekTo(ms: Long) {
        player?.setSeekParameters(SeekParameters.CLOSEST_SYNC)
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
        // while the link is still being fetched the player is empty and says 0: keep the position we want to resume at
        if (p.mediaItemCount > 0 && p.playbackState != Player.STATE_IDLE) positionMs = p.currentPosition
        bufferedMs = p.bufferedPosition
        val d = p.duration
        if (d > 0) durationMs = d
        // the loaded part also counts what the background loader already saved on disk
        val c = cache
        val k = mainKey
        if (c != null && k != null && mainLen > 0 && durationMs > 0) {
            val startByte = (positionMs.toDouble() / durationMs * mainLen).toLong().coerceIn(0L, mainLen - 1)
            val ahead = c.getCachedLength(k, startByte, mainLen - startByte)
            if (ahead > 0) {
                val endMs = ((startByte + ahead).toDouble() / mainLen * durationMs).toLong().coerceAtMost(durationMs)
                if (endMs > bufferedMs) bufferedMs = endMs
            }
        }
        if (autoRetries > 0 && isPlaying && positionMs - retryFromMs > 20_000L) autoRetries = 0
        if (sleepEndsAt > 0L) sleepLeftMs = (sleepEndsAt - System.currentTimeMillis()).coerceAtLeast(0L)
        WatchHistory.tick(positionMs, durationMs)
    }

    fun close() {
        WatchHistory.flush()
        WatchHistory.stop()
        wantsPlay = false
        job?.cancel()
        bufJob?.cancel()
        pendingResume = 0L
        stopPrecache()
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
