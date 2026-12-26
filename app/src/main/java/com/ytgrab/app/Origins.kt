package com.ytgrab.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Remembers which YouTube video each downloaded file came from. It is looked up by the file's
 * Android Uri, not its name, and is kept even when the entry is cleared from the Downloads list.
 */
object Origins {
    data class Origin(
        val url: String,
        val channel: String,
        val durationSec: Long,
        val mode: Mode,
        val videoHeight: Int,
        val audioBitrate: String,
    )

    private var sp: SharedPreferences? = null

    /** [known] fills in downloads that were finished before this was added. */
    fun load(c: Context, known: List<DownloadTask>) {
        sp = c.getSharedPreferences("ytgrab_origins", Context.MODE_PRIVATE)
        known.filter { it.state == TaskState.DONE }.forEach { put(it.fileUri, it) }
    }

    fun put(fileUri: String, t: DownloadTask) {
        if (fileUri.isBlank() || t.item.url.isBlank()) return
        val o = JSONObject().apply {
            put("url", t.item.url); put("channel", t.item.channel); put("dur", t.item.durationSec)
            put("mode", t.options.mode.name); put("vh", t.options.videoHeight); put("ab", t.options.audioBitrate)
        }
        sp?.edit()?.putString(fileUri, o.toString())?.apply()
    }

    fun get(fileUri: String): Origin? {
        val txt = sp?.getString(fileUri, null) ?: return null
        return runCatching {
            val o = JSONObject(txt)
            Origin(
                url = o.getString("url"),
                channel = o.optString("channel"),
                durationSec = o.optLong("dur"),
                mode = Mode.valueOf(o.optString("mode")),
                videoHeight = o.optInt("vh"),
                audioBitrate = o.optString("ab", "Best"),
            )
        }.getOrNull()
    }
}
