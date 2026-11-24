package app.efir.listen.data

import android.content.Context
import android.net.ConnectivityManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.efir.listen.EfirApp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.TimeUnit

/** Settings of one podcast: download new episodes by itself, skip the intro and the ending. */
data class ShowSettings(
    val autoDownload: Boolean = false,
    /** Seconds skipped at the start of each episode. */
    val skipStart: Int = 0,
    /** Seconds left out at the end: the episode counts as heard that much earlier. */
    val skipEnd: Int = 0,
)

/**
 * New episodes of podcasts with auto-download turned on come to the phone by themselves (by default only over Wi-Fi),
 * and episodes already heard free the space a day later.
 */
object AutoDownload {
    private const val WORK = "mayak-refresh"
    /** How many of the newest episodes of each podcast are kept downloaded. */
    private const val NEWEST = 2
    private const val FRESH_DAYS = 14L

    /** Checks feeds every few hours in the background, on Wi-Fi if the listener wants it so. */
    fun schedule(context: Context, wifiOnly: Boolean) {
        val request = PeriodicWorkRequestBuilder<RefreshWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun networkAllowed(context: Context, wifiOnly: Boolean): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        if (cm.activeNetwork == null) return false
        return !wifiOnly || !cm.isActiveNetworkMetered
    }

    /** Episodes to download now: the newest not-yet-heard ones of each auto-download podcast. */
    fun wanted(store: Store, now: Long = System.currentTimeMillis()): List<Episode> {
        val s = store.settings.value
        val done = s.autoDone.toSet()
        return store.podcasts.value.filter { s.shows[it.feedUrl]?.autoDownload == true }.flatMap { p ->
            store.episodes.value[p.feedUrl].orEmpty().sortedByDescending { it.published }.take(NEWEST)
                .filter { e -> e.id !in done && e.id !in store.downloaded.value && store.progress.value[e.key]?.finished != true &&
                    (e.published == 0L || now - e.published < TimeUnit.DAYS.toMillis(FRESH_DAYS)) }
        }
    }

    /** Downloads what is wanted and waits for it. Returns how many episodes arrived. */
    suspend fun download(app: EfirApp): Int {
        val s = app.store.settings.value
        if (!networkAllowed(app, s.wifiOnly)) return 0
        var got = 0
        for (e in wanted(app.store)) {
            if (app.downloads.startAndWait(e)) {
                got++
                app.store.settings { it.copy(autoDone = (it.autoDone + e.id).takeLast(1000)) }
            }
        }
        return got
    }

    /** Deletes downloads of episodes heard more than a day ago. */
    fun cleanUp(app: EfirApp, now: Long = System.currentTimeMillis()) {
        if (!app.store.settings.value.autoDelete) return
        val progress = app.store.progress.value
        app.store.downloaded.value.keys.toList().forEach { id ->
            val p = progress[episodeKey(id)] ?: return@forEach
            if (p.finished && now - p.updated > TimeUnit.DAYS.toMillis(1)) app.downloads.delete(id)
        }
    }

    /** Refreshes the feeds of auto-download podcasts. */
    suspend fun refresh(app: EfirApp) = coroutineScope {
        val shows = app.store.settings.value.shows
        val gate = Semaphore(4)
        app.store.podcasts.value.filter { shows[it.feedUrl]?.autoDownload == true }.map { podcast ->
            async { gate.withPermit { runCatching { app.feeds.fetch(podcast.feedUrl) }.onSuccess { (fresh, list) -> app.store.subscribe(fresh.copy(feedUrl = podcast.feedUrl), list) } } }
        }.awaitAll()
    }
}

class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as EfirApp
        AutoDownload.cleanUp(app)
        if (app.store.settings.value.shows.values.none { it.autoDownload }) return Result.success()
        AutoDownload.refresh(app)
        AutoDownload.download(app)
        return Result.success()
    }
}
