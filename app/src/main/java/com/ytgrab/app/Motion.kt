package com.ytgrab.app

import android.os.SystemClock

/** The one set of animation timings (ms) used for screens, overlays and small things. */
object Motion {
    const val ENTER = 280        // a page rising in (FastOutSlowInEasing)
    const val FADE_IN = 220      // with a short delay, so the old page is still there
    const val FADE_IN_DELAY = 60
    const val EXIT = 200
    const val FADE_OUT = 160
    const val SMALL = 200        // toast, menus, title changes, small buttons
}

/** Lets one navigation tap through, then ignores more for a moment, so nothing opens twice. Never blocks Back. */
object NavGuard {
    private var last = 0L

    fun allow(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - last < 350L) return false
        last = now
        return true
    }
}
