package app.efir.listen.ui

import androidx.compose.material.icons.rounded.Tune
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.efir.listen.AppViewModel
import app.efir.listen.Resume
import app.efir.listen.data.Episode
import app.efir.listen.data.formatDuration
import app.efir.listen.data.fraction

/** Shared wiring from an episode to its row: progress, download state and actions. */
@Composable fun ModelEpisodeRow(model: AppViewModel, episode: Episode, showPodcast: Boolean, openPodcast: ((String) -> Unit)? = null) {
    val progress by model.progress.collectAsStateWithLifecycle()
    val downloaded by model.downloaded.collectAsStateWithLifecycle()
    val downloading by model.downloading.collectAsStateWithLifecycle()
    val failed by model.failedDownloads.collectAsStateWithLifecycle()
    val now by model.now.collectAsStateWithLifecycle()
    val podcasts by model.podcasts.collectAsStateWithLifecycle()
    val podcast = podcasts.firstOrNull { it.feedUrl == episode.feedUrl }
    val state = when {
        episode.id in downloading -> DownloadState.RUNNING
        episode.id in downloaded -> DownloadState.DONE
        episode.id in failed -> DownloadState.FAILED
        else -> DownloadState.NONE
    }
    val current = now.mediaId == episode.key
    EpisodeRow(
        episode = episode, progress = progress[episode.key], download = state, downloadShare = downloading[episode.id] ?: -1f,
        current = current, playing = current && now.playing,
        podcastTitle = if (showPodcast) podcast?.title else null,
        artwork = if (showPodcast) episode.artwork.ifBlank { podcast?.artwork.orEmpty() } else null,
        onPlay = { if (current) model.togglePlay() else model.play(episode) },
        onDownload = { model.download(episode) }, onCancel = { model.cancelDownload(episode.id) }, onDelete = { model.deleteDownload(episode.id) },
        onPlayed = { model.markPlayed(episode, it) },
        onOpenPodcast = if (openPodcast != null && podcast != null) ({ openPodcast(episode.feedUrl) }) else null,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable fun PodcastsHome(model: AppViewModel, openSearch: () -> Unit, openPodcast: (String) -> Unit, openBook: (String) -> Unit) {
    val podcasts by model.podcasts.collectAsStateWithLifecycle()
    val latest by model.latest.collectAsStateWithLifecycle()
    val resume by model.resume.collectAsStateWithLifecycle()
    val refreshing by model.refreshing.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }
    var linkDialog by remember { mutableStateOf(false) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(model::importOpml) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-opml")) { uri -> uri?.let(model::exportOpml) }

    if (linkDialog) LinkDialog(close = { linkDialog = false }) { url -> linkDialog = false; model.subscribe(url, openPodcast) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 4.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Маяк", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
                if (podcasts.isNotEmpty()) {
                    if (refreshing) CircularProgressIndicator(color = Accent, strokeWidth = 2.5.dp, modifier = Modifier.padding(12.dp).size(22.dp))
                    else IconButton(onClick = { model.refresh() }) { Icon(Icons.Rounded.Refresh, "Проверить новые выпуски") }
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Ещё") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text("Добавить по ссылке RSS") }, onClick = { menu = false; linkDialog = true })
                        DropdownMenuItem(text = { Text("Перенести подписки из файла (OPML)") }, onClick = { menu = false; importer.launch(arrayOf("*/*")) })
                        if (podcasts.isNotEmpty()) DropdownMenuItem(text = { Text("Сохранить подписки в файл") }, onClick = { menu = false; exporter.launch("mayak-podcasts.opml") })
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp).clip(RoundedCornerShape(16.dp)).background(Panel).clickable(onClick = openSearch).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, tint = Muted)
                Spacer(Modifier.width(12.dp))
                Text("Найти подкаст", color = Muted, style = MaterialTheme.typography.bodyLarge)
            }
        }
        if (resume.isNotEmpty()) {
            item { SectionTitle("Продолжить") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(resume, key = { it.hashCode() }) { entry -> ResumeCard(entry, model, openBook) }
                }
            }
        }
        if (podcasts.isEmpty()) {
            item {
                EmptyNote("Начни с подписки", "Найди любимый подкаст по названию, вставь ссылку на RSS-ленту или перенеси подписки из другого приложения файлом OPML.", Icons.Rounded.Podcasts) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Новости", "История", "Наука", "Технологии", "Психология", "Бизнес").forEach { topic ->
                            SuggestionChip(onClick = { openSearch(); model.search(topic) }, label = { Text(topic) })
                        }
                    }
                }
            }
        } else {
            item { SectionTitle("Подписки") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(podcasts.sortedBy { it.title.lowercase() }, key = { it.feedUrl }) { p ->
                        Column(Modifier.width(104.dp).clickable { openPodcast(p.feedUrl) }) {
                            Art(p.artwork, 104.dp, corner = 16.dp)
                            Text(p.title, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
            item { SectionTitle("Новые выпуски") }
            if (latest.isEmpty()) item { Text("Выпуски появятся после обновления.", color = Muted, modifier = Modifier.padding(horizontal = 20.dp)) }
            items(latest, key = { "l-" + it.feedUrl + it.id }) { episode ->
                ModelEpisodeRow(model, episode, showPodcast = true, openPodcast = openPodcast)
                HorizontalDivider(color = Line, modifier = Modifier.padding(horizontal = 20.dp))
            }
        }
    }
}

@Composable private fun ResumeCard(entry: Resume, model: AppViewModel, openBook: (String) -> Unit) {
    val podcasts by model.podcasts.collectAsStateWithLifecycle()
    val (art, title, share, note) = when (entry) {
        is Resume.Ep -> {
            val p = podcasts.firstOrNull { it.feedUrl == entry.episode.feedUrl }
            val total = entry.progress.durationMs.takeIf { it > 0 } ?: entry.episode.durationMs
            Quad(entry.episode.artwork.ifBlank { p?.artwork.orEmpty() }, entry.episode.title, entry.progress.fraction(entry.episode.durationMs),
                if (total > 0) "осталось ${formatDuration(total - entry.progress.positionMs)}" else p?.title.orEmpty())
        }
        is Resume.Bk -> Quad(entry.book.cover, entry.book.title, entry.book.fraction(entry.progress), "глава ${entry.progress.chapter + 1} из ${entry.book.chapters.size}")
    }
    Column(Modifier.width(140.dp).clickable {
        when (entry) { is Resume.Ep -> model.play(entry.episode); is Resume.Bk -> { model.play(entry.book); openBook(entry.book.id) } }
    }) {
        Art(art, 140.dp, corner = 16.dp, icon = if (entry is Resume.Bk) Icons.AutoMirrored.Rounded.MenuBook else Icons.Rounded.Podcasts)
        LinearProgressIndicator(progress = { share }, color = Accent, trackColor = Line, modifier = Modifier.padding(top = 8.dp).fillMaxWidth().height(3.dp).clip(CircleShape), drawStopIndicator = {})
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(note, style = MaterialTheme.typography.labelMedium, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private data class Quad(val art: String, val title: String, val share: Float, val note: String)

@Composable private fun LinkDialog(close: () -> Unit, add: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = close, title = { Text("Ссылка на RSS-ленту") },
        text = {
            Column {
                Text("Её обычно публикуют на сайте подкаста. Подойдёт и ссылка из другого приложения подкастов.", color = Muted, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(text, { text = it }, singleLine = true, placeholder = { Text("https://…") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { if (text.isNotBlank()) add(text) }))
            }
        },
        confirmButton = { TextButton(onClick = { add(text) }, enabled = text.isNotBlank()) { Text("Добавить") } },
        dismissButton = { TextButton(onClick = close) { Text("Отмена") } })
}

@Composable fun SearchScreen(model: AppViewModel, back: () -> Unit, open: (String) -> Unit) {
    val state by model.search.collectAsStateWithLifecycle()
    val podcasts by model.podcasts.collectAsStateWithLifecycle()
    val subscribed = podcasts.map { it.feedUrl }.toSet()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val looksLikeLink = state.query.trim().let { it.startsWith("http") || (it.contains('.') && it.contains('/') && !it.contains(' ')) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Назад") }
                TextField(state.query, model::search, singleLine = true, placeholder = { Text("Название подкаста или автор") },
                    trailingIcon = { if (state.query.isNotEmpty()) IconButton(onClick = { model.search("") }) { Icon(Icons.Rounded.Close, "Очистить") } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    colors = TextFieldDefaults.colors(focusedContainerColor = Panel, unfocusedContainerColor = Panel, focusedIndicatorColor = Accent, unfocusedIndicatorColor = Line),
                    shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
                    modifier = Modifier.weight(1f).focusRequester(focus))
            }
        }
        if (looksLikeLink) item {
            Row(Modifier.fillMaxWidth().clickable { model.subscribe(state.query, open) }.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.RssFeed, null, tint = Accent)
                Spacer(Modifier.width(14.dp))
                Text("Открыть ленту по этой ссылке", style = MaterialTheme.typography.titleMedium)
            }
        }
        if (state.loading) item { LinearProgressIndicator(color = Accent, trackColor = Line, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) }
        state.error?.let { item { Text(it, color = Muted, modifier = Modifier.padding(20.dp)) } }
        items(state.results, key = { it.feedUrl }) { result ->
            val isSubscribed = result.feedUrl in subscribed
            Row(Modifier.fillMaxWidth().clickable { if (isSubscribed) open(result.feedUrl) else model.subscribe(result.feedUrl, open) }.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Art(result.artwork, 60.dp)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(result.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(result.author, style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (isSubscribed) Icon(Icons.Rounded.Check, "Ты подписан", tint = Accent)
                else OutlinedButton(onClick = { model.subscribe(result.feedUrl, open) }, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Подписаться") }
            }
        }
    }
}

@Composable fun PodcastScreen(model: AppViewModel, feedUrl: String, back: () -> Unit) {
    val podcasts by model.podcasts.collectAsStateWithLifecycle()
    val episodes by model.episodes.collectAsStateWithLifecycle()
    val progress by model.progress.collectAsStateWithLifecycle()
    val podcast = podcasts.firstOrNull { it.feedUrl == feedUrl }
    var onlyNew by rememberSaveable { mutableStateOf(false) }
    var aboutOpen by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    val settings by model.settings.collectAsStateWithLifecycle()
    if (podcast == null) { LaunchedEffect(Unit) { back() }; return }
    if (showSettings) ShowSettingsDialog(podcast, settings.show(feedUrl), close = { showSettings = false }) { showSettings = false; model.showSettings(feedUrl, it) }
    val all = episodes[feedUrl].orEmpty()
    val shown = if (onlyNew) all.filter { progress[it.key]?.finished != true } else all

    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Отписаться от «${podcast.title}»?") },
        text = { Text("Новые выпуски перестанут приходить. Скачанные выпуски останутся в «Загрузках».") },
        confirmButton = { TextButton(onClick = { confirm = false; back(); model.unsubscribe(feedUrl) }) { Text("Отписаться") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } })

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Назад") }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { showSettings = true }) {
                    Icon(Icons.Rounded.Tune, "Настройки подкаста", tint = if (settings.show(feedUrl).let { it.autoDownload || it.skipStart > 0 || it.skipEnd > 0 }) Accent else SoftWhite)
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Ещё") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text("Настройки подкаста") }, onClick = { menu = false; showSettings = true })
                        DropdownMenuItem(text = { Text("Проверить новые выпуски") }, onClick = { menu = false; model.refresh() })
                        DropdownMenuItem(text = { Text("Отписаться") }, onClick = { menu = false; confirm = true })
                    }
                }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Art(podcast.artwork, 120.dp, corner = 18.dp)
                Column(Modifier.padding(start = 16.dp)) {
                    Text(podcast.title, style = MaterialTheme.typography.headlineSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (podcast.author.isNotBlank()) Text(podcast.author, color = Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${all.size} ${plural(all.size, "выпуск", "выпуска", "выпусков")}", color = Muted, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        if (podcast.description.isNotBlank()) item {
            Text(podcast.description, style = MaterialTheme.typography.bodyMedium, color = Muted, maxLines = if (aboutOpen) 40 else 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clickable { aboutOpen = !aboutOpen }.padding(horizontal = 20.dp, vertical = 14.dp))
        }
        item {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                shown.firstOrNull()?.let { first ->
                    Button(onClick = { model.play(first) }, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Ink)) { Text(if (onlyNew) "Слушать непрослушанное" else "Слушать новый") }
                }
                FilterChip(onlyNew, { onlyNew = !onlyNew }, label = { Text("Не прослушанные") })
            }
        }
        if (shown.isEmpty()) item { Text(if (onlyNew) "Всё прослушано." else "В ленте пока нет выпусков.", color = Muted, modifier = Modifier.padding(20.dp)) }
        items(shown, key = { "p-" + it.id }) { episode ->
            ModelEpisodeRow(model, episode, showPodcast = false)
            HorizontalDivider(color = Line, modifier = Modifier.padding(horizontal = 20.dp))
        }
    }
}

fun plural(n: Int, one: String, few: String, many: String): String {
    val m100 = n % 100; val m10 = n % 10
    return when { m100 in 11..14 -> many; m10 == 1 -> one; m10 in 2..4 -> few; else -> many }
}
