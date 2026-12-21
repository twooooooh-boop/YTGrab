package com.ytgrab.app

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** Backup and restore of everything the user made in the app: settings and the watch history. */
object Backup {
    const val FORMAT = 2

    class BackupException(message: String) : Exception(message)

    class Parsed(
        val exported: String,
        val hasSettings: Boolean,
        val history: List<WatchHistory.Entry>,
        val historyNew: Int,
        val historyDup: Int,
        val settings: JSONObject?,
    )

    fun fileName(): String =
        "ytgrab-backup-" + SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date()) + ".json"

    fun build(): JSONObject = JSONObject().apply {
        put("app", "YTGrab")
        put("format", FORMAT)
        put("exported", SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date()))
        put("settings", Prefs.toJson())
        put("watchHistory", WatchHistory.toJson())
    }

    /** Checks the file and says exactly why it can't be used. Nothing is changed here. */
    fun parse(text: String): Parsed {
        val o = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw BackupException("The file is damaged or is not a backup.")
        }
        val app = o.optString("app")
        if (app.isBlank()) throw BackupException("This is not a YTGrab backup.")
        if (app != "YTGrab") throw BackupException("This looks like a different app's backup.")
        if (o.optInt("format", 1) > FORMAT) throw BackupException("This file is from a newer version. Update the app.")
        // format 1 was the settings alone, so the whole file is the settings
        val settings = if (o.has("settings")) o.optJSONObject("settings") else o
        val hist = o.optJSONArray("watchHistory")?.let { WatchHistory.parseArray(it) }.orEmpty()
        val (fresh, dup) = WatchHistory.countNew(hist)
        return Parsed(
            exported = o.optString("exported").ifBlank { "unknown date" },
            hasSettings = settings != null,
            history = hist,
            historyNew = fresh,
            historyDup = dup,
            settings = settings,
        )
    }

    private fun safetyFile(ctx: Context) = File(ctx.applicationContext.filesDir, "safety-backup.json")

    /** Saves the current state first, so a restore can be undone. */
    fun saveSafety(ctx: Context) {
        runCatching { safetyFile(ctx).writeText(build().toString()) }
    }

    /** All or nothing: if something fails halfway, the state from before comes back. */
    fun apply(ctx: Context, p: Parsed, replace: Boolean) {
        val before = build()
        saveSafety(ctx)
        try {
            if (p.hasSettings && p.settings != null) {
                if (!Prefs.fromJson(p.settings)) throw BackupException("The settings in this file can't be read.")
                Prefs.save()
            }
            WatchHistory.importEntries(p.history, replace)
        } catch (e: Throwable) {
            runCatching {
                Prefs.fromJson(before.getJSONObject("settings"))
                Prefs.save()
                WatchHistory.importEntries(WatchHistory.parseArray(before.getJSONArray("watchHistory")), true)
            }
            throw if (e is BackupException) e else BackupException("The backup could not be restored. Nothing was changed.")
        }
    }

    /** Puts back the state saved just before the last restore. */
    fun undo(ctx: Context) {
        runCatching {
            val o = JSONObject(safetyFile(ctx).readText())
            Prefs.fromJson(o.getJSONObject("settings"))
            Prefs.save()
            WatchHistory.importEntries(WatchHistory.parseArray(o.getJSONArray("watchHistory")), true)
        }
    }
}
