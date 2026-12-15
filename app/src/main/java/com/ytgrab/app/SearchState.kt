package com.ytgrab.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** App-level search state so results survive tab switches. */
object SearchState {
    var query by mutableStateOf("")
    var results by mutableStateOf<List<SearchItem>>(emptyList())
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var suggestions by mutableStateOf<List<String>>(emptyList())
    var focused by mutableStateOf(false)
    var corrected by mutableStateOf<String?>(null)
    var didYouMean by mutableStateOf<String?>(null)
    var hasMore by mutableStateOf(false)
    var loadingMore by mutableStateOf(false)

    /** Set when a new search (or a clear) starts; the result list then jumps to the top once and resets this. */
    var scrollTop by mutableStateOf(false)

    // playlist mode: every page is loaded, each video has a tick, and one choice of type + quality covers the ticked ones
    var playlist by mutableStateOf<PlaylistMeta?>(null)
    var loadingAll by mutableStateOf(false)
    var picked by mutableStateOf<Set<String>>(emptySet())
    var plMode by mutableStateOf(Mode.VIDEO)
    var plHeight by mutableStateOf(1080)
    var plAudio by mutableStateOf("Best")

    private var moreToken: MoreToken? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var suggestJob: Job? = null
    private var allJob: Job? = null

    /** Called on every keystroke: updates the text and asks YouTube for suggestions (after a short pause). */
    fun onQueryChanged(q: String) {
        query = q
        suggestJob?.cancel()
        val t = q.trim()
        if (t.isEmpty() || Links.extract(t) != null || t.startsWith("http")) {
            suggestions = emptyList()
            return
        }
        suggestJob = scope.launch {
            delay(150)
            val list = withContext(Dispatchers.IO) { runCatching { Engine.suggest(t) }.getOrDefault(emptyList()) }
            if (query.trim() == t) suggestions = list
        }
    }

    /** A link that came from outside the app: wait for the engine, then open it. */
    fun openLink(url: String) {
        query = Links.extract(url) ?: url
        suggestions = emptyList()
        scope.launch {
            withTimeoutOrNull(25_000) { Engine.ready.first { it } }
            loading = false
            search()
        }
    }

    /**
     * A link from another app that should start playing right away.
     * A single video goes straight to the player; anything else (playlist, channel,
     * or a failure) falls back to the normal results page.
     */
    fun playLink(ctx: Context, url: String) {
        val clean = Links.extract(url) ?: url
        query = clean
        suggestions = emptyList()
        loading = true
        scope.launch {
            withTimeoutOrNull(25_000) { Engine.ready.first { it } }
            try {
                val page = Engine.search(clean)
                if (page.playlist == null && page.items.size == 1) {
                    loading = false
                    Playback.open(ctx, page.items[0])
                    return@launch
                }
            } catch (_: Throwable) {
            }
            loading = false
            search()
        }
    }

    /** Back from the results to the empty search page (the typed text stays so it can be edited). */
    fun clearResults() {
        scrollTop = true
        allJob?.cancel()
        loadingAll = false
        playlist = null
        picked = emptySet()
        results = emptyList()
        error = null
        corrected = null
        didYouMean = null
        hasMore = false
        moreToken = null
    }

    fun search() {
        val q = query.trim()
        if (q.isEmpty() || loading) return
        suggestJob?.cancel()
        Prefs.addHistory(q)
        scrollTop = true
        allJob?.cancel()
        loadingAll = false
        playlist = null
        picked = emptySet()
        loading = true
        error = null
        scope.launch {
            try {
                val page = Engine.search(q)
                results = page.items
                playlist = page.playlist
                if (page.playlist != null) {
                    plMode = Prefs.mode
                    plHeight = Prefs.videoHeight
                    plAudio = Prefs.audioBitrate
                    picked = if (Prefs.playlistTickAll) page.items.map { it.url }.toSet() else emptySet()
                }
                if (page.items.size == 1 && Links.extract(q) != null) UiState.expandedUrl = page.items[0].url
                corrected = page.corrected
                didYouMean = page.didYouMean
                moreToken = page.more
                hasMore = page.more != null
                if (page.playlist != null && page.more != null) loadRestOfPlaylist()
                if (results.isEmpty()) error = "No results. Try different words."
                else if (page.playlist == null) Engine.prefetch(page.items.take(3).map { it.url })
            } catch (e: Throwable) {
                results = emptyList()
                corrected = null
                didYouMean = null
                hasMore = false
                moreToken = null
                error = e.message?.lines()?.lastOrNull { it.isNotBlank() } ?: "Search failed"
            }
            loading = false
        }
    }

    /** Adds videos that are not in the list yet (and ticks them when playlists start ticked). Returns how many were new. */
    private fun addItems(items: List<SearchItem>): Int {
        val known = results.map { it.url }.toHashSet()
        val fresh = items.filter { it.url !in known }
        if (fresh.isEmpty()) return 0
        results = results + fresh
        if (playlist != null && Prefs.playlistTickAll) picked = picked + fresh.map { it.url }
        return fresh.size
    }

    /** A playlist is read to the very end, page after page, so the count and the ticks cover every video. */
    private fun loadRestOfPlaylist() {
        allJob?.cancel()
        loadingAll = true
        hasMore = false
        allJob = scope.launch {
            try {
                var guard = 0
                while (guard++ < 300) {
                    val tok = moreToken ?: break
                    val p = Engine.searchMore(tok)
                    addItems(p.items)
                    moreToken = p.more
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                // keep what was loaded; "Load more" can try the rest again
                hasMore = moreToken != null
            } finally {
                loadingAll = false
            }
        }
    }

    // ---- playlist ticks

    fun togglePick(url: String) {
        picked = if (url in picked) picked - url else picked + url
    }

    fun pickAll() {
        picked = results.map { it.url }.toSet()
    }

    fun pickNone() {
        picked = emptySet()
    }

    fun pickedItems(): List<SearchItem> = results.filter { it.url in picked }

    /** Queues every ticked video with the type and quality chosen in the download sheet. */
    fun downloadPicked(ctx: android.content.Context): Int {
        val items = pickedItems()
        if (items.isEmpty()) return 0
        DownloadCenter.enqueue(
            ctx, items,
            Prefs.options().copy(mode = plMode, videoHeight = plHeight, audioBitrate = plAudio),
        )
        return items.size
    }

    /** Loads the next page and adds only videos that are not already in the list. */
    fun loadMore() {
        val tok = moreToken ?: return
        if (loadingMore || loading) return
        loadingMore = true
        scope.launch {
            var again = false
            try {
                val p = Engine.searchMore(tok)
                val added = addItems(p.items)
                moreToken = p.more
                hasMore = p.more != null
                again = added == 0 && p.more != null
            } catch (e: Throwable) {
                moreToken = null
                hasMore = false
            }
            loadingMore = false
            if (again) loadMore()
        }
    }
}
