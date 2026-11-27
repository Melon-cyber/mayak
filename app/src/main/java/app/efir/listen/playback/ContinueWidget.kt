package app.efir.listen.playback

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.media3.common.C
import androidx.media3.common.Player
import app.efir.listen.EfirApp
import app.efir.listen.MainActivity
import app.efir.listen.R
import app.efir.listen.data.Book
import app.efir.listen.data.Episode
import app.efir.listen.data.Store
import app.efir.listen.data.fraction
import app.efir.listen.data.formatDuration

/** The episode or book heard last and not finished yet. */
data class LastHeard(val title: String, val from: String, val fraction: Float, val leftMs: Long, val episode: Episode? = null, val book: Book? = null)

fun Store.lastHeard(): LastHeard? {
    val entries = progress.value.entries.filter { !it.value.finished && (it.value.positionMs > 15_000 || it.value.chapter > 0) }
        .sortedByDescending { it.value.updated }
    for ((key, p) in entries) {
        if (key.startsWith("book:")) {
            val b = book(key.removePrefix("book:")) ?: continue
            val f = b.fraction(p)
            val title = b.chapters.getOrNull(p.chapter)?.title?.takeIf { b.chapters.size > 1 }?.let { "${b.title} · $it" } ?: b.title
            return LastHeard(title, b.author.ifBlank { "Аудиокнига" }, f, if (b.totalMs > 0) (b.totalMs * (1 - f)).toLong() else 0, book = b)
        } else {
            val e = episode(key.removePrefix("ep:")) ?: continue
            val total = p.durationMs.takeIf { it > 0 } ?: e.durationMs
            return LastHeard(e.title, podcast(e.feedUrl)?.title.orEmpty(), p.fraction(e.durationMs), (total - p.positionMs).coerceAtLeast(0), episode = e)
        }
    }
    return null
}

/**
 * Home-screen widget «Продолжить слушать»: what was heard last, how much is left, and one button.
 * While the player is alive the button plays and pauses right on the home screen;
 * otherwise it opens Маяк, which starts the last episode or book from where it stopped.
 */
class ContinueWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)

    companion object {
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, ContinueWidget::class.java))
            if (ids.isEmpty()) return
            val store = (context.applicationContext as EfirApp).store
            val player = PlayerService.player
            val item = player?.currentMediaItem
            val playing = player?.isPlaying == true
            val views = RemoteViews(context.packageName, R.layout.widget_continue)
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.root, open)

            if (player != null && item != null) {
                val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: item.mediaMetadata.extras?.getLong("duration") ?: 0
                val position = player.currentPosition.coerceAtLeast(0)
                views.setTextViewText(R.id.label, if (playing) "Сейчас играет" else "На паузе")
                views.setTextViewText(R.id.title, item.mediaMetadata.title ?: "")
                views.setTextViewText(R.id.from, item.mediaMetadata.artist ?: "")
                views.setProgressBar(R.id.progress, 1000, if (duration > 0) (position * 1000 / duration).toInt() else 0, false)
                views.setTextViewText(R.id.left, if (duration > position) "осталось ${formatDuration(duration - position)}" else "")
                views.setTextViewText(R.id.button, if (playing) "⏸" else "▶")
                views.setContentDescription(R.id.button, if (playing) "Пауза" else "Слушать")
                views.setOnClickPendingIntent(R.id.button, PendingIntent.getBroadcast(context, 3,
                    Intent(context, ToggleReceiver::class.java), PendingIntent.FLAG_IMMUTABLE))
            } else {
                val last = store.lastHeard()
                views.setTextViewText(R.id.label, "Продолжить слушать")
                views.setTextViewText(R.id.title, last?.title ?: "Пока нечего продолжать")
                views.setTextViewText(R.id.from, last?.from ?: "Включи выпуск или книгу в Маяке")
                views.setProgressBar(R.id.progress, 1000, ((last?.fraction ?: 0f) * 1000).toInt(), false)
                views.setTextViewText(R.id.left, last?.leftMs?.takeIf { it > 0 }?.let { "осталось ${formatDuration(it)}" } ?: "")
                views.setTextViewText(R.id.button, "▶")
                views.setContentDescription(R.id.button, "Продолжить")
                views.setOnClickPendingIntent(R.id.button, if (last == null) open else PendingIntent.getActivity(context, 2,
                    Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_RESUME).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE))
            }
            manager.updateAppWidget(ids, views)
        }
    }
}

/** Play or pause from the widget while the player is already running. */
class ToggleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val p = PlayerService.player ?: return ContinueWidget.refresh(context)
        if (p.isPlaying) p.pause() else {
            if (p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_ENDED) p.prepare()
            p.play()
        }
    }
}
