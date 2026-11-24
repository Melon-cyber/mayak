package app.efir.listen.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** Saves episodes to the phone for listening without internet. */
class Downloads(context: Context, private val http: OkHttpClient, private val store: Store, private val scope: CoroutineScope) {
    private val dir = File(context.filesDir, "episodes").apply { mkdirs() }
    private val jobs = ConcurrentHashMap<String, Job>()
    private val mActive = MutableStateFlow<Map<String, Float>>(emptyMap())
    /** Episodes downloading now: id → share done (0..1, or -1 while the size is unknown). */
    val active: StateFlow<Map<String, Float>> = mActive.asStateFlow()
    private val mFailed = MutableStateFlow<Set<String>>(emptySet())
    val failed: StateFlow<Set<String>> = mFailed.asStateFlow()

    fun file(id: String): File? = store.downloaded.value[id]?.let { File(dir, it) }?.takeIf { it.isFile }

    fun start(episode: Episode) {
        if (jobs[episode.id]?.isActive == true || file(episode.id) != null) return
        mFailed.update { it - episode.id }
        mActive.update { it + (episode.id to -1f) }
        jobs[episode.id] = scope.launch(Dispatchers.IO) {
            val name = fileName(episode)
            val temp = File(dir, "$name.part")
            try {
                http.newCall(Request.Builder().url(episode.audioUrl).build()).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val body = response.body ?: throw IOException("Пустой ответ")
                    val total = body.contentLength()
                    var done = 0L
                    var lastShown = 0L
                    body.byteStream().use { input ->
                        temp.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                if (!isActive) throw CancellationException()
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                done += read
                                if (done - lastShown > 256 * 1024) {
                                    lastShown = done
                                    mActive.update { it + (episode.id to if (total > 0) done.toFloat() / total else -1f) }
                                }
                            }
                        }
                    }
                }
                val target = File(dir, name)
                if (!temp.renameTo(target)) throw IOException("Не удалось сохранить файл")
                store.setDownloaded(episode.id, name)
            } catch (e: CancellationException) {
                temp.delete(); throw e
            } catch (e: Exception) {
                temp.delete(); mFailed.update { it + episode.id }
            } finally {
                mActive.update { it - episode.id }
                jobs.remove(episode.id)
            }
        }
    }

    /** Starts a download and waits for it; true when the file is on the phone. */
    suspend fun startAndWait(episode: Episode): Boolean {
        start(episode)
        jobs[episode.id]?.join()
        return file(episode.id) != null
    }

    fun cancel(id: String) { jobs.remove(id)?.cancel(); mActive.update { it - id } }

    fun delete(id: String) {
        cancel(id)
        file(id)?.delete()
        store.setDownloaded(id, null)
    }

    fun usedBytes(): Long = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }?.sumOf { it.length() } ?: 0

    private fun fileName(episode: Episode): String {
        val hash = MessageDigest.getInstance("SHA-1").digest(episode.id.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
        val ext = episode.audioUrl.substringBefore('?').substringAfterLast('.', "").lowercase().takeIf { it in setOf("mp3", "m4a", "aac", "ogg", "opus", "mp4") } ?: "mp3"
        return "$hash.$ext"
    }
}
