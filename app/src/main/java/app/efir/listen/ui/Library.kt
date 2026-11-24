package app.efir.listen.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.efir.listen.AppViewModel
import app.efir.listen.data.Book
import app.efir.listen.data.formatDuration
import app.efir.listen.data.fraction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable private fun AddBookButton(model: AppViewModel, filled: Boolean) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(model::addBook) }
    if (filled) Button(onClick = { picker.launch(null) }, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Ink)) {
        Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("Выбрать папку с книгой")
    } else IconButton(onClick = { picker.launch(null) }) { Icon(Icons.Rounded.Add, "Добавить книгу") }
}

@Composable fun BooksHome(model: AppViewModel, open: (String) -> Unit) {
    val books by model.books.collectAsStateWithLifecycle()
    val progress by model.progress.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Книги", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
                if (books.isNotEmpty()) AddBookButton(model, filled = false)
            }
        }
        if (books.isEmpty()) item {
            EmptyNote("Аудиокниги с телефона",
                "Положи книгу в отдельную папку на телефоне (файлы mp3, m4b, m4a и другие) и выбери её здесь. Каждый файл станет главой, а Маяк запомнит, где ты остановился.",
                Icons.AutoMirrored.Rounded.MenuBook) { AddBookButton(model, filled = true) }
        }
        items(books.sortedByDescending { progress[it.key]?.updated ?: it.added }, key = { it.id }) { book ->
            val p = progress[book.key]
            Row(Modifier.fillMaxWidth().clickable { open(book.id) }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Art(book.cover, 72.dp, icon = Icons.AutoMirrored.Rounded.MenuBook)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (book.author.isNotBlank()) Text(book.author, style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val share = book.fraction(p)
                    Text(when {
                        p?.finished == true -> "Прослушано"
                        p == null -> "${book.chapters.size} ${plural(book.chapters.size, "глава", "главы", "глав")} · ${formatDuration(book.totalMs)}"
                        else -> "Глава ${p.chapter + 1} из ${book.chapters.size} · ${(share * 100).toInt()}%"
                    }, style = MaterialTheme.typography.labelMedium, color = Muted, modifier = Modifier.padding(top = 4.dp))
                    if (p != null && p.finished.not()) LinearProgressIndicator(progress = { share }, color = Accent, trackColor = Line,
                        modifier = Modifier.padding(top = 6.dp).fillMaxWidth().height(3.dp).clip(CircleShape), drawStopIndicator = {})
                }
            }
        }
    }
}

