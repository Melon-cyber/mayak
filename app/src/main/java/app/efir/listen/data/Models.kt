package app.efir.listen.data

/** A podcast the listener subscribed to. The feed address is its identity. */
data class Podcast(
    val feedUrl: String,
    val title: String,
    val author: String = "",
    val artwork: String = "",
    val description: String = "",
    val added: Long = 0,
)

data class Episode(
    val id: String,
    val feedUrl: String,
    val title: String,
    val audioUrl: String,
    val published: Long = 0,
    val durationMs: Long = 0,
    val description: String = "",
    val artwork: String = "",
) {
    val key: String get() = episodeKey(id)
}

data class Chapter(val uri: String, val title: String, val durationMs: Long = 0)

/** An audiobook made from a folder of audio files on the phone; every file is a chapter. */
data class Book(
    val id: String,
    val title: String,
    val author: String = "",
    val folderUri: String,
    val chapters: List<Chapter> = emptyList(),
    val cover: String = "",
    val added: Long = 0,
) {
    val key: String get() = bookKey(id)
    val totalMs: Long get() = chapters.sumOf { it.durationMs }
}

/** Where the listener stopped. For a book, [chapter] is the chapter and [positionMs] the place inside it. */
data class Progress(
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val finished: Boolean = false,
    val updated: Long = 0,
    val chapter: Int = 0,
)

data class Settings(
    val speed: Float = 1f,
    val skipSilence: Boolean = false,
    val lastRefresh: Long = 0,
    /** Each podcast's own settings, by feed address. */
    val shows: Map<String, ShowSettings> = emptyMap(),
    /** Download new episodes only over Wi-Fi. */
    val wifiOnly: Boolean = true,
    /** Delete downloads a day after they are heard. */
    val autoDelete: Boolean = true,
    /** Episodes already downloaded by themselves once, so a deleted one does not come back. */
    val autoDone: List<String> = emptyList(),
) {
    fun show(feedUrl: String): ShowSettings = shows[feedUrl] ?: ShowSettings()
}

data class SearchResult(val title: String, val author: String, val artwork: String, val feedUrl: String)

fun episodeKey(id: String) = "ep:$id"
fun bookKey(id: String) = "book:$id"

/** Share of an episode already heard, 0..1. */
fun Progress?.fraction(durationHint: Long = 0): Float {
    if (this == null) return 0f
    if (finished) return 1f
    val total = durationMs.takeIf { it > 0 } ?: durationHint
    return if (total > 0) (positionMs.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/** Share of a book already heard, counting the whole chapters before the current one. */
fun Book.fraction(p: Progress?): Float {
    if (p == null) return 0f
    if (p.finished) return 1f
    val total = totalMs.takeIf { it > 0 } ?: return if (chapters.isEmpty()) 0f else p.chapter.toFloat() / chapters.size
    val before = chapters.take(p.chapter).sumOf { it.durationMs }
    return ((before + p.positionMs).toFloat() / total).coerceIn(0f, 1f)
}

fun formatDuration(ms: Long): String {
    if (ms <= 0) return ""
    val minutes = ms / 60_000
    return if (minutes >= 60) "${minutes / 60} ч ${minutes % 60} мин" else "${minutes.coerceAtLeast(1)} мин"
}

fun formatClock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
