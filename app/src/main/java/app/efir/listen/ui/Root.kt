package app.efir.listen.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.efir.listen.AppViewModel
import app.efir.listen.NowPlaying

enum class Tab(val label: String) { PODCASTS("Подкасты"), BOOKS("Книги"), DOWNLOADS("Загрузки") }

@Composable fun EfirRoot(model: AppViewModel) {
    var tab by rememberSaveable { mutableStateOfTab() }
    var podcast by rememberSaveable { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var book by rememberSaveable { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var searching by rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var playerOpen by rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val now by model.now.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val openRequest by model.openPodcast.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(message) { message?.let { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(it); model.message(null) } }
    LaunchedEffect(openRequest) { openRequest?.let { tab = Tab.PODCASTS; searching = false; podcast = it; playerOpen = false; model.podcastOpened() } }
    LaunchedEffect(now.active) { if (!now.active) playerOpen = false }

    val context = LocalContext.current
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(now.active) {
        // The playback notification needs this permission on Android 13+; ask when listening actually starts.
        if (now.active && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    BackHandler(enabled = playerOpen || searching || podcast != null || book != null || tab != Tab.PODCASTS) {
        when {
            playerOpen -> playerOpen = false
            podcast != null -> podcast = null
            searching -> searching = false
            book != null -> book = null
            else -> tab = Tab.PODCASTS
        }
    }

    Box(Modifier.fillMaxSize().background(Ink)) {
        Scaffold(
            containerColor = Ink,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                Column(Modifier.background(Ink)) {
                    if (now.active) MiniPlayer(now, model::togglePlay) { playerOpen = true }
                    NavigationBar(containerColor = Ink) {
                        Tab.entries.forEach { item ->
                            NavigationBarItem(
                                selected = tab == item,
                                onClick = { if (tab == item) { podcast = null; book = null; searching = false } else tab = item },
                                icon = { Icon(when (item) { Tab.PODCASTS -> Icons.Rounded.Podcasts; Tab.BOOKS -> Icons.AutoMirrored.Rounded.MenuBook; Tab.DOWNLOADS -> Icons.Rounded.DownloadDone }, null) },
                                label = { Text(item.label) },
                                colors = NavigationBarItemDefaults.colors(selectedIconColor = Ink, indicatorColor = Accent, selectedTextColor = SoftWhite, unselectedIconColor = Muted, unselectedTextColor = Muted),
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                when (tab) {
                    Tab.PODCASTS -> when {
                        podcast != null -> PodcastScreen(model, podcast!!, back = { podcast = null })
                        searching -> SearchScreen(model, back = { searching = false }, open = { podcast = it })
                        else -> PodcastsHome(model, openSearch = { searching = true }, openPodcast = { podcast = it }, openBook = { tab = Tab.BOOKS; book = it })
                    }
                    Tab.BOOKS -> if (book != null) BookScreen(model, book!!, back = { book = null }) else BooksHome(model, open = { book = it })
                    Tab.DOWNLOADS -> DownloadsScreen(model, openPodcast = { tab = Tab.PODCASTS; podcast = it })
                }
            }
        }
        AnimatedVisibility(playerOpen && now.active, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            FullPlayer(model, close = { playerOpen = false })
        }
        busy?.let { text ->
            Dialog(onDismissRequest = {}) {
                Row(Modifier.clip(RoundedCornerShape(20.dp)).background(Elevated).padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = Accent, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(text, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

private fun mutableStateOfTab() = androidx.compose.runtime.mutableStateOf(Tab.PODCASTS)

@Composable private fun MiniPlayer(now: NowPlaying, toggle: () -> Unit, open: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(Elevated).clickable(onClick = open)) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Art(now.artwork, 44.dp, corner = 10.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(now.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(now.subtitle, style = MaterialTheme.typography.labelMedium, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (now.buffering) CircularProgressIndicator(color = Accent, strokeWidth = 2.5.dp, modifier = Modifier.padding(12.dp).size(22.dp))
            else IconButton(onClick = toggle) { Icon(if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (now.playing) "Пауза" else "Слушать", tint = SoftWhite) }
        }
        val share = if (now.duration > 0) (now.position.toFloat() / now.duration).coerceIn(0f, 1f) else 0f
        LinearProgressIndicator(progress = { share }, color = Accent, trackColor = Line, modifier = Modifier.fillMaxWidth().height(2.dp), drawStopIndicator = {})
    }
}
