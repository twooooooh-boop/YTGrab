package com.ytgrab.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Keeps playback (audio or video) alive in the background, so it keeps loading ahead, and shows the media notification (title, artwork, back / play / forward, close). */
class PlaybackService : Service() {
    private lateinit var session: MediaSession
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var art: Bitmap? = null      // wide picture, used as the background on Android 13+
    private var icon: Bitmap? = null     // square picture, used as the large icon
    private var artKey: String? = null
    private var artJob: Job? = null
    private var down = false

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            update()
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (down) return
            Playback.refresh()   // keeps the watch-history position moving while the screen is off
            main.postDelayed(this, 4000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Now playing", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) }
        )
        session = MediaSession(this, "YTGrab")
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() { Playback.play() }
            override fun onPause() { Playback.pause() }
            override fun onSeekTo(pos: Long) { Playback.seekTo(pos) }
            override fun onFastForward() { Playback.seekBy(seekMs()) }
            override fun onRewind() { Playback.seekBy(-seekMs()) }
            override fun onSkipToNext() { Playback.seekBy(seekMs()) }
            override fun onSkipToPrevious() { Playback.seekBy(-seekMs()) }
            override fun onStop() { Playback.close() }
            override fun onCustomAction(action: String, extras: android.os.Bundle?) {
                if (action == ACTION_CLOSE) {
                    Playback.close()
                    shutdown()
                }
            }
        })
        session.isActive = true
        Playback.exo(applicationContext).addListener(listener)
        try {
            startForeground(NOTIF_ID, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } catch (e: Throwable) {
            // Android refused (a background start): stop cleanly. Playback itself keeps working while the app is open.
            shutdown()
            return
        }
        update()
        main.postDelayed(ticker, 4000)
    }

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        when (i?.action) {
            ACTION_TOGGLE -> toggle()
            ACTION_BACK -> Playback.seekBy(-seekMs())
            ACTION_FORWARD -> Playback.seekBy(seekMs())
            ACTION_CLOSE -> {
                Playback.close()
                shutdown()
            }
            else -> update()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun seekMs() = Prefs.buttonSeek * 1000L

    private fun isGoing(p: Player) = p.isPlaying || (p.playWhenReady && p.playbackState == Player.STATE_BUFFERING)

    private fun toggle() {
        val p = Playback.exo(applicationContext)
        if (isGoing(p)) Playback.pause() else Playback.togglePlay()
    }

    /** Re-reads what is playing and refreshes the session and the notification. */
    fun update() {
        if (down) return
        val item = Playback.current
        if (item == null) {
            shutdown()
            return
        }
        loadArt(item.thumb)
        val p = Playback.exo(applicationContext)
        val dur = when {
            Playback.durationMs > 0 -> Playback.durationMs
            item.durationSec > 0 -> item.durationSec * 1000
            else -> -1L
        }
        val md = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, item.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, item.channel.ifBlank { getString(R.string.app_name) })
            .putLong(MediaMetadata.METADATA_KEY_DURATION, dur)
        art?.let {
            md.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it)
            md.putBitmap(MediaMetadata.METADATA_KEY_ART, it)
        }
        session.setMetadata(md.build())

        val st = when {
            Playback.loading || p.playbackState == Player.STATE_BUFFERING -> PlaybackState.STATE_BUFFERING
            p.isPlaying -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        val actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                // the X on the Android 13+ media card (it ignores notification buttons and reads the session instead)
                .addCustomAction(PlaybackState.CustomAction.Builder(ACTION_CLOSE, "Close", R.drawable.ic_np_close).build())
                .setState(
                    st, p.currentPosition.coerceAtLeast(0L),
                    if (st == PlaybackState.STATE_PLAYING) p.playbackParameters.speed else 0f,
                )
                .build()
        )
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, build())
    }

    private fun act(action: String): PendingIntent = PendingIntent.getService(
        this, action.hashCode(),
        Intent(this, PlaybackService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun action(res: Int, label: String, action: String) =
        Notification.Action.Builder(Icon.createWithResource(this, res), label, act(action)).build()

    private fun build(): Notification {
        val p = Playback.exo(applicationContext)
        val item = Playback.current
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val secs = Prefs.buttonSeek
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_np_small)
            .setContentTitle(item?.title ?: getString(R.string.app_name))
            .setContentText(item?.channel?.ifBlank { null } ?: getString(R.string.app_name))
            .setSubText(if (Playback.mode == Mode.VIDEO) "Video · keeps loading in the background" else "Audio")
            .setContentIntent(open)
            .setDeleteIntent(act(ACTION_CLOSE))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
        icon?.let { b.setLargeIcon(it) }
        b.addAction(action(R.drawable.ic_np_back, "Back ${secs}s", ACTION_BACK))
        if (isGoing(p)) b.addAction(action(R.drawable.ic_np_pause, "Pause", ACTION_TOGGLE))
        else b.addAction(action(R.drawable.ic_np_play, "Play", ACTION_TOGGLE))
        b.addAction(action(R.drawable.ic_np_forward, "Forward ${secs}s", ACTION_FORWARD))
        b.addAction(action(R.drawable.ic_np_close, "Close", ACTION_CLOSE))
        b.setStyle(
            Notification.MediaStyle()
                .setMediaSession(session.sessionToken)
                .setShowActionsInCompactView(0, 1, 2)
        )
        return b.build()
    }

    // ---------------------------------------------------------------- artwork

    private fun loadArt(thumb: String) {
        if (thumb == artKey) return
        artKey = thumb
        art = null
        icon = null
        artJob?.cancel()
        if (thumb.isBlank()) return
        artJob = scope.launch {
            val bmp = withContext(Dispatchers.IO) { fetchBitmap(thumb) } ?: return@launch
            if (down || artKey != thumb) return@launch
            art = bmp
            icon = square(bmp)
            update()
        }
    }

    private fun fetchBitmap(src: String): Bitmap? = try {
        val bytes: ByteArray? = when {
            src.startsWith("http") -> {
                val req = okhttp3.Request.Builder().url(src).header("User-Agent", Http.UA).build()
                Http.client.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null }
            }
            src.startsWith("/") -> File(src).readBytes()
            else -> contentResolver.openInputStream(Uri.parse(src))?.use { it.readBytes() }
        }
        bytes?.let { b ->
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(b, 0, b.size, bounds)
            var s = 1
            while (bounds.outWidth / s > 1000) s *= 2
            BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s })
        }
    } catch (e: Throwable) {
        null
    }

    private fun square(b: Bitmap): Bitmap {
        val side = minOf(b.width, b.height)
        return Bitmap.createBitmap(b, (b.width - side) / 2, (b.height - side) / 2, side, side)
    }

    // ---------------------------------------------------------------- stop

    fun shutdown() {
        if (down) return
        down = true
        if (instance === this) instance = null
        main.removeCallbacksAndMessages(null)
        scope.cancel()
        try { Playback.exo(applicationContext).removeListener(listener) } catch (_: Throwable) {}
        try {
            session.isActive = false
            session.release()
        } catch (_: Throwable) {}
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        private const val CHANNEL = "ytgrab_playback"
        private const val NOTIF_ID = 2
        const val ACTION_TOGGLE = "com.ytgrab.app.TOGGLE"
        const val ACTION_BACK = "com.ytgrab.app.BACK"
        const val ACTION_FORWARD = "com.ytgrab.app.FORWARD"
        const val ACTION_CLOSE = "com.ytgrab.app.CLOSE"

        @Volatile var instance: PlaybackService? = null

        /** Starts the service for audio playback, refreshes it, or stops it when nothing audio is loaded. */
        fun sync(ctx: Context?) {
            val svc = instance
            if (svc != null) {
                svc.update()
                return
            }
            if (ctx != null && Playback.current != null) {
                try {
                    val app = ctx.applicationContext
                    app.startForegroundService(Intent(app, PlaybackService::class.java))
                } catch (_: Throwable) {}
            }
        }
    }
}
