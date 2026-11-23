package app.efir.listen.data

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.security.MessageDigest

/** Turns a folder of audio files picked by the listener into an audiobook. */
object Books {
    private val audio = setOf("mp3", "m4a", "m4b", "aac", "ogg", "opus", "flac", "wav", "mka")
    private val images = setOf("jpg", "jpeg", "png", "webp")

    fun fromFolder(context: Context, tree: Uri): Book? {
        runCatching { context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val root = DocumentFile.fromTreeUri(context, tree) ?: return null
        val files = mutableListOf<Pair<String, DocumentFile>>()
        val pictures = mutableListOf<DocumentFile>()
        collect(root, "", 0, files, pictures)
        if (files.isEmpty()) return null
        val sorted = files.sortedWith { a, b -> natural(a.first, b.first) }
        val retriever = MediaMetadataRetriever()
        var album = ""; var artist = ""
        var embedded: ByteArray? = null
        val chapters = sorted.mapIndexed { index, (path, file) ->
            var duration = 0L
            var title = ""
            runCatching {
                retriever.setDataSource(context, file.uri)
                duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
                title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty()
                if (index == 0) {
                    album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
                    artist = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST) ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)).orEmpty()
                    embedded = retriever.embeddedPicture
                }
            }
            // File names are usually better than tags like "Track 01"; keep a tag only when it says more.
            val fromName = path.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ').trim()
            val name = if (sorted.size == 1 && title.isNotBlank()) title else fromName.ifBlank { "Глава ${index + 1}" }
            Chapter(file.uri.toString(), name, duration)
        }
        runCatching { retriever.release() }
        val id = MessageDigest.getInstance("SHA-1").digest(tree.toString().toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
        val cover = pictures.sortedByDescending { pic -> pic.name.orEmpty().lowercase().let { it.startsWith("cover") || it.startsWith("folder") || it.startsWith("front") } }
            .firstOrNull()?.uri?.toString()
            ?: embedded?.let { bytes -> runCatching { File(context.filesDir, "covers").apply { mkdirs() }.resolve("$id.jpg").apply { writeBytes(bytes) }.let { Uri.fromFile(it).toString() } }.getOrNull() }
            ?: ""
        return Book(id = id, title = album.ifBlank { root.name ?: "Книга" }, author = artist, folderUri = tree.toString(), chapters = chapters, cover = cover, added = System.currentTimeMillis())
    }

    fun release(context: Context, book: Book) {
        runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(book.folderUri), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        runCatching { File(context.filesDir, "covers/${book.id}.jpg").delete() }
    }

    private fun collect(dir: DocumentFile, prefix: String, depth: Int, files: MutableList<Pair<String, DocumentFile>>, pictures: MutableList<DocumentFile>) {
        for (child in dir.listFiles()) {
            val name = child.name ?: continue
            if (child.isDirectory) { if (depth < 2) collect(child, "$prefix$name/", depth + 1, files, pictures); continue }
            val ext = name.substringAfterLast('.', "").lowercase()
            when (ext) {
                in audio -> files += "$prefix$name" to child
                in images -> if (depth == 0) pictures += child
            }
        }
    }

    /** "Глава 2" before "Глава 10": numbers inside names compare by value. */
    fun natural(a: String, b: String): Int {
        val re = Regex("\\d+|\\D+")
        val x = re.findAll(a.lowercase()).map { it.value }.toList()
        val y = re.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val p = x[i]; val q = y[i]
            val c = if (p[0].isDigit() && q[0].isDigit()) (p.toBigInteger().compareTo(q.toBigInteger())).takeIf { it != 0 } ?: p.length.compareTo(q.length) else p.compareTo(q)
            if (c != 0) return c
        }
        return x.size.compareTo(y.size)
    }
}
