@file:OptIn(ExperimentalMaterial3Api::class)

package com.ytgrab.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

// ---------------------------------------------------------------- one setting = one row

/**
 * A single setting. Every row has its own id, a title and some search words, so the search box can find it
 * and the list can scroll straight to it. [desc] is the small grey text (also shown in search results).
 */
private class SRow(
    val id: String,
    val section: String,
    val title: String,
    val desc: String,
    val keywords: String,
    val content: @Composable () -> Unit,
)

/** What the list really holds: a group heading or a row (with its place in the group, for the round corners). */
private class FlatItem(val key: String, val section: String, val row: SRow?, val pos: Int, val count: Int)

private fun switchRow(
    id: String, section: String, title: String, desc: String, keywords: String = "",
    checked: () -> Boolean, onChange: (Boolean) -> Unit,
) = SRow(id, section, title, desc, keywords) { SwitchRow(title, desc, checked(), onChange) }

private fun <T> dropdownRow(
    id: String, section: String, title: String, desc: String?, keywords: String = "",
    options: List<T>, selected: () -> T, label: (T) -> String, onSelect: (T) -> Unit,
) = SRow(id, section, title, desc.orEmpty(), keywords) { DropdownRow(title, desc, options, selected(), label, onSelect) }

private fun <T> segmentRow(
    id: String, section: String, title: String, desc: String?, keywords: String = "",
    options: List<T>, selected: () -> T, label: (T) -> String, onSelect: (T) -> Unit,
) = SRow(id, section, title, desc.orEmpty(), keywords) { SegmentRow(title, desc, options, selected(), label, onSelect) }

private fun sliderRow(
    id: String, section: String, title: String, desc: String?, keywords: String = "",
    range: IntRange, value: () -> Int, onChange: (Int) -> Unit,
) = SRow(id, section, title, desc.orEmpty(), keywords) { SliderRow(title, desc, value(), range, onChange) }

private fun secondsRow(
    id: String, section: String, title: String, desc: String, keywords: String = "",
    value: () -> Int, onChange: (Int) -> Unit,
) = SRow(id, section, title, desc, keywords) { SecondsRow(title, desc, value(), onChange) }

// ---------------------------------------------------------------- building blocks

@Composable
private fun TitleBlock(title: String, subtitle: String?) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall)
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(1f)) { TitleBlock(title, subtitle) }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun <T> DropdownRow(
    title: String, subtitle: String?, options: List<T>, selected: T,
    label: (T) -> String, onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(1f)) { TitleBlock(title, subtitle) }
        Box {
            OutlinedButton(onClick = { open = true }) { Text(label(selected) + "  ▾") }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { o ->
                    DropdownMenuItem(text = { Text(label(o)) }, onClick = { onSelect(o); open = false })
                }
            }
        }
    }
}

@Composable
private fun <T> SegmentRow(
    title: String, subtitle: String?, options: List<T>, selected: T,
    label: (T) -> String, onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TitleBlock(title, subtitle)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, o ->
                SegmentedButton(
                    selected = o == selected,
                    onClick = { onSelect(o) },
                    shape = SegmentedButtonDefaults.itemShape(index = i, count = options.size),
                ) { Text(label(o)) }
            }
        }
    }
}

/** A number box for seconds (1 to 3600). Only valid values are saved. */
@Composable
private fun SecondsRow(title: String, subtitle: String, value: Int, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    val bad = text.toIntOrNull()?.let { it !in 1..3600 } ?: true
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TitleBlock(title, subtitle)
        OutlinedTextField(
            value = text,
            onValueChange = { t ->
                text = t.filter { it.isDigit() }.take(4)
                val v = text.toIntOrNull()
                if (v != null && v in 1..3600) onChange(v)
            },
            singleLine = true,
            isError = bad,
            shape = RoundedCornerShape(16.dp),
            suffix = { Text("seconds") },
            supportingText = { if (bad) Text("Enter a number from 1 to 3600") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SliderRow(title: String, subtitle: String?, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Column {
        TitleBlock("$title: $value", subtitle)
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last - range.first - 1).coerceAtLeast(0),
        )
    }
}

/** The card behind one row. Neighbours in a group touch with tiny corners; the group ends have big ones. */
@Composable
private fun RowCard(shape: Shape, highlighted: Boolean, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val fill by animateColorAsState(
        if (highlighted) cs.primaryContainer else cs.surfaceContainerLow,
        tween(if (highlighted) 350 else 700), label = "rowFill",
    )
    val edge by animateColorAsState(
        if (highlighted) cs.primary else cs.outlineVariant.copy(alpha = 0.35f),
        tween(if (highlighted) 350 else 700), label = "rowEdge",
    )
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = shape,
        color = fill,
        border = BorderStroke(1.5.dp, edge),
    ) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) { content() }
    }
}

