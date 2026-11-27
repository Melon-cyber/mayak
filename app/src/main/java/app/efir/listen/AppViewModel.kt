package app.efir.listen

import app.efir.listen.data.AutoDownload
import app.efir.listen.data.ShowSettings
import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.efir.listen.data.Book
import app.efir.listen.data.Books
import app.efir.listen.data.Episode
import app.efir.listen.data.Opml
import app.efir.listen.data.Progress
import app.efir.listen.data.SearchResult
import app.efir.listen.data.episodeKey
import app.efir.listen.playback.PlayerService
import app.efir.listen.playback.chapterItems
import app.efir.listen.playback.episodeItem
import app.efir.listen.playback.parseMediaId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import androidx.core.content.ContextCompat
import app.efir.listen.playback.lastHeard

/** What is playing, as the screen shows it. */
data class NowPlaying(
    val mediaId: String = "",
    val title: String = "",
    val subtitle: String = "",
    val artwork: String = "",
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val position: Long = 0,
    val duration: Long = 0,
    val chapter: Int = 0,
    val chapters: Int = 0,
    val error: String? = null,
) {
    val active get() = mediaId.isNotEmpty()
    val isBook get() = mediaId.startsWith("book:")
}

data class SearchState(val query: String = "", val loading: Boolean = false, val results: List<SearchResult> = emptyList(), val error: String? = null)

