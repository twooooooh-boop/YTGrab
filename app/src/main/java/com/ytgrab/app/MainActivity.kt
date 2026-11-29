package com.ytgrab.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            YTGrabTheme { AppRoot() }
        }
        if (savedInstanceState == null) handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    // like free YouTube: playback stops when you leave the app
    override fun onStop() {
        super.onStop()
        Playback.pause()
    }

    /** A link shared from YouTube (Share -> YTGrab) or opened with "Open with". */
    private fun handleIntent(i: Intent?) {
        val it = i ?: return
        val text = when (it.action) {
            Intent.ACTION_SEND -> it.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> it.dataString
            else -> null
        } ?: return
        val url = Regex("https?://\\S+").find(text)?.value ?: return
        Nav.tab = 0
        SearchState.openLink(url)
    }
}
