package app.efir.listen.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Everything the app keeps, as small JSON files in the app's private folder. Nothing leaves the phone.
 * Each part has its own file, so a damaged file loses only that part.
 */
class Store(context: Context) {
    private val dir = File(context.filesDir, "data").apply { mkdirs() }
    private val gson = Gson()
    private val lock = Any()

    private val mPodcasts = MutableStateFlow(read<List<Podcast>>("podcasts.json").orEmpty())
    private val mEpisodes = MutableStateFlow(read<Map<String, List<Episode>>>("episodes.json").orEmpty())
    private val mBooks = MutableStateFlow(read<List<Book>>("books.json").orEmpty())
    private val mProgress = MutableStateFlow(read<Map<String, Progress>>("progress.json").orEmpty())
    private val mSettings = MutableStateFlow(read<Settings>("settings.json") ?: Settings())
    /** Downloaded episodes: episode id → file name in the downloads folder. */
    private val mDownloaded = MutableStateFlow(read<Map<String, String>>("downloads.json").orEmpty())

    val podcasts: StateFlow<List<Podcast>> = mPodcasts.asStateFlow()
    val episodes: StateFlow<Map<String, List<Episode>>> = mEpisodes.asStateFlow()
    val books: StateFlow<List<Book>> = mBooks.asStateFlow()
    val progress: StateFlow<Map<String, Progress>> = mProgress.asStateFlow()
    val settings: StateFlow<Settings> = mSettings.asStateFlow()
    val downloaded: StateFlow<Map<String, String>> = mDownloaded.asStateFlow()

    fun subscribe(podcast: Podcast, list: List<Episode>) = synchronized(lock) {
        val old = mPodcasts.value.firstOrNull { it.feedUrl == podcast.feedUrl }
        val saved = podcast.copy(added = old?.added ?: System.currentTimeMillis())
        mPodcasts.value = mPodcasts.value.filter { it.feedUrl != podcast.feedUrl } + saved
        val fresh = list.take(MAX_EPISODES)
        val ids = fresh.map { it.id }.toSet()
        // Downloaded episodes stay listed even after they drop out of the feed.
        val kept = mEpisodes.value[podcast.feedUrl].orEmpty().filter { it.id !in ids && it.id in mDownloaded.value }
        mEpisodes.value = mEpisodes.value + (podcast.feedUrl to fresh + kept)
        write("podcasts.json", mPodcasts.value); write("episodes.json", mEpisodes.value)
    }

    fun unsubscribe(feedUrl: String) = synchronized(lock) {
        mPodcasts.value = mPodcasts.value.filter { it.feedUrl != feedUrl }
        val kept = mEpisodes.value[feedUrl].orEmpty().filter { it.id in mDownloaded.value }
        mEpisodes.value = if (kept.isEmpty()) mEpisodes.value - feedUrl else mEpisodes.value + (feedUrl to kept)
        write("podcasts.json", mPodcasts.value); write("episodes.json", mEpisodes.value)
    }

    fun addBook(book: Book) = synchronized(lock) {
        mBooks.value = mBooks.value.filter { it.id != book.id } + book
        write("books.json", mBooks.value)
    }

    fun removeBook(id: String) = synchronized(lock) {
        mBooks.value = mBooks.value.filter { it.id != id }
        mProgress.value = mProgress.value - bookKey(id)
        write("books.json", mBooks.value); write("progress.json", mProgress.value)
    }

    fun saveProgress(key: String, value: Progress) = synchronized(lock) {
        mProgress.value = mProgress.value + (key to value.copy(updated = System.currentTimeMillis()))
        write("progress.json", mProgress.value)
    }

    fun forgetProgress(key: String) = synchronized(lock) {
        mProgress.value = mProgress.value - key
        write("progress.json", mProgress.value)
    }

    fun settings(change: (Settings) -> Settings) = synchronized(lock) {
        mSettings.value = change(mSettings.value)
        write("settings.json", mSettings.value)
    }

    fun setDownloaded(id: String, file: String?) = synchronized(lock) {
        mDownloaded.value = if (file == null) mDownloaded.value - id else mDownloaded.value + (id to file)
        write("downloads.json", mDownloaded.value)
    }

    fun podcast(feedUrl: String): Podcast? = mPodcasts.value.firstOrNull { it.feedUrl == feedUrl }
    fun episode(id: String): Episode? = mEpisodes.value.values.firstNotNullOfOrNull { list -> list.firstOrNull { it.id == id } }
    fun book(id: String): Book? = mBooks.value.firstOrNull { it.id == id }

    private inline fun <reified T> read(name: String): T? = runCatching {
        File(dir, name).takeIf { it.isFile }?.reader(Charsets.UTF_8)?.use { gson.fromJson<T>(it, object : TypeToken<T>() {}.type) }
    }.getOrNull()

    /** Writes to a temporary file first, so a crash mid-write never leaves a half-written file. */
    private fun write(name: String, value: Any) {
        val target = File(dir, name)
        val temp = File(dir, "$name.tmp")
        runCatching {
            temp.writeText(gson.toJson(value), Charsets.UTF_8)
            if (!temp.renameTo(target)) { target.delete(); temp.renameTo(target) }
        }
    }

    companion object { const val MAX_EPISODES = 500 }
}