/** An unfinished episode or book to continue, newest first. */
sealed interface Resume {
    val updated: Long
    data class Ep(val episode: Episode, val progress: Progress) : Resume { override val updated get() = progress.updated }
    data class Bk(val book: Book, val progress: Progress) : Resume { override val updated get() = progress.updated }
}

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as EfirApp
    private val store = app.store

    val podcasts = store.podcasts
    val episodes = store.episodes
    val books = store.books
    val progress = store.progress
    val settings = store.settings
    val downloaded = store.downloaded
    val downloading = app.downloads.active
    val failedDownloads = app.downloads.failed
    val sleepUntil: StateFlow<Long> = app.sleepUntil

    private val mSearch = MutableStateFlow(SearchState())
    val search = mSearch.asStateFlow()
    private val mRefreshing = MutableStateFlow(false)
    val refreshing = mRefreshing.asStateFlow()
    private val mMessage = MutableStateFlow<String?>(null)
    val message = mMessage.asStateFlow()
    private val mBusy = MutableStateFlow<String?>(null)
    /** A long action in progress, such as adding a book: its description. */
    val busy = mBusy.asStateFlow()
    private val mNow = MutableStateFlow(NowPlaying())
    val now = mNow.asStateFlow()

    /** Newest episodes across all subscriptions. */
    val latest: StateFlow<List<Episode>> = episodes.combine(podcasts) { map, subs ->
        val feeds = subs.map { it.feedUrl }.toSet()
        map.filterKeys { it in feeds }.values.flatMap { it.take(30) }.sortedByDescending { it.published }.take(60)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val resume: StateFlow<List<Resume>> = combine(progress, episodes, books) { prog, eps, bks ->
        val byId = eps.values.flatten().associateBy { it.key }
        prog.entries.filter { !it.value.finished && (it.value.positionMs > 15_000 || it.value.chapter > 0) }.mapNotNull { (key, p) ->
            when {
                key.startsWith("book:") -> bks.firstOrNull { it.key == key }?.let { Resume.Bk(it, p) }
                else -> byId[key]?.let { Resume.Ep(it, p) }
            }
        }.sortedByDescending { it.updated }.take(10)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val mOpenPodcast = MutableStateFlow<String?>(null)
    /** A podcast the screen should open, e.g. after a link was shared into the app. */
    val openPodcast = mOpenPodcast.asStateFlow()
    fun podcastOpened() { mOpenPodcast.value = null }
    fun receiveShared(text: String) {
        val url = Regex("https?://\\S+").find(text)?.value ?: run { message("В тексте нет ссылки на подкаст"); return }
        subscribe(url) { mOpenPodcast.value = it }
    }

    private var controller: MediaController? = null
    private var searchJob: Job? = null

    init {
        val token = SessionToken(app, ComponentName(app, PlayerService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        future.addListener({ controller = runCatching { future.get() }.getOrNull(); tryResume() }, ContextCompat.getMainExecutor(app))
        viewModelScope.launch { while (isActive) { sync(); delay(500) } }
        // New episodes appear by themselves at most once an hour.
        if (System.currentTimeMillis() - settings.value.lastRefresh > 60 * 60 * 1000) refresh(quiet = true)
    }

    private fun sync() {
        val p = controller ?: return
        val item = p.currentMediaItem
        if (item == null) { mNow.value = NowPlaying(); return }
        val meta = item.mediaMetadata
        val (_, chapter) = parseMediaId(item.mediaId)
        mNow.value = NowPlaying(
            mediaId = item.mediaId, title = meta.title?.toString().orEmpty(), subtitle = meta.artist?.toString().orEmpty(),
            artwork = meta.artworkUri?.toString().orEmpty(), playing = p.isPlaying, buffering = p.playbackState == Player.STATE_BUFFERING,
            position = p.currentPosition.coerceAtLeast(0),
            duration = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: meta.extras?.getLong("duration") ?: 0,
            chapter = chapter, chapters = if (item.mediaId.startsWith("book:")) p.mediaItemCount else 0,
            error = p.playerError?.let { "Не получилось воспроизвести. Проверь интернет или скачай выпуск." },
        )
    }

    fun message(text: String?) { mMessage.value = text }

    // ---- Search and subscriptions ----

    fun search(query: String) {
        mSearch.update { it.copy(query = query) }
        searchJob?.cancel()
        val clean = query.trim()
        if (clean.length < 2) { mSearch.update { it.copy(loading = false, results = emptyList(), error = null) }; return }
        searchJob = viewModelScope.launch {
            delay(400)
            mSearch.update { it.copy(loading = true, error = null) }
            runCatching { app.feeds.search(clean) }
                .onSuccess { list -> mSearch.update { it.copy(loading = false, results = list, error = if (list.isEmpty()) "Ничего не нашлось. Попробуй другое название." else null) } }
                .onFailure { mSearch.update { it.copy(loading = false, error = "Поиск не ответил. Проверь интернет.") } }
        }
    }

    /** Subscribes and calls [done] with the feed address when the podcast is ready. */
    fun subscribe(feedUrl: String, done: (String) -> Unit = {}) {
        val url = feedUrl.trim().let { if (it.startsWith("http")) it else "https://$it" }
        viewModelScope.launch {
            mBusy.value = "Загружаем подкаст…"
            runCatching { app.feeds.fetch(url) }
                .onSuccess { (podcast, list) -> store.subscribe(podcast, list); done(podcast.feedUrl) }
                .onFailure { message("Не удалось открыть ленту подкаста. Проверь ссылку и интернет.") }
            mBusy.value = null
        }
    }

    fun unsubscribe(feedUrl: String) {
        store.unsubscribe(feedUrl)
        message("Подписка удалена. Скачанные выпуски остались в «Загрузках».")
    }

    fun refresh(quiet: Boolean = false) {
        if (mRefreshing.value) return
        viewModelScope.launch {
            mRefreshing.value = true
            val before = episodes.value.values.sumOf { it.size }
            val gate = Semaphore(4)
            val failed = podcasts.value.map { podcast ->
                async { gate.withPermit { runCatching { app.feeds.fetch(podcast.feedUrl) }.onSuccess { (fresh, list) -> store.subscribe(fresh.copy(feedUrl = podcast.feedUrl), list) }.isFailure } }
            }.awaitAll().count { it }
            store.settings { it.copy(lastRefresh = System.currentTimeMillis()) }
            mRefreshing.value = false
            // New episodes of auto-download podcasts start coming right away (on Wi-Fi, if so chosen).
            app.scope.launch { runCatching { AutoDownload.download(app) } }
            if (!quiet) {
                val added = (episodes.value.values.sumOf { it.size } - before).coerceAtLeast(0)
                message(when {
                    failed > 0 && failed == podcasts.value.size -> "Не удалось обновить. Проверь интернет."
                    added > 0 -> "Новых выпусков: $added"
                    else -> "Новых выпусков нет"
                })
            }
        }
    }

    fun importOpml(uri: Uri) {
        viewModelScope.launch {
            mBusy.value = "Переносим подписки…"
            val feeds = withContext(Dispatchers.IO) { runCatching { app.contentResolver.openInputStream(uri)?.use(Opml::feeds) }.getOrNull() }.orEmpty()
            if (feeds.isEmpty()) { mBusy.value = null; message("В файле не нашлось подписок"); return@launch }
            val gate = Semaphore(4)
            val ok = feeds.map { url -> async { gate.withPermit { runCatching { app.feeds.fetch(url) }.onSuccess { (p, list) -> store.subscribe(p, list) }.isSuccess } } }.awaitAll().count { it }
            mBusy.value = null
            message("Добавлено подкастов: $ok из ${feeds.size}")
        }
    }

    fun exportOpml(uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { app.contentResolver.openOutputStream(uri)?.use { it.write(Opml.write(podcasts.value).toByteArray()) } != null }.getOrDefault(false) }
            message(if (ok) "Подписки сохранены в файл" else "Не удалось сохранить файл")
        }
    }

    // ---- Playback ----

    /** Writes down where the current item stopped before something else starts. */
    private fun keepCurrentPlace(p: MediaController) {
        val item = p.currentMediaItem ?: return
        val (key, chapter) = parseMediaId(item.mediaId)
        val duration = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
        val old = store.progress.value[key]
        if (old?.finished == true) return
        store.saveProgress(key, Progress(p.currentPosition.coerceAtLeast(0), duration, chapter = chapter))
    }

    private fun withPlayer(block: (MediaController) -> Unit) {
        val p = controller ?: run { message("Плеер ещё запускается, попробуй через секунду"); return }
        block(p)
    }

    fun play(episode: Episode) = withPlayer { p ->
        if (p.currentMediaItem?.mediaId == episode.key) { if (!p.isPlaying) { p.prepare(); p.play() }; return@withPlayer }
        keepCurrentPlace(p)
        val saved = progress.value[episode.key]
        val skip = store.settings.value.show(episode.feedUrl).skipStart * 1000L
        // A new start goes past the podcast's intro; a resumed one starts where it stopped.
        val start = (if (saved == null || saved.finished) 0 else (saved.positionMs - 3_000).coerceAtLeast(0)).coerceAtLeast(skip)
        p.setMediaItem(episodeItem(episode, store.podcast(episode.feedUrl), app.downloads.file(episode.id)), start)
        p.prepare(); p.play()
    }

    fun play(book: Book, chapter: Int? = null) = withPlayer { p ->
        if (book.chapters.isEmpty()) return@withPlayer
        val saved = progress.value[book.key]
        if (chapter == null && p.currentMediaItem?.mediaId?.startsWith(book.key + "#") == true) { if (!p.isPlaying) { p.prepare(); p.play() }; return@withPlayer }
        keepCurrentPlace(p)
        val index = (chapter ?: saved?.takeIf { !it.finished }?.chapter ?: 0).coerceIn(0, book.chapters.lastIndex)
        val start = if (chapter == null && saved != null && !saved.finished) (saved.positionMs - 3_000).coerceAtLeast(0) else 0
        p.setMediaItems(chapterItems(book), index, start)
        p.prepare(); p.play()
    }

    private var resumeWanted = false
    /** The widget's ▶: whatever was heard last plays on from where it stopped, once the player is ready. */
    fun resumeLast() { resumeWanted = true; tryResume() }
    private fun tryResume() {
        val p = controller ?: return
        if (!resumeWanted) return
        resumeWanted = false
        if (p.currentMediaItem != null) { if (!p.isPlaying) { p.prepare(); p.play() }; return }
        val last = store.lastHeard() ?: run { message("Пока нечего продолжать"); return }
        last.episode?.let { play(it) } ?: last.book?.let { play(it) }
    }

    fun togglePlay() = withPlayer { p ->
        if (p.isPlaying) p.pause() else { if (p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_ENDED) p.prepare(); p.play() }
    }
    fun seekTo(ms: Long) = withPlayer { it.seekTo(ms.coerceAtLeast(0)) }
    fun back() = withPlayer { it.seekBack() }
    fun forward() = withPlayer { it.seekForward() }
    fun nextChapter() = withPlayer { if (it.hasNextMediaItem()) it.seekToNextMediaItem() }
    fun previousChapter() = withPlayer { if (it.currentPosition > 5_000 || !it.hasPreviousMediaItem()) it.seekTo(0) else it.seekToPreviousMediaItem() }
    fun chapter(index: Int) = withPlayer { it.seekTo(index, 0) }

    fun speed(value: Float) = store.settings { it.copy(speed = value) }
    fun skipSilence(on: Boolean) = store.settings { it.copy(skipSilence = on) }
    fun showSettings(feedUrl: String, value: ShowSettings) {
        store.settings { it.copy(shows = it.shows + (feedUrl to value)) }
        if (value.autoDownload) app.scope.launch { runCatching { AutoDownload.download(app) } }
    }
    fun wifiOnly(on: Boolean) { store.settings { it.copy(wifiOnly = on) }; AutoDownload.schedule(app, on) }
    fun autoDelete(on: Boolean) = store.settings { it.copy(autoDelete = on) }
    fun sleep(minutes: Int) {
        app.sleepUntil.value = when {
            minutes == 0 -> 0
            minutes < 0 -> EfirApp.SLEEP_END_OF_ITEM
            else -> System.currentTimeMillis() + minutes * 60_000L
        }
        message(when { minutes == 0 -> "Таймер сна выключен"; minutes < 0 -> "Остановится в конце"; else -> "Остановится через $minutes мин" })
    }

    fun markPlayed(episode: Episode, played: Boolean) {
        if (played) store.saveProgress(episode.key, Progress(0, episode.durationMs, finished = true)) else store.forgetProgress(episode.key)
    }

    // ---- Downloads ----

    fun download(episode: Episode) = app.downloads.start(episode)
    fun cancelDownload(id: String) = app.downloads.cancel(id)
    fun deleteDownload(id: String) = app.downloads.delete(id)
    fun downloadedBytes(): Long = app.downloads.usedBytes()
    fun episode(id: String): Episode? = store.episode(id)

    // ---- Books ----

    fun addBook(tree: Uri) {
        viewModelScope.launch {
            mBusy.value = "Добавляем книгу…"
            val book = withContext(Dispatchers.IO) { runCatching { Books.fromFolder(app, tree) }.getOrNull() }
            mBusy.value = null
            if (book == null) message("В этой папке нет аудиофайлов") else { store.addBook(book); message("Книга «${book.title}» добавлена") }
        }
    }

    fun removeBook(book: Book) {
        controller?.let { p -> if (p.currentMediaItem?.mediaId?.startsWith(book.key + "#") == true) { p.stop(); p.clearMediaItems() } }
        Books.release(app, book)
        store.removeBook(book.id)
    }

    fun episodeKeyOf(id: String) = episodeKey(id)

    override fun onCleared() {
        controller?.release()
        controller = null
    }
}