private fun groupShape(i: Int, n: Int): Shape {
    val top = if (i == 0) 24.dp else 6.dp
    val bottom = if (i == n - 1) 24.dp else 6.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomEnd = bottom, bottomStart = bottom)
}

private fun sectionEmoji(section: String): String = when (section) {
    "Appearance" -> "🎨"
    "Search" -> "🔎"
    "Player" -> "▶️"
    "Playlists" -> "🎞️"
    "Download defaults" -> "⬇️"
    "Speed & network" -> "⚡"
    "Artwork & tags" -> "🖼️"
    "Files" -> "📁"
    "Behaviour" -> "🎛️"
    "Backup & restore" -> "💾"
    else -> "ℹ️"
}

/** [text] with every searched word marked, so you see why a result matched. */
private fun highlightMatches(text: String, tokens: List<String>, mark: Color): AnnotatedString = buildAnnotatedString {
    val lower = text.lowercase()
    if (lower.length != text.length) {
        append(text)
        return@buildAnnotatedString
    }
    val marks = BooleanArray(text.length)
    for (t in tokens) {
        var from = 0
        while (true) {
            val i = lower.indexOf(t, from)
            if (i < 0) break
            for (k in i until minOf(i + t.length, text.length)) marks[k] = true
            from = i + t.length
        }
    }
    var k = 0
    while (k < text.length) {
        val on = marks[k]
        var e = k
        while (e < text.length && marks[e] == on) e++
        val piece = text.substring(k, e)
        if (on) withStyle(SpanStyle(background = mark, fontWeight = FontWeight.Bold)) { append(piece) } else append(piece)
        k = e
    }
}

// ---------------------------------------------------------------- theme: live preview and colour grid

private class Sw(val id: String, val name: String, val color: Color?)

