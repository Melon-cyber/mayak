package app.efir.listen.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import app.efir.listen.data.Book
import app.efir.listen.data.Episode
import app.efir.listen.data.Podcast
import java.io.File

/**
 * What the player plays. The media id says what it is: "ep:<episode id>" or "book:<book id>#<chapter>".
 * The address also travels in request metadata, because the player service rebuilds items from it.
 */
fun episodeItem(episode: Episode, podcast: Podcast?, local: File?): MediaItem {
    val uri = local?.let(Uri::fromFile) ?: Uri.parse(episode.audioUrl)
    val art = episode.artwork.ifBlank { podcast?.artwork.orEmpty() }
    return MediaItem.Builder().setMediaId(episode.key).setUri(uri)
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
        .setMediaMetadata(MediaMetadata.Builder().setTitle(episode.title).setArtist(podcast?.title).setAlbumTitle(podcast?.title)
            .setArtworkUri(art.takeIf { it.isNotBlank() }?.let(Uri::parse)).setIsPlayable(true).setIsBrowsable(false)
            .setExtras(Bundle().apply { putLong("duration", episode.durationMs) }).build())
        .build()
}

fun chapterItems(book: Book): List<MediaItem> = book.chapters.mapIndexed { index, chapter ->
    val uri = Uri.parse(chapter.uri)
    MediaItem.Builder().setMediaId("${book.key}#$index").setUri(uri)
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
        .setMediaMetadata(MediaMetadata.Builder().setTitle(chapter.title).setArtist(book.title).setAlbumTitle(book.title)
            .setArtworkUri(book.cover.takeIf { it.isNotBlank() }?.let(Uri::parse)).setIsPlayable(true).setIsBrowsable(false)
            .setExtras(Bundle().apply { putLong("duration", chapter.durationMs) }).build())
        .build()
}

/** Splits a media id into the progress key and, for a book, the chapter number. */
fun parseMediaId(mediaId: String): Pair<String, Int> {
    if (!mediaId.startsWith("book:")) return mediaId to 0
    val key = mediaId.substringBeforeLast('#')
    return key to (mediaId.substringAfterLast('#', "0").toIntOrNull() ?: 0)
}
