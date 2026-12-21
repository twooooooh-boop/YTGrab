@file:OptIn(ExperimentalMaterial3Api::class)

package com.ytgrab.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

const val REPO_URL = "github.com/twooooooh-boop/YTGrab"
const val APP_VERSION = "3.12.7"

/** Which bottom tab is open (shared so other screens can jump to the queue). */
object Nav {
    var tab by mutableIntStateOf(0)
}

/** Which result card is open, and whether its quality list is open (one at a time, so Back can close them). */
object UiState {
    var expandedUrl by mutableStateOf<String?>(null)
    var qOpenUrl by mutableStateOf<String?>(null)
}

@Composable
fun AppRoot() {
    val ctx = LocalContext.current
    val tasks by DownloadCenter.tasks.collectAsStateWithLifecycle()
    val active = tasks.count { DownloadCenter.isActive(it) }

    val focus = LocalFocusManager.current

    // the one message bar for the whole app (see Toast.kt); the system Toast is only the fallback with no window
    val toastHost = remember { SnackbarHostState() }
    DisposableEffect(toastHost) {
        UndoToast.host = toastHost
        onDispose { if (UndoToast.host === toastHost) UndoToast.host = null }
    }
    // the keyboard never hangs over the next screen
    LaunchedEffect(Nav.tab) { focus.clearFocus() }

    // Android's Back key: step back one level at a time, and only leave the app from the Search home.
    val playerOpen = Playback.current != null && Playback.expanded
    val canGoBack = playerOpen || Nav.tab != 0 || SearchState.focused || UiState.qOpenUrl != null ||
        UiState.expandedUrl != null || SearchState.results.isNotEmpty() || SearchState.error != null
    BackHandler(enabled = canGoBack) {
        when {
            Playback.fullscreen -> Playback.fullscreen = false
            playerOpen -> Playback.expanded = false          // minimize, like YouTube
            Nav.tab != 0 -> Nav.tab = 0
            SearchState.focused -> focus.clearFocus()
            UiState.qOpenUrl != null -> UiState.qOpenUrl = null
            UiState.expandedUrl != null -> UiState.expandedUrl = null
            else -> SearchState.clearResults()
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    // keeps the seek bar and times moving while something is open
    LaunchedEffect(Playback.current != null) {
        while (Playback.current != null) {
            Playback.refresh()
            delay(250)
        }
    }

    val searchList = rememberLazyListState()
    val queueList = rememberLazyListState()
    val historyList = rememberLazyListState()
    val settingsList = rememberLazyListState()

    val bg = MaterialTheme.colorScheme.background
    val glow = MaterialTheme.colorScheme.primary
    val navColors = NavigationBarItemDefaults.colors(
        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        selectedTextColor = MaterialTheme.colorScheme.primary,
    )

    Box(
        Modifier.fillMaxSize().background(bg).drawBehind {
            drawRect(
                Brush.verticalGradient(
                    listOf(glow.copy(alpha = 0.16f), Color.Transparent),
                    startY = 0f, endY = size.height * 0.5f,
                )
            )
        }
    ) {
    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(toastHost) { data -> SwipeSnackbar(data) } },
        bottomBar = {
          Column {
            MiniPlayer()
            Surface(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                shadowElevation = 10.dp,
            ) {
                NavigationBar(containerColor = Color.Transparent, tonalElevation = 0.dp) {
                    NavigationBarItem(
                        selected = Nav.tab == 0, onClick = { Nav.tab = 0 }, colors = navColors,
                        icon = { Icon(Icons.Default.Search, null) }, label = { Text("Search") },
                    )
                    NavigationBarItem(
                        selected = Nav.tab == 1, onClick = { Nav.tab = 1 }, colors = navColors,
                        icon = {
                            BadgedBox(badge = { if (active > 0) Badge { Text("$active") } }) { DownloadIcon() }
                        },
                        label = { Text("Downloads") },
                    )
                    NavigationBarItem(
                        selected = Nav.tab == 2, onClick = { Nav.tab = 2 }, colors = navColors,
                        icon = { ClockIcon() }, label = { Text("History") },
                    )
                    NavigationBarItem(
                        selected = Nav.tab == 3, onClick = { Nav.tab = 3 }, colors = navColors,
                        icon = { Icon(Icons.Default.Settings, null) }, label = { Text("Settings") },
                    )
                }
            }
          }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            // each tab slides and fades in; every tab keeps its own scroll position (the list states live up here)
            AnimatedContent(
                targetState = Nav.tab,
                modifier = Modifier.fillMaxSize(),
                label = "tabs",
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (fadeIn(tween(240, delayMillis = 70, easing = FastOutSlowInEasing)) +
                        slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { dir * it / 12 })
                        .togetherWith(
                            fadeOut(tween(110)) +
                                slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { -dir * it / 12 }
                        )
                },
            ) { tab ->
                when (tab) {
                    0 -> SearchScreen(searchList)
                    1 -> QueueScreen(tasks, queueList)
                    2 -> WatchHistoryScreen(historyList)
                    else -> SettingsScreen(settingsList)
                }
            }
        }
    }
    PipAutoEffect()
    if (Playback.current != null && !Playback.expanded && Playback.mode == Mode.VIDEO && !Playback.inPip) InAppPip()
    // in Android's picture-in-picture only the video is shown, even if it was our small window before
    AnimatedVisibility(
        visible = playerOpen || (Playback.inPip && Playback.current != null),
        enter = if (Playback.inPip) EnterTransition.None else
            slideInVertically(tween(Motion.ENTER, easing = FastOutSlowInEasing)) { it / 5 } +
                fadeIn(tween(Motion.FADE_IN, Motion.FADE_IN_DELAY)),
        exit = if (Playback.inPip) ExitTransition.None else
            slideOutVertically(tween(Motion.EXIT, easing = FastOutSlowInEasing)) { it / 5 } +
                fadeOut(tween(Motion.FADE_OUT)),
    ) { FullPlayer() }
    }
}