@Composable
private fun Swatch(sw: Sw, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scale by animateFloatAsState(if (selected) 1.1f else 1f, tween(220), label = "swatchScale")
    val ring by animateDpAsState(if (selected) 3.dp else 0.dp, tween(220), label = "swatchRing")
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val fill = if (sw.color != null) Modifier.background(sw.color, CircleShape)
        else Modifier.background(
            Brush.linearGradient(listOf(Color(0xFF6750A4), Color(0xFF00BFA5), Color(0xFFFF8A65))),
            CircleShape,
        )
        Box(
            Modifier.size(46.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .then(fill)
                .then(if (ring.value > 0.1f) Modifier.border(ring, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Text("✓", color = Color.White, fontWeight = FontWeight.Bold)
        }
        Text(sw.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ThemeGrid() {
    val all = buildList<Sw> {
        if (Build.VERSION.SDK_INT >= 31) add(Sw("dynamic", "Material You", null))
        PALETTES.forEach { add(Sw(it.id, it.name, it.seed)) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        TitleBlock("Theme", "Tap a colour. The whole app changes smoothly.")
        Spacer(Modifier.height(6.dp))
        all.chunked(4).forEach { rowItems ->
            Row(Modifier.fillMaxWidth()) {
                rowItems.forEach { s ->
                    Swatch(s, Prefs.themeId == s.id, Modifier.weight(1f)) { Prefs.themeId = s.id; Prefs.save() }
                }
                repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** A tiny copy of the app that always shows the colours you have picked right now. */
@Composable
private fun ThemePreview() {
    val cs = MaterialTheme.colorScheme
    val name = PALETTES.firstOrNull { it.id == Prefs.themeId }?.name ?: "Material You"
    val mode = Prefs.appearance.replaceFirstChar { it.uppercase() }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                TitleBlock("Live preview", "$name · $mode" + if (Prefs.amoled) " · AMOLED" else "")
            }
        }
        val frame = RoundedCornerShape(26.dp)
        Column(
            Modifier.fillMaxWidth().clip(frame).background(cs.background).border(1.5.dp, cs.outline.copy(alpha = 0.5f), frame).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("YTGrab", style = MaterialTheme.typography.titleLarge, color = cs.onBackground)
                    Text("Search or paste a link", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                IconBadge(size = 34.dp) { Icon(Icons.Default.Search, null, Modifier.size(18.dp)) }
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainerHigh).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.Search, null, Modifier.size(16.dp), tint = cs.onSurfaceVariant)
                Text("Song, video, or link", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            val card = RoundedCornerShape(20.dp)
            Row(
                Modifier.fillMaxWidth().clip(card).background(cs.surfaceContainerLow).border(1.dp, cs.outlineVariant.copy(alpha = 0.5f), card).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier.size(width = 84.dp, height = 48.dp).clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(listOf(cs.primary, cs.tertiary))),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.PlayArrow, null, Modifier.size(22.dp), tint = Color.White)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Your favourite song", style = MaterialTheme.typography.titleSmall, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Artist • 3:45", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Tag("Video", container = cs.primaryContainer, content = cs.onPrimaryContainer)
                        Tag("Audio")
                    }
                }
            }
            Box(
                Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(20.dp)).background(cs.primary),
                contentAlignment = Alignment.Center,
            ) { Text("Download", style = MaterialTheme.typography.labelLarge, color = cs.onPrimary) }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.surfaceContainer).padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.clip(RoundedCornerShape(14.dp)).background(cs.primaryContainer).padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Icon(Icons.Default.Search, null, Modifier.size(18.dp), tint = cs.onPrimaryContainer)
                }
                CompositionLocalProvider(LocalContentColor provides cs.onSurfaceVariant) {
                    DownloadIcon(20.dp)
                    ClockIcon(20.dp)
                    Icon(Icons.Default.Settings, null, Modifier.size(20.dp))
                }
            }
        }
    }
}

// ---------------------------------------------------------------- list of regions

private fun toast(ctx: android.content.Context, msg: String) = UndoToast.toast(ctx, msg)

private fun isIgnoringBattery(ctx: Context): Boolean = try {
    (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)
} catch (_: Throwable) {
    false
}

/** Off -> the system's "allow" dialog. On -> the list, so it can be turned off again. */
private fun openBatterySettings(ctx: Context, on: Boolean) {
    val list = Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    val ask = Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))
    try {
        ctx.startActivity(if (on) list else ask)
    } catch (_: Throwable) {
        try {
            ctx.startActivity(list)
        } catch (_: Throwable) {
            UndoToast.toast(ctx, "Could not open the battery settings.", ToastKind.ERROR)
        }
    }
}

private fun openLink(ctx: Context, url: String) {
    try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Throwable) {}
}

private val REGIONS = listOf(
    "auto" to "Auto (this phone)", "US" to "United States", "GB" to "United Kingdom", "IN" to "India",
    "BD" to "Bangladesh", "PK" to "Pakistan", "ID" to "Indonesia", "PH" to "Philippines", "BR" to "Brazil",
    "MX" to "Mexico", "DE" to "Germany", "FR" to "France", "ES" to "Spain", "IT" to "Italy", "TR" to "Türkiye",
    "SA" to "Saudi Arabia", "EG" to "Egypt", "NG" to "Nigeria", "ZA" to "South Africa", "JP" to "Japan",
    "KR" to "South Korea",
)

private fun regionLabel(code: String) = REGIONS.firstOrNull { it.first == code }?.second ?: code

// ---------------------------------------------------------------- screen