@Composable fun BookScreen(model: AppViewModel, id: String, back: () -> Unit) {
    val books by model.books.collectAsStateWithLifecycle()
    val progress by model.progress.collectAsStateWithLifecycle()
    val now by model.now.collectAsStateWithLifecycle()
    val book = books.firstOrNull { it.id == id }
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    if (book == null) { LaunchedEffect(Unit) { back() }; return }
    val p = progress[book.key]
    val playingHere = now.mediaId.startsWith(book.key + "#")
    val currentChapter = if (playingHere) now.chapter else p?.takeIf { !it.finished }?.chapter ?: -1

    if (confirm) RemoveBookDialog(book, close = { confirm = false }) { confirm = false; back(); model.removeBook(book) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Назад") }
                Spacer(Modifier.weight(1f))
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Ещё") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text("Убрать из Маяка") }, onClick = { menu = false; confirm = true })
                    }
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Art(book.cover, 200.dp, corner = 20.dp, icon = Icons.AutoMirrored.Rounded.MenuBook)
                Text(book.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp))
                if (book.author.isNotBlank()) Text(book.author, color = Muted)
                Text("${book.chapters.size} ${plural(book.chapters.size, "глава", "главы", "глав")} · ${formatDuration(book.totalMs)}", color = Muted, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
                val label = when {
                    playingHere && now.playing -> "Пауза"
                    p == null || p.finished -> "Слушать с начала"
                    else -> "Продолжить: глава ${p.chapter + 1}"
                }
                Button(onClick = { if (playingHere) model.togglePlay() else model.play(book) }, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Ink),
                    modifier = Modifier.padding(vertical = 16.dp)) { Text(label) }
            }
        }
        itemsIndexed(book.chapters) { index, chapter ->
            val done = p?.finished == true || index < currentChapter
            Row(Modifier.fillMaxWidth().clickable { model.play(book, index) }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(36.dp)) {
                    when {
                        index == currentChapter -> Icon(Icons.Rounded.GraphicEq, "Сейчас", tint = Accent, modifier = Modifier.size(20.dp))
                        done -> Icon(Icons.Rounded.CheckCircle, "Прослушано", tint = Muted, modifier = Modifier.size(18.dp))
                        else -> Text("${index + 1}", color = Muted, style = MaterialTheme.typography.labelMedium)
                    }
                }
                Text(chapter.title, style = MaterialTheme.typography.bodyMedium, fontWeight = if (index == currentChapter) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (index == currentChapter) Accent else if (done) Muted else SoftWhite, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(formatDuration(chapter.durationMs), color = Muted, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable private fun RemoveBookDialog(book: Book, close: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text("Убрать «${book.title}»?") },
        text = { Text("Книга пропадёт из Маяка вместе с отметкой, где ты остановился. Сами файлы останутся на телефоне.") },
        confirmButton = { TextButton(onClick = confirm) { Text("Убрать") } },
        dismissButton = { TextButton(onClick = close) { Text("Отмена") } })
}

@Composable fun DownloadsScreen(model: AppViewModel, openPodcast: (String) -> Unit) {
    val downloaded by model.downloaded.collectAsStateWithLifecycle()
    val downloading by model.downloading.collectAsStateWithLifecycle()
    val episodes by model.episodes.collectAsStateWithLifecycle()
    var used by remember { mutableLongStateOf(0L) }
    LaunchedEffect(downloaded) { used = withContext(Dispatchers.IO) { model.downloadedBytes() } }
    val all = episodes.values.flatten()
    val running = all.filter { it.id in downloading }.distinctBy { it.id }
    val done = all.filter { it.id in downloaded }.distinctBy { it.id }.sortedByDescending { it.published }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp)) {
                Text("Загрузки", style = MaterialTheme.typography.headlineLarge)
                if (done.isNotEmpty()) Text("${done.size} ${plural(done.size, "выпуск", "выпуска", "выпусков")} · ${formatBytes(used)}", color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        item { DownloadOptions(model) }
        if (running.isEmpty() && done.isEmpty()) item {
            EmptyNote("Пока ничего не скачано", "Нажми на стрелку у выпуска, и он будет играть без интернета: в дороге, в самолёте, в метро.", Icons.Rounded.DownloadDone)
        }
        if (running.isNotEmpty()) item { SectionTitle("Скачиваются") }
        items(running, key = { "r-" + it.id }) { ModelEpisodeRow(model, it, showPodcast = true, openPodcast = openPodcast) }
        if (done.isNotEmpty()) item { SectionTitle("Готово") }
        items(done, key = { "d-" + it.id }) { episode ->
            ModelEpisodeRow(model, episode, showPodcast = true, openPodcast = openPodcast)
            HorizontalDivider(color = Line, modifier = Modifier.padding(horizontal = 20.dp))
        }
    }
}

/** Global download rules: Wi-Fi only and freeing space after listening. Auto-download itself is set per podcast. */
@Composable private fun DownloadOptions(model: AppViewModel) {
    val s by model.settings.collectAsStateWithLifecycle()
    val auto = s.shows.values.count { it.autoDownload }
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        listOf(
            Triple("Скачивать только по Wi-Fi", "Автозагрузка не тратит мобильный интернет", s.wifiOnly) to { v: Boolean -> model.wifiOnly(v) },
            Triple("Удалять прослушанные", "Через день после прослушивания, чтобы не занимать память", s.autoDelete) to { v: Boolean -> model.autoDelete(v) },
        ).forEach { (text, change) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                    Text(text.first, style = MaterialTheme.typography.bodyLarge)
                    Text(text.second, style = MaterialTheme.typography.bodySmall, color = Muted)
                }
                androidx.compose.material3.Switch(text.third, change)
            }
        }
        Text(if (auto == 0) "Автозагрузка включается у каждого подкаста: кнопка настроек в его шапке." else "Автозагрузка включена у подкастов: $auto",
            style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.padding(top = 4.dp))
    }
}
