package com.ytgrab.app

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Download queue: strictly one download at a time, in the order they were added
 * (a playlist downloads first video to last). Each file still uses its own thread count.
 */
object DownloadCenter {
    val tasks = MutableStateFlow<List<DownloadTask>>(emptyList())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tokens = ConcurrentHashMap<String, CancelToken>()
    private val cancelled = ConcurrentHashMap.newKeySet<String>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var worker: Job? = null

    /** Starts the single worker (once) and wakes it. It always takes the first waiting download in list order. */
    private fun kick(app: Context) {
        synchronized(this) {
            if (worker?.isActive != true) {
                worker = scope.launch {
                    while (true) {
                        val next = tasks.value.firstOrNull { it.state == TaskState.QUEUED }
                        if (next == null) wake.receive() else runTask(app, next)
                    }
                }
            }
        }
        wake.trySend(Unit)
    }

    private var sp: SharedPreferences? = null

    /** Reads the saved list, so finished and failed downloads survive closing the app. */
    fun load(ctx: Context) {
        val s = ctx.applicationContext.getSharedPreferences("ytgrab_downloads", Context.MODE_PRIVATE)
        sp = s
        val txt = s.getString("tasks", null) ?: return
        runCatching {
            val a = JSONArray(txt)
            val list = (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { taskFrom(it) } }
            // downloads that were still running when the app closed can only be retried
            tasks.value = list.map {
                if (it.state == TaskState.QUEUED || it.state == TaskState.RUNNING || it.state == TaskState.PAUSED)
                    it.copy(state = TaskState.FAILED, message = "Interrupted when the app closed. Tap Retry.", progress = 0f)
                else it
            }
        }
    }

    private fun persist() {
        val a = JSONArray()
        tasks.value.takeLast(300).forEach { a.put(taskTo(it)) }
        sp?.edit()?.putString("tasks", a.toString())?.apply()
    }

    private fun taskTo(t: DownloadTask) = JSONObject().apply {
        put("id", t.id)
        put("iId", t.item.id); put("iTitle", t.item.title); put("iChannel", t.item.channel)
        put("iDur", t.item.durationSec); put("iUrl", t.item.url); put("iThumb", t.item.thumb)
        put("mode", t.options.mode.name); put("vh", t.options.videoHeight)
        put("ab", t.options.audioBitrate); put("threads", t.options.threads)
        put("state", t.state.name); put("progress", t.progress.toDouble())
        put("message", t.message); put("details", t.details.take(4000))
        put("done", t.doneBytes); put("total", t.totalBytes); put("file", t.fileUri)
    }

    private fun taskFrom(o: JSONObject): DownloadTask? {
        val id = o.optString("id").ifBlank { return null }
        val mode = runCatching { Mode.valueOf(o.optString("mode")) }.getOrDefault(Mode.VIDEO)
        val state = runCatching { TaskState.valueOf(o.optString("state")) }.getOrDefault(TaskState.FAILED)
        return DownloadTask(
            id = id,
            item = SearchItem(
                o.optString("iId"), o.optString("iTitle"), o.optString("iChannel"),
                o.optLong("iDur"), o.optString("iUrl"), o.optString("iThumb"),
            ),
            options = DownloadOptions(mode, o.optInt("vh"), o.optString("ab", "Best"), o.optInt("threads", 4)),
            state = state,
            progress = o.optDouble("progress", 0.0).toFloat(),
            message = o.optString("message"),
            details = o.optString("details"),
            doneBytes = o.optLong("done"),
            totalBytes = o.optLong("total"),
            fileUri = o.optString("file"),
        )
    }

    private fun update(id: String, f: (DownloadTask) -> DownloadTask) {
        var changed = false
        tasks.update { list ->
            list.map {
                if (it.id == id) f(it).also { n -> if (n.state != it.state) changed = true } else it
            }
        }
        if (changed) persist()
    }