@Composable
fun SettingsScreen(listState: LazyListState) {
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val status by Engine.status.collectAsStateWithLifecycle()
    var confirmReset by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<Backup.Parsed?>(null) }
    val resultsList = androidx.compose.foundation.lazy.rememberLazyListState()
    var batteryOn by remember { mutableStateOf(isIgnoringBattery(ctx)) }
    val lifecycle = (ctx as? androidx.lifecycle.LifecycleOwner)?.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) batteryOn = isIgnoringBattery(ctx) }
        lifecycle?.addObserver(obs)
        onDispose { lifecycle?.removeObserver(obs) }
    }
    var confirmHistoryOff by remember { mutableStateOf(false) }

    var query by remember { mutableStateOf("") }
    var showResults by remember { mutableStateOf(true) }      // false right after a result was tapped, so the list shows
    var highlightId by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.openOutputStream(uri)!!.use { it.write(Backup.build().toString(2).toByteArray()) }
            }.onSuccess { UndoToast.toast(ctx, "Backup saved", ToastKind.SUCCESS) }
                .onFailure { UndoToast.toast(ctx, "Backup failed. Check the folder.", ToastKind.ERROR) }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                pendingRestore = Backup.parse(text)
            } catch (e: Backup.BackupException) {
                UndoToast.toast(ctx, e.message ?: "The file is damaged.", ToastKind.ERROR)
            } catch (e: Throwable) {
                UndoToast.toast(ctx, "Could not read the file.", ToastKind.ERROR)
            }
        }
    }

    // ---- every setting, in the order they are shown
    val rows: List<SRow> = listOf(
        SRow("theme_preview", "Appearance", "Theme preview", "See your colours live", "preview live colours look") { ThemePreview() },
        SRow("theme", "Appearance", "Theme", "Pick a colour style", "colour color palette material you dynamic accent") { ThemeGrid() },
        segmentRow(
            "mode", "Appearance", "Mode", "Follow the phone, or always light or dark", "dark light night system theme",
            listOf("system", "light", "dark"), { Prefs.appearance },
            { it.replaceFirstChar { c -> c.uppercase() } },
        ) { Prefs.appearance = it; Prefs.save() },
        switchRow(
            "amoled", "Appearance", "Pure black (AMOLED)", "Saves battery on OLED screens in dark mode", "black dark battery oled",
            { Prefs.amoled },
        ) { Prefs.amoled = it; Prefs.save() },
        switchRow(
            "thumbs", "Appearance", "Show thumbnails", "Turn off for a compact, text-only list", "images pictures compact list",
            { Prefs.showThumbs },
        ) { Prefs.showThumbs = it; Prefs.save() },

        dropdownRow(
            "region", "Search", "Search region", "Decides which videos YouTube puts first", "country location language",
            REGIONS.map { it.first }, { Prefs.searchRegion }, { regionLabel(it) },
        ) { Prefs.searchRegion = it; Prefs.save(); Engine.applyRegion() },
        switchRow(
            "autocorrect", "Search", "Fix typos and find more",
            "When few results come back, use YouTube's spelling hints and suggestions to look again", "spelling suggestions autocorrect",
            { Prefs.autoCorrect },
        ) { Prefs.autoCorrect = it; Prefs.save() },

        dropdownRow(
            "playheight", "Player", "Starting quality", "Lower uses less data when you preview a video", "resolution preview data",
            listOf(360, 480, 720, 1080), { Prefs.playHeight }, { "${it}p" },
        ) { Prefs.playHeight = it; Prefs.save() },
        switchRow(
            "autoplay", "Player", "Start playing right away", "Turn off to open the player paused", "autoplay pause",
            { Prefs.autoPlay },
        ) { Prefs.autoPlay = it; Prefs.save() },
        secondsRow(
            "doubletap", "Player", "Double-tap skip",
            "How far a double tap on the left or right side jumps. Keep tapping to add up.", "seek forward back gesture",
            { Prefs.doubleTapSeek },
        ) { Prefs.doubleTapSeek = it; Prefs.save() },
        switchRow(
            "loop", "Player", "Loop by default",
            "Repeat the current video or song when it ends. You can still change it in the player.", "repeat",
            { Prefs.loopDefault },
        ) { Prefs.loopDefault = it; Prefs.save() },
        dropdownRow(
            "sleep", "Player", "Sleep timer",
            "Starts by itself whenever you play something, then pauses playback when it runs out", "timer stop sleep minutes",
            SLEEP_CHOICES, { Prefs.sleepDefaultMin }, { sleepLabel(it) },
        ) { Prefs.sleepDefaultMin = it; Prefs.save() },
        secondsRow(
            "buttonseek", "Player", "Back / forward buttons",
            "How far the two skip buttons jump (also on the picture-in-picture window)", "skip seek pip buttons",
            { Prefs.buttonSeek },
        ) { Prefs.buttonSeek = it; Prefs.save() },

        switchRow(
            "tickall", "Playlists", "Tick all videos",
            "When a playlist opens, every video starts ticked. Turn off to start with none ticked and pick the ones you want.",
            "select checkbox all none",
            { Prefs.playlistTickAll },
        ) { Prefs.playlistTickAll = it; Prefs.save() },

        segmentRow(
            "defmode", "Download defaults", "Default type", "What a result starts on when you open it", "video audio mp3 music",
            listOf(Mode.VIDEO, Mode.AUDIO), { Prefs.mode },
            { if (it == Mode.VIDEO) "Video" else "Audio" },
        ) { Prefs.mode = it; Prefs.save() },
        dropdownRow(
            "defvideo", "Download defaults", "Default video quality", null, "resolution 1080p 720p 4k best",
            listOf(0, 2160, 1440, 1080, 720, 480, 360, 240, 144), { Prefs.videoHeight },
            { if (it == 0) "Best" else "${it}p" },
        ) { Prefs.videoHeight = it; Prefs.save() },
        dropdownRow(
            "defaudio", "Download defaults", "Default audio quality", null, "bitrate kbps best sound",
            listOf("Best", "256", "128", "48"), { Prefs.audioBitrate },
            { if (it == "Best") it else "$it kbps" },
        ) { Prefs.audioBitrate = it; Prefs.save() },
        segmentRow(
            "fallback", "Download defaults", "If that quality isn't available", "Never an error: the app always picks something",
            "missing closest lower best",
            listOf(true, false), { Prefs.fallbackBest },
            { if (it) "Use Best" else "Closest lower" },
        ) { Prefs.fallbackBest = it; Prefs.save() },

        SRow(
            "serial", "Speed & network", "Download order", "Downloads run one at a time, in the order you add them (a playlist goes first to last)",
            "serial queue order one at a time parallel sequence playlist",
        ) {
            TitleBlock("Download order", "Downloads run one at a time, in the order you add them. A playlist goes from its first video to its last. Nothing to set.")
        },
        sliderRow(
            "threads", "Speed & network", "Threads per file", "More threads can be faster on a good connection", "speed connections parallel fast",
            1..16, { Prefs.threads },
        ) { Prefs.threads = it; Prefs.save() },
        dropdownRow(
            "chunk", "Speed & network", "Chunk size", "Size of each parallel piece", "mb piece block",
            listOf(2, 4, 8), { Prefs.chunkMb }, { "$it MB" },
        ) { Prefs.chunkMb = it; Prefs.save() },
        switchRow(
            "wifi", "Speed & network", "Wi-Fi only", "Don't download on mobile data", "mobile data cellular network",
            { Prefs.wifiOnly },
        ) { Prefs.wifiOnly = it; Prefs.save() },

        switchRow(
            "artaudio", "Artwork & tags", "Artwork in audio files", "Embed the thumbnail as cover art in .m4a", "cover image thumbnail music",
            { Prefs.artAudio },
        ) { Prefs.artAudio = it; Prefs.save() },
        switchRow(
            "artvideo", "Artwork & tags", "Artwork in video files", "Embed the thumbnail as cover art in .mp4", "cover image thumbnail",
            { Prefs.artVideo },
        ) { Prefs.artVideo = it; Prefs.save() },
        switchRow(
            "square", "Artwork & tags", "Square covers for audio", "Crops the thumbnail to a square, like music apps expect", "crop cover",
            { Prefs.squareCover },
        ) { Prefs.squareCover = it; Prefs.save() },
        dropdownRow(
            "coverq", "Artwork & tags", "Cover quality", "Higher looks better but makes files a bit bigger", "jpeg size image",
            listOf(75, 85, 92, 100), { Prefs.coverQuality },
            {
                when (it) {
                    75 -> "Low"
                    85 -> "Medium"
                    92 -> "High"
                    else -> "Maximum"
                }
            },
        ) { Prefs.coverQuality = it; Prefs.save() },
        switchRow(
            "tags", "Artwork & tags", "Title & artist tags", "Writes the video title and channel into the file", "metadata id3 name artist",
            { Prefs.embedTags },
        ) { Prefs.embedTags = it; Prefs.save() },

        SRow("folder", "Files", "Folder name", "Where finished files are saved, inside Downloads", "directory location path save storage") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TitleBlock("Folder name", "Saved to Downloads/${Prefs.folder.ifBlank { "YTGrab" }}")
                OutlinedTextField(
                    value = Prefs.folder,
                    onValueChange = { Prefs.folder = Prefs.cleanFolder(it); Prefs.save() },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        dropdownRow(
            "names", "Files", "File names", "How downloaded files are named", "title artist template quality",
            listOf("title", "artist_title", "title_quality"), { Prefs.nameTemplate },
            {
                when (it) {
                    "artist_title" -> "Artist - Title"
                    "title_quality" -> "Title [quality]"
                    else -> "Title"
                }
            },
        ) { Prefs.nameTemplate = it; Prefs.save() },

        switchRow(
            "closeafter", "Behaviour", "Close the panel after adding", "Collapses the result once it is in the queue", "collapse queue",
            { Prefs.closeAfterAdd },
        ) { Prefs.closeAfterAdd = it; Prefs.save() },
        switchRow(
            "openqueue", "Behaviour", "Open the queue after adding", "Jump to the Downloads tab automatically", "queue downloads tab jump",
            { Prefs.openQueueAfterAdd },
        ) { Prefs.openQueueAfterAdd = it; Prefs.save() },
        switchRow(
            "remember", "Behaviour", "Remember searches", "Shows your recent searches on the Search tab", "history recent privacy",
            { Prefs.saveHistory },
        ) {
            if (it) {
                Prefs.saveHistory = true
                Prefs.save()
            } else if (Prefs.history.isEmpty()) {
                Prefs.saveHistory = false
                Prefs.save()
            } else {
                confirmHistoryOff = true
            }
        },

        SRow(
            "battery", "Behaviour", "Keep running in background", if (batteryOn) "On" else "Off. Tap to allow.",
            "battery background optimization doze kill stop downloads music notification",
        ) {
            Column(
                Modifier.fillMaxWidth().clickable { openBatterySettings(ctx, batteryOn) },
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TitleBlock("Keep running in background", if (batteryOn) "On" else "Off. Tap to allow.")
                Text(
                    "If your phone still stops the app, also set its battery to Unrestricted in system settings.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "dontkillmyapp.com", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { openLink(ctx, "https://dontkillmyapp.com") },
                )
            }
        },
        SRow(
            "backup", "Backup & restore", "Backup and restore", "Save your settings and history to a file, or load them from one", "export import file json transfer phone history",
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TitleBlock("Backup and restore", "Saves your settings and watch history to a file you can keep, share, or restore on another phone. Downloaded files are not included.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(onClick = { exportLauncher.launch(Backup.fileName()) }, modifier = Modifier.weight(1f)) { Text("Backup") }
                    OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }, modifier = Modifier.weight(1f)) { Text("Restore") }
                }
            }
        },
        SRow("reset", "Backup & restore", "Reset all settings", "Back to how the app was when installed", "default factory clear") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { TitleBlock("Reset all settings", "Back to how the app was when installed") }
                TextButton(onClick = { confirmReset = true }) { Text("Reset", color = MaterialTheme.colorScheme.error) }
            }
        },

        SRow("version", "About", "YTGrab $APP_VERSION", "Uses the NewPipe extractor (GPL-3.0)", "version license newpipe github") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TitleBlock("YTGrab $APP_VERSION", "Uses the NewPipe extractor (GPL-3.0)")
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(REPO_URL, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        SRow("cache", "About", "Clear cached stream info", "Frees temporary files and saved stream details", "cache temp storage clean") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f)) { TitleBlock("Clear cached stream info", "Frees temporary files and saved stream details") }
                OutlinedButton(onClick = {
                    StreamCache.clear()
                    Engine.clearTemp(ctx)
                    toast(ctx, "Cache cleared")
                }) { Text("Clear") }
            }
        },
    )

    // ---- the flat list the screen shows (group headings and rows)
    val flat = buildList<FlatItem> {
        rows.map { it.section }.distinct().forEach { sec ->
            val group = rows.filter { it.section == sec }
            add(FlatItem("h:$sec", sec, null, 0, 0))
            group.forEachIndexed { i, r -> add(FlatItem(r.id, sec, r, i, group.size)) }
        }
    }

    // ---- search
    val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val matches = if (tokens.isEmpty()) emptyList() else rows
        .filter { r ->
            val hay = (r.title + " " + r.desc + " " + r.keywords + " " + r.section).lowercase()
            tokens.all { it in hay }
        }
        .sortedBy { r -> if (tokens.all { it in r.title.lowercase() }) 0 else 1 }

    /** Closes the results, scrolls smoothly to the setting and lights its row up for a moment. */
    val jump: (String) -> Unit = { id ->
        showResults = false
        focus.clearFocus()
        scope.launch {
            val idx = flat.indexOfFirst { it.key == id }
            if (idx >= 0) {
                listState.animateScrollToItem(idx, -with(density) { 96.dp.roundToPx() })
                highlightId = id
                delay(2400)
                if (highlightId == id) highlightId = null
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Settings", "Make it yours")

        TextField(
            value = query,
            onValueChange = { query = it; showResults = true },
            placeholder = { Text("Search settings") },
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
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = ""; showResults = true }) { Icon(Icons.Default.Close, "Clear") }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).onFocusChanged { if (it.isFocused) showResults = true },
        )
        Spacer(Modifier.height(6.dp))

        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().thumbFor(listState),
                contentPadding = PaddingValues(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(flat, key = { it.key }) { f ->
                    val r = f.row
                    if (r == null) {
                        GroupLabel(f.section)
                    } else {
                        RowCard(groupShape(f.pos, f.count), highlightId == f.key) { r.content() }
                    }
                }
            }

            // results sit on top of the list; tapping one hides them and the list underneath scrolls to the row
            androidx.compose.animation.AnimatedVisibility(
                visible = tokens.isNotEmpty() && showResults,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(200)),
            ) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    if (matches.isEmpty()) {
                        EmptyState("🔍", "No settings found", "Try another word, like “theme”, “quality” or “wifi”.")
                    } else {
                        LazyColumn(
                            state = resultsList,
                            modifier = Modifier.fillMaxSize().thumbFor(resultsList),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(matches, key = { it.id }) { r ->
                                AppCard(Modifier.fillMaxWidth(), onClick = { jump(r.id) }) {
                                    Row(
                                        Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        IconBadge(size = 40.dp) { Text(sectionEmoji(r.section)) }
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                highlightMatches(r.title, tokens, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                                                style = MaterialTheme.typography.titleSmall,
                                            )
                                            if (r.desc.isNotBlank()) {
                                                Text(
                                                    r.desc, style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Text(r.section, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingRestore?.let { p ->
        RestoreDialog(
            p,
            onConfirm = { replace ->
                pendingRestore = null
                try {
                    Backup.apply(ctx, p, replace)
                    val n = if (replace) p.history.size else p.historyNew
                    val what = when {
                        p.hasSettings && n > 0 -> "Restored settings and $n history ${if (n == 1) "item" else "items"}"
                        p.hasSettings -> "Restored settings"
                        else -> "Restored $n history ${if (n == 1) "item" else "items"}"
                    }
                    UndoToast.show(what, ToastKind.SUCCESS) { Backup.undo(ctx) }
                } catch (e: Backup.BackupException) {
                    UndoToast.toast(ctx, e.message ?: "The backup could not be restored. Nothing was changed.", ToastKind.ERROR)
                }
            },
            onDismiss = { pendingRestore = null },
        )
    }
    if (confirmHistoryOff) {
        ConfirmDialog(
            title = "Stop remembering searches?",
            text = "Your list of recent searches will be deleted.",
            confirmLabel = "Turn off",
            dismissLabel = "Keep",
            onConfirm = {
                Prefs.saveHistory = false
                Prefs.history = emptyList()
                Prefs.save()
            },
            onDismiss = { confirmHistoryOff = false },
        )
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset all settings?") },
            text = { Text("Themes, defaults, artwork options and history go back to the way they were when you installed the app. Your downloaded files are not touched.") },
            confirmButton = {
                TextButton(onClick = {
                    Prefs.reset()
                    confirmReset = false
                    toast(ctx, "Settings reset")
                }) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}
