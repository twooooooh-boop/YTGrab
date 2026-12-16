@file:OptIn(ExperimentalMaterial3Api::class)

package com.ytgrab.app

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage

private fun defaultsLabel(): String =
    if (Prefs.mode == Mode.VIDEO) "video · " + (if (Prefs.videoHeight == 0) "Best" else "${Prefs.videoHeight}p")
    else "audio · " + (if (Prefs.audioBitrate == "Best") "Best" else "${Prefs.audioBitrate} kbps")

/** One line in the panel: round icon, text, optional remove (x) and "put this in the box" (arrow). */
@Composable
private fun PanelRow(
    leading: @Composable () -> Unit,
    text: String,
    onFill: (() -> Unit)?,
    onRemove: (() -> Unit)?,
    onPick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onPick).padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) { leading() }
        Text(
            text,
            Modifier.weight(1f).padding(horizontal = 14.dp),
            maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge,
        )
        if (onRemove != null) {
            IconButton(onClick = onRemove) {
                Icon(Icons.Default.Close, "Remove", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (onFill != null) {
            IconButton(onClick = onFill) { Text("↖", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun PanelDivider() {
    HorizontalDivider(
        Modifier.padding(start = 68.dp, end = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
    )
}

/** The floating card that holds recents / suggestions. */
@Composable
private fun PanelCard(title: String, trailing: @Composable (() -> Unit)? = null, content: @Composable () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
    ) {
        Column(Modifier.padding(top = 12.dp, bottom = 8.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                trailing?.invoke()
            }
            content()
        }
    }
}

/** Shown while the search box is focused: recent searches when it is empty, YouTube's suggestions while typing. */
@Composable
private fun SuggestionPanel(onPick: () -> Unit) {
    val q = SearchState.query.trim()
    var confirmClear by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        if (confirmClear) {
            ConfirmDialog(
                title = "Clear recent searches?",
                text = "Your list of recent searches will be emptied.",
                confirmLabel = "Clear",
                onConfirm = { Prefs.clearHistory() },
                onDismiss = { confirmClear = false },
            )
        }
        if (q.isEmpty()) {
            if (Prefs.saveHistory && Prefs.history.isNotEmpty()) {
                PanelCard(
                    "Recent searches",
                    trailing = { TextButton(onClick = { confirmClear = true }) { Text("Clear all") } },
                ) {
                    Prefs.history.forEachIndexed { i, h ->
                        if (i > 0) PanelDivider()
                        PanelRow(
                            leading = { Text("🕘", style = MaterialTheme.typography.bodyMedium) },
                            text = h,
                            onFill = { SearchState.onQueryChanged(h) },
                            onRemove = { Prefs.removeHistory(h) },
                        ) { SearchState.onQueryChanged(h); onPick() }
                    }
                }
            } else {
                EmptyState("⌨️", "Start typing", "YouTube suggestions will show up here as you type.")
            }
        } else {
            val hist = if (Prefs.saveHistory)
                Prefs.history.filter { it.contains(q, ignoreCase = true) && !it.equals(q, ignoreCase = true) }.take(3)
            else emptyList()
            val list = SearchState.suggestions.filterNot { x ->
                x.equals(q, ignoreCase = true) || hist.any { it.equals(x, ignoreCase = true) }
            }
            PanelCard("Suggestions") {
                PanelRow(
                    leading = { Icon(Icons.Default.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) },
                    text = q, onFill = null, onRemove = null,
                ) { onPick() }
                hist.forEach { h ->
                    PanelDivider()
                    PanelRow(
                        leading = { Text("🕘", style = MaterialTheme.typography.bodyMedium) },
                        text = h,
                        onFill = { SearchState.onQueryChanged(h) },
                        onRemove = { Prefs.removeHistory(h) },
                    ) { SearchState.onQueryChanged(h); onPick() }
                }
                list.forEach { sug ->
                    PanelDivider()
                    PanelRow(
                        leading = { Icon(Icons.Default.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        text = sug,
                        onFill = { SearchState.onQueryChanged(sug) },
                        onRemove = null,
                    ) { SearchState.onQueryChanged(sug); onPick() }
                }
            }
        }
    }
}

@Composable
private fun NoteCard(text: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text, Modifier.weight(1f).padding(vertical = 6.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action) }
        }
    }
}

@Composable
fun SearchScreen(listState: LazyListState) {
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    val ready by Engine.ready.collectAsStateWithLifecycle()
    val status by Engine.status.collectAsStateWithLifecycle()
    val go = { focus.clearFocus(); SearchState.search() }
    var sheetOpen by remember { mutableStateOf(false) }   // the playlist download sheet

    // a new search starts at the top; coming back to this tab keeps your place
    LaunchedEffect(SearchState.scrollTop) {
        if (SearchState.scrollTop) {
            listState.scrollToItem(0)
            SearchState.scrollTop = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("YTGrab", "Search or paste a YouTube link")

        TextField(
            value = SearchState.query,
            onValueChange = { SearchState.onQueryChanged(it) },
            placeholder = { Text("Song, video, or link") },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
                errorIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).onFocusChanged { SearchState.focused = it.isFocused },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                if (SearchState.query.isNotEmpty()) {
                    IconButton(onClick = { SearchState.onQueryChanged("") }) { Icon(Icons.Default.Close, "Clear") }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { go() }),
        )

        if (!ready) {
            Text(
                status,
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(10.dp))

        val results = SearchState.results
        when {
            SearchState.focused -> SuggestionPanel { go() }
            SearchState.loading -> Column(
                Modifier.fillMaxWidth().padding(40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator()
                Text("Searching…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            results.isNotEmpty() -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (SearchState.playlist != null) item { PlaylistHeader() }
                    SearchState.corrected?.let { c -> item { NoteCard("Showing results for “$c”") } }
                    SearchState.didYouMean?.let { d ->
                        item { NoteCard("Did you mean “$d”?", "Search") { SearchState.onQueryChanged(d); SearchState.search() } }
                    }
                    if (results.size > 1 && SearchState.playlist == null) {
                        item {
                            FilledTonalButton(
                                onClick = {
                                    DownloadCenter.enqueue(ctx, results, Prefs.options())
                                    Toast.makeText(ctx, "Added ${results.size} to queue", Toast.LENGTH_SHORT).show()
                                    if (Prefs.openQueueAfterAdd) Nav.tab = 1
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) { Text("Download all ${results.size}  ·  ${defaultsLabel()}") }
                        }
                    }
                    items(results) { r ->
                        if (SearchState.playlist != null) {
                            ResultRow(r, picked = r.url in SearchState.picked, onPick = { SearchState.togglePick(r.url) })
                        } else {
                            ResultRow(r)
                        }
                    }
                    if (SearchState.hasMore) {
                        item {
                            LaunchedEffect(results.size) { SearchState.loadMore() }
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                if (SearchState.loadingMore) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                                else TextButton(onClick = { SearchState.loadMore() }) { Text("Load more") }
                            }
                        }
                    }
                }
                if (SearchState.playlist != null) {
                    PlaylistBar { sheetOpen = true }
                    if (sheetOpen) PlaylistSheet { sheetOpen = false }
                }
            }
            SearchState.error != null -> {
                AppCard(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Text(
                        SearchState.error ?: "",
                        Modifier.padding(18.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
            else -> {
                val clipText = LocalClipboardManager.current.getText()?.text
                val clipLink = clipText?.let {
                    Links.extract(it)
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (clipLink != null && !Links.isChannel(clipLink) && SearchState.query.isBlank()) {
                        NoteCard("YouTube link in your clipboard", "Open") { SearchState.openLink(clipLink) }
                    }
                    EmptyState("🔎", "Find something to download", "Type a name, or paste a video or playlist link, then tap a result to choose video or audio and a quality.")
                }
            }
        }
    }
}

@Composable
private fun ModeButton(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    if (selected) Button(onClick = onClick, modifier = modifier) { Text(label) }
    else OutlinedButton(onClick = onClick, modifier = modifier) { Text(label) }
}

@Composable
fun ResultRow(item: SearchItem, picked: Boolean? = null, onPick: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val expanded = UiState.expandedUrl == item.url
    var mode by rememberSaveable(item.url) { mutableStateOf(Prefs.mode) }
    var height by rememberSaveable(item.url) { mutableStateOf(Prefs.videoHeight) }
    var aBr by rememberSaveable(item.url) { mutableStateOf(Prefs.audioBitrate) }
    val qOpen = UiState.qOpenUrl == item.url
    var attempt by remember(item.url) { mutableIntStateOf(0) }
    var opts by remember(item.url) { mutableStateOf(StreamCache.get(item.url)?.let { buildOptions(it) }) }
    var loading by remember(item.url) { mutableStateOf(false) }
    var error by remember(item.url) { mutableStateOf<String?>(null) }
    val chevron by animateFloatAsState(if (expanded) 180f else 0f, tween(260, easing = FastOutSlowInEasing), label = "chevron")

    LaunchedEffect(expanded, attempt) {
        if (expanded && opts == null && !loading) {
            loading = true
            error = null
            try {
                val o = buildOptions(Engine.streamInfo(item.url))
                opts = o
                if (height != 0) height = pickVideo(o, height)?.height ?: 0
                if (aBr != "Best") aBr = pickAudio(o, aBr)?.kbps?.toString() ?: "Best"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = e.message?.lines()?.firstOrNull { it.isNotBlank() } ?: "Could not load formats"
            } finally {
                loading = false
            }
        }
    }

    val o = opts
    val selVideo = o?.let { pickVideo(it, height) }
    val selAudio = o?.let { pickAudio(it, aBr) }
    val selBytes = (if (mode == Mode.VIDEO) selVideo?.bytes else selAudio?.bytes) ?: 0L
    val selTitle = if (mode == Mode.VIDEO) {
        (if (height == 0) "Best" + (selVideo?.let { " · ${it.height}p" } ?: "") else "${height}p") +
            (if (selVideo?.webm == true) " · WebM" else "")
    } else {
        if (aBr == "Best") "Best" + (selAudio?.let { " · ${it.kbps} kbps" } ?: "") else "$aBr kbps"
    }
    val choices = if (mode == Mode.VIDEO) videoChoices(o) else audioChoices(o)
    val currentKey = if (mode == Mode.VIDEO) height.toString() else aBr

    AppCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable {
                UiState.expandedUrl = if (expanded) null else item.url
                UiState.qOpenUrl = null
            }.padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (picked != null) {
                Checkbox(checked = picked, onCheckedChange = { onPick?.invoke() })
            }
            if (Prefs.showThumbs) {
                Box(
                    Modifier.width(128.dp).height(72.dp).clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .clickable {
                            Playback.open(ctx, item, mode, if (height in 1 until Prefs.playHeight) height else 0)
                        },
                ) {
                    AsyncImage(
                        model = item.thumb,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        Modifier.align(Alignment.Center).size(34.dp).clip(CircleShape).background(Color(0x99000000)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.PlayArrow, null, Modifier.size(22.dp), tint = Color.White)
                    }
                    val watched = WatchHistory.progressOf(item.url)
                    if (item.durationSec > 0) {
                        Text(
                            fmtDur(item.durationSec),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = if (watched > 0.01f) 10.dp else 6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xCC000000))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    // red bar: how much of it you already watched
                    if (watched > 0.01f) {
                        Box(
                            Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp)
                                .background(Color(0x66FFFFFF)),
                        ) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(watched).background(Color(0xFFFF0000)))
                        }
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    item.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    listOf(item.channel, if (!Prefs.showThumbs) fmtDur(item.durationSec) else "").filter { it.isNotBlank() }.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (expanded) "Hide options" else "Download options",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Icon(
                        Icons.Default.KeyboardArrowDown, null,
                        Modifier.size(18.dp).rotate(chevron),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(280, easing = FastOutSlowInEasing)) + fadeIn(tween(200)),
            exit = shrinkVertically(tween(220, easing = FastOutSlowInEasing)) + fadeOut(tween(120)),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ModeButton("🎬  Video", mode == Mode.VIDEO, Modifier.weight(1f)) { mode = Mode.VIDEO; UiState.qOpenUrl = null }
                    ModeButton("🎵  Audio", mode == Mode.AUDIO, Modifier.weight(1f)) { mode = Mode.AUDIO; UiState.qOpenUrl = null }
                }

                // quality "button" that opens a vertical list
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    Column(Modifier.animateContentSize(tween(240, easing = FastOutSlowInEasing))) {
                        Row(
                            Modifier.fillMaxWidth().clickable { UiState.qOpenUrl = if (qOpen) null else item.url }.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Quality", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(selTitle, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    when {
                                        loading -> "Reading sizes…"
                                        selBytes > 0 -> fmtSize(selBytes)
                                        else -> "Tap to see sizes"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (loading) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(
                                    Icons.Default.KeyboardArrowDown, null,
                                    Modifier.rotate(if (qOpen) 180f else 0f),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        if (qOpen) {
                            if (choices.isEmpty()) {
                                Text(
                                    error?.let { "Could not load formats: $it" } ?: "Loading formats…",
                                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (error != null) {
                                    TextButton(
                                        onClick = { opts = null; attempt++ },
                                        modifier = Modifier.padding(start = 6.dp),
                                    ) { Text("Try again") }
                                }
                            }
                            choices.forEach { c ->
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clickable {
                                            if (mode == Mode.VIDEO) height = c.key.toIntOrNull() ?: 0 else aBr = c.key
                                            UiState.qOpenUrl = null
                                        }
                                        .padding(horizontal = 10.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(selected = c.key == currentKey, onClick = null, modifier = Modifier.padding(8.dp))
                                    Column(Modifier.padding(vertical = 6.dp)) {
                                        Text(c.title, style = MaterialTheme.typography.bodyLarge)
                                        Text(c.sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                }

                if (error != null && !qOpen) {
                    Text(
                        "Could not read sizes. You can still download; it will use the best match.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Button(
                    onClick = {
                        DownloadCenter.enqueue(
                            ctx, listOf(item),
                            Prefs.options().copy(mode = mode, videoHeight = height, audioBitrate = aBr),
                        )
                        Toast.makeText(ctx, "Added to queue", Toast.LENGTH_SHORT).show()
                        if (Prefs.closeAfterAdd) { UiState.expandedUrl = null; UiState.qOpenUrl = null }
                        if (Prefs.openQueueAfterAdd) Nav.tab = 1
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Text(
                        (if (mode == Mode.VIDEO) "⬇  Download video" else "⬇  Download audio") +
                            (if (selBytes > 0) "  ·  ${fmtSize(selBytes)}" else "")
                    )
                }
            }
        }
    }
}