    private fun startService(app: Context) {
        try {
            ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java))
        } catch (_: Throwable) {
            // refused (Android 12+ background start): downloads still run while the app is alive
        }
    }

    fun enqueue(ctx: Context, items: List<SearchItem>, opts: DownloadOptions) {
        val app = ctx.applicationContext
        val fresh = items.map { DownloadTask(UUID.randomUUID().toString(), it, opts) }
        tasks.update { it + fresh }
        persist()
        startService(app)
        kick(app)
    }

    private fun runTask(app: Context, t: DownloadTask) {
        if (t.id in cancelled) {
            update(t.id) { it.copy(state = TaskState.CANCELLED) }
            return
        }
        val token = CancelToken()
        tokens[t.id] = token
        update(t.id) { it.copy(state = TaskState.RUNNING, message = "Starting…", progress = 0f) }
        try {
            val msg = Engine.download(app, t, token) { p, eta, done, total ->
                update(t.id) {
                    it.copy(
                        progress = p.coerceIn(0f, 1f),
                        etaSec = eta,
                        doneBytes = done,
                        totalBytes = total,
                        message = if (p >= 0.94f) "Merging / adding artwork…" else "",
                    )
                }
            }
            val uri = Engine.savedUris.remove(t.id) ?: ""
            Origins.put(uri, t)
            update(t.id) { it.copy(state = TaskState.DONE, progress = 1f, message = msg, fileUri = uri) }
        } catch (e: Throwable) {
            if (t.id in cancelled || token.cancelled) {
                update(t.id) { it.copy(state = TaskState.CANCELLED, message = "Cancelled") }
            } else {
                val m = e.message?.lines()?.firstOrNull { it.isNotBlank() } ?: e.javaClass.simpleName
                val report = (e as? DownloadFailed)?.details
                    ?: ("YTGrab $APP_VERSION | ${e.javaClass.simpleName}: ${e.message}\nVideo: ${t.item.url}")
                update(t.id) { it.copy(state = TaskState.FAILED, message = m, details = report) }
            }
        } finally {
            tokens.remove(t.id)
        }
    }

    /** A download that is waiting, running or paused. */
    fun isActive(t: DownloadTask) =
        t.state == TaskState.QUEUED || t.state == TaskState.RUNNING || t.state == TaskState.PAUSED

    fun cancel(id: String) {
        cancelled.add(id)
        val token = tokens[id]
        token?.cancel()
        val t = tasks.value.firstOrNull { it.id == id } ?: return
        // not started yet (waiting, or paused while waiting): nothing is running that could stop by itself
        if (t.state == TaskState.QUEUED || (t.state == TaskState.PAUSED && token == null)) {
            update(id) { it.copy(state = TaskState.CANCELLED, message = "Cancelled") }
        }
    }

    /** Cancels everything that is waiting, running or paused. Returns how many were cancelled. */
    fun cancelAll(): Int {
        val ids = tasks.value.filter { isActive(it) }.map { it.id }
        ids.forEach { cancel(it) }
        return ids.size
    }

    /** A running download stops where it is (and keeps its place); a waiting one leaves the line. */
    fun pause(id: String) {
        val t = tasks.value.firstOrNull { it.id == id } ?: return
        when (t.state) {
            TaskState.RUNNING -> {
                tokens[id]?.pause()
                update(id) { it.copy(state = TaskState.PAUSED, message = "Paused") }
            }
            TaskState.QUEUED -> {
                update(id) { it.copy(state = TaskState.PAUSED, message = "Paused", progress = 0f) }
            }
            else -> Unit
        }
    }

    fun resume(ctx: Context, id: String) {
        val app = ctx.applicationContext
        val t = tasks.value.firstOrNull { it.id == id } ?: return
        if (t.state != TaskState.PAUSED) return
        val token = tokens[id]
        if (token != null) {
            // it never stopped running, only waiting: let it carry on
            update(id) { it.copy(state = TaskState.RUNNING, message = "") }
            token.resume()
        } else {
            update(id) { it.copy(state = TaskState.QUEUED, message = "") }
            startService(app)
            kick(app)
        }
    }

    fun retry(ctx: Context, id: String) {
        val app = ctx.applicationContext
        val t = tasks.value.firstOrNull { it.id == id } ?: return
        cancelled.remove(id)
        update(id) { it.copy(state = TaskState.QUEUED, progress = 0f, message = "") }
        startService(app)
        kick(app)
    }

    /** Removes one task and hands back its place and the task, so the caller can offer Undo. */
    fun remove(id: String): Pair<Int, DownloadTask>? {
        val at = tasks.value.indexOfFirst { it.id == id }
        if (at < 0) return null
        val gone = tasks.value[at]
        tasks.update { l -> l.filterNot { it.id == id } }
        persist()
        return at to gone
    }

    /** Puts a removed task back at its old place. */
    fun restore(at: Int, t: DownloadTask) {
        if (tasks.value.any { it.id == t.id }) return
        tasks.update { l -> l.toMutableList().also { it.add(at.coerceIn(0, it.size), t) } }
        persist()
    }

    private var lastCleared: List<DownloadTask> = emptyList()

    /** Brings back what the last Clear removed (for the Undo button). */
    fun undoClear() {
        val have = tasks.value.map { it.id }.toSet()
        val back = lastCleared.filter { it.id !in have }
        if (back.isEmpty()) return
        tasks.update { it + back }
        persist()
    }

    /** kind: "all", "finished" (done) or "unfinished" (failed / cancelled). Running and queued ones are never removed. */
    fun clear(kind: String): Int {
        val gone = tasks.value.filter {
            !isActive(it) && when (kind) {
                "finished" -> it.state == TaskState.DONE
                "unfinished" -> it.state != TaskState.DONE
                else -> true
            }
        }
        if (gone.isEmpty()) return 0
        lastCleared = gone
        val ids = gone.map { it.id }.toSet()
        tasks.update { l -> l.filterNot { it.id in ids } }
        persist()
        return gone.size
    }
}
