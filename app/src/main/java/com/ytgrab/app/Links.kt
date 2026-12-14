package com.ytgrab.app

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Finds a YouTube link inside any pasted or shared text and turns it into one clean, standard link. */
object Links {
    private val rx = Regex(
        "(?i)(?:https?://)?(?:[a-z0-9-]+\\.)*(?:youtube\\.com|youtube-nocookie\\.com|youtu\\.be)(?:[/?#][^\\s]*)?"
    )
    private val idRx = Regex("^[A-Za-z0-9_-]{11}$")

    /** True for a channel / user link (the app does not load those, see Engine.search). */
    fun isChannel(url: String): Boolean =
        Regex("youtube\\.com/(@|channel/|c/|user/)", RegexOption.IGNORE_CASE).containsMatchIn(url)

    /** The first YouTube video or playlist link in [text] (with or without https://), or null. */
    fun extract(text: String): String? {
        for (m in rx.findAll(text)) {
            val raw = m.value.trimEnd(')', ']', '}', '>', ',', '.', ';', '!', '"', '\'', '*')
            val withScheme = if (raw.startsWith("http", ignoreCase = true)) raw else "https://$raw"
            val u = withScheme.toHttpUrlOrNull() ?: continue
            val host = u.host.lowercase()
            val segs = u.pathSegments.filter { it.isNotEmpty() }
            val watch = { id: String -> "https://www.youtube.com/watch?v=$id" }
            if (host == "youtu.be" || host.endsWith(".youtu.be")) {
                val id = segs.firstOrNull() ?: continue
                if (idRx.matches(id)) return watch(id)
                continue
            }
            val first = segs.firstOrNull()?.lowercase()
            when {
                first == "watch" -> {
                    val v = u.queryParameter("v")
                    if (v != null && idRx.matches(v)) return watch(v)
                    val list = u.queryParameter("list")
                    if (!list.isNullOrBlank()) return "https://www.youtube.com/playlist?list=$list"
                }
                first == "shorts" || first == "live" || first == "embed" || first == "v" -> {
                    val id = segs.getOrNull(1)
                    if (id != null && idRx.matches(id)) return watch(id)
                }
                first == "playlist" -> {
                    val list = u.queryParameter("list")
                    if (!list.isNullOrBlank()) return "https://www.youtube.com/playlist?list=$list"
                }
                first != null && (first.startsWith("@") || first == "channel" || first == "c" || first == "user") ->
                    return "https://www.youtube.com/" + segs.joinToString("/")
            }
        }
        return null
    }
}
