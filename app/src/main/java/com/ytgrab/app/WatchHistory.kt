package com.ytgrab.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** Everything that was opened in the player, newest first. Kept until the user clears it. */
object WatchHistory {
    data class Entry(
        val key: String,
        val title: String,
        val channel: String,
        val thumb: String,
        val pageUrl: String?,
        val localUri: String?,
        val durationSec: Long,
        val audio: Boolean,
        val at: Long,
        val posMs: Long,
        val durMs: Long,
        val done: Boolean,
    )

    var items by mutableStateOf<List<Entry>>(emptyList())
        private set

    private var sp: SharedPreferences? = null
    private var currentKey: String? = null
    private var lastSave = 0L

    fun load(c: Context) {
        val s = c.getSharedPreferences("ytgrab_watch", Context.MODE_PRIVATE)
        sp = s
        val txt = s.getString("items", null) ?: return
        runCatching { items = parseArray(JSONArray(txt)) }
    }

    /** Reads entries from JSON. Bad entries are skipped, never trusted. */
    fun parseArray(a: JSONArray): List<Entry> = (0 until a.length()).mapNotNull { i ->
        val o = a.optJSONObject(i) ?: return@mapNotNull null
        Entry(
            key = o.optString("key").ifBlank { return@mapNotNull null },
            title = o.optString("title"),
            channel = o.optString("channel"),
            thumb = o.optString("thumb"),
            pageUrl = o.optString("pageUrl").ifBlank { null },
            localUri = o.optString("localUri").ifBlank { null },
            durationSec = o.optLong("durationSec"),
            audio = o.optBoolean("audio"),
            at = o.optLong("at"),
            posMs = o.optLong("posMs"),
            durMs = o.optLong("durMs"),
            done = o.optBoolean("done"),
        )
    }

    fun toJson(): JSONArray {
        val a = JSONArray()
        items.forEach { e ->
            a.put(
                JSONObject().apply {
                    put("key", e.key); put("title", e.title); put("channel", e.channel); put("thumb", e.thumb)
                    put("pageUrl", e.pageUrl ?: ""); put("localUri", e.localUri ?: "")
                    put("durationSec", e.durationSec); put("audio", e.audio); put("at", e.at)
                    put("posMs", e.posMs); put("durMs", e.durMs); put("done", e.done)
                }
            )
        }
        return a
    }

    private fun save() {
        sp?.edit()?.putString("items", toJson().toString())?.apply()
    }

    /** Where to carry on for this video / file: 0 when it was never watched, is finished, or is nearly over. */
    fun resumeFor(key: String?): Long {
        if (key == null) return 0L
        val e = items.firstOrNull { it.key == key } ?: return 0L
        return if (e.done || e.posMs < 3000L || (e.durMs > 0 && e.posMs >= e.durMs - 5000L)) 0L else e.posMs
    }

    /** How much of it was watched, 0 to 1 (1 when finished), for the red bar on thumbnails. */
    fun progressOf(key: String): Float {
        val e = items.firstOrNull { it.key == key } ?: return 0f
        if (e.done) return 1f
        return if (e.durMs > 0) (e.posMs.toFloat() / e.durMs).coerceIn(0f, 1f) else 0f
    }

    /** A video or song was opened: put it on top (watching it again moves it up, never duplicates it). */
    fun record(item: PlayItem, audio: Boolean, resumeMs: Long = 0L) {
        val key = item.pageUrl ?: item.localUri ?: return
        currentKey = key
        val old = items.firstOrNull { it.key == key }
        val e = Entry(
            key, item.title, item.channel, item.thumb, item.pageUrl, item.localUri,
            item.durationSec, audio, System.currentTimeMillis(), resumeMs,
            if (item.durationSec > 0) item.durationSec * 1000 else (old?.durMs ?: 0L), false,
        )
        items = (listOf(e) + items.filterNot { it.key == key }).take(300)
        lastSave = System.currentTimeMillis()
        save()
    }

    private fun write(pos: Long, dur: Long, forceDone: Boolean) {
        val k = currentKey ?: return
        items = items.map {
            if (it.key != k) it else {
                val d = if (dur > 0) dur else it.durMs
                it.copy(posMs = pos, durMs = d, done = it.done || forceDone || (d > 0 && pos >= d * 0.92))
            }
        }
        lastSave = System.currentTimeMillis()
        save()
    }

    /** Called while playing: remembers how far it got, at most every 2 seconds. */
    fun tick(pos: Long, dur: Long) {
        if (currentKey == null || System.currentTimeMillis() - lastSave < 2000) return
        write(pos, dur, false)
    }

    fun flush() {
        if (currentKey == null) return
        write(Playback.positionMs, Playback.durationMs, false)
    }

    fun markDone() {
        if (currentKey == null) return
        write(Playback.durationMs, Playback.durationMs, true)
    }

    fun stop() {
        currentKey = null
    }

    /** Removes one entry and hands it back, so the caller can offer Undo. */
    fun remove(key: String): Entry? {
        val gone = items.firstOrNull { it.key == key }
        items = items.filterNot { it.key == key }
        save()
        return gone
    }

    /** Puts a removed entry back where it belongs (newest first). */
    fun restore(e: Entry) {
        if (items.any { it.key == e.key }) return
        items = (items + e).sortedByDescending { it.at }.take(300)
        save()
    }

    /** How many entries of a backup are new, and how many are already here. */
    fun countNew(list: List<Entry>): Pair<Int, Int> {
        val have = items.map { it.key }.toSet()
        val fresh = list.count { it.key !in have }
        return fresh to (list.size - fresh)
    }

    /** Merge adds what is missing and keeps what is here. Replace swaps the whole list. */
    fun importEntries(list: List<Entry>, replace: Boolean) {
        items = if (replace) {
            list.distinctBy { it.key }.sortedByDescending { it.at }.take(300)
        } else {
            val have = items.map { it.key }.toSet()
            (items + list.filter { it.key !in have }.distinctBy { it.key }).sortedByDescending { it.at }.take(300)
        }
        save()
    }

    private var lastCleared: List<Entry> = emptyList()

    /** Brings back what the last Clear removed (for the Undo button). */
    fun undoClear() {
        importEntries(lastCleared, false)
    }

    /** kind: "all", "finished" or "unfinished". Returns how many entries were removed. */
    fun clear(kind: String): Int {
        val gone = items.filter {
            when (kind) {
                "finished" -> it.done
                "unfinished" -> !it.done
                else -> true
            }
        }
        if (gone.isEmpty()) return 0
        lastCleared = gone
        val keys = gone.map { it.key }.toSet()
        items = items.filterNot { it.key in keys }
        save()
        return gone.size
    }
}
