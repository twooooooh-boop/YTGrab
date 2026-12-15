package com.ytgrab.app

import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            YTGrabTheme { AppRoot() }
        }
        ContextCompat.registerReceiver(
            this, pipReceiver, IntentFilter(PipControls.ACTION), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        addOnPictureInPictureModeChangedListener { info ->
            Playback.inPip = info.isInPictureInPictureMode
        }
        if (savedInstanceState == null) handleIntent(intent)
    }

    private var autoPip = false

    // taps on the picture-in-picture buttons
    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.getIntExtra(PipControls.EXTRA, -1)) {
                0 -> Playback.seekBy(-Prefs.buttonSeek * 1000L)
                1 -> Playback.togglePlay()
                2 -> Playback.seekBy(Prefs.buttonSeek * 1000L)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(pipReceiver) } catch (_: Throwable) {}
    }

    /** Re-draws the PiP buttons (the play / pause icon follows the player). */
    fun refreshPip() {
        try { setPictureInPictureParams(pipParams(autoPip)) } catch (_: Throwable) {}
    }

    private fun pipParams(autoEnter: Boolean): PictureInPictureParams {
        val b = PictureInPictureParams.Builder()
        val w = Playback.videoW
        val h = Playback.videoH
        val r = if (w > 0 && h > 0) (w.toFloat() / h).coerceIn(0.42f, 2.38f) else 16f / 9f
        b.setAspectRatio(Rational((r * 1000).toInt(), 1000))
        if (Build.VERSION.SDK_INT >= 31) b.setAutoEnterEnabled(autoEnter)
        b.setActions(PipControls.actions(this))
        return b.build()
    }

    /** Called by the player: on Android 12+ the phone then enters picture-in-picture by itself when you go Home. */
    fun setAutoPip(on: Boolean) {
        autoPip = on
        if (Build.VERSION.SDK_INT >= 31) {
            try { setPictureInPictureParams(pipParams(on)) } catch (_: Throwable) {}
        }
    }

    /** The PiP button in the player. */
    fun enterPip() {
        try { enterPictureInPictureMode(pipParams(false)) } catch (_: Throwable) {}
    }

    /** Set by buttons that open another screen on purpose (Share), so they don't start picture-in-picture. */
    var skipPip = false

    override fun onResume() {
        super.onResume()
        skipPip = false
    }

    // Home or Recents while a video is playing or loading (not paused): go to picture-in-picture
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (skipPip) {
            skipPip = false
            return
        }
        if (autoPip && !isInPictureInPictureMode) enterPip()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    // like free YouTube: playback stops when you leave the app
    override fun onStop() {
        super.onStop()
        WatchHistory.flush()
        // audio keeps playing in the background (with its notification); video still pauses
        if (!(Playback.mode == Mode.AUDIO && Playback.current != null)) Playback.pause()
    }

    /** A link shared from YouTube (Share -> YTGrab) or opened with "Open with". */
    private fun handleIntent(i: Intent?) {
        val it = i ?: return
        val text = when (it.action) {
            Intent.ACTION_SEND -> it.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> it.dataString
            else -> null
        } ?: return
        val url = Links.extract(text) ?: return
        Nav.tab = 0
        // Other apps (The Unmesh) set this extra to play the video straight away.
        if (it.getBooleanExtra("com.ytgrab.app.EXTRA_PLAY", false)) {
            SearchState.playLink(applicationContext, url)
        } else {
            SearchState.openLink(url)
        }
    }
}
