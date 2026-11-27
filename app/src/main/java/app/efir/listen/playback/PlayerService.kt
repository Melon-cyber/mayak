package app.efir.listen.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.efir.listen.EfirApp
import app.efir.listen.data.Progress
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Plays in the background with the notification and lock-screen controls.
 * It also remembers where the listener stopped, so every episode and book resumes at the same place.
 */
@OptIn(UnstableApi::class)
class PlayerService : MediaSessionService() {
    private val app get() = application as EfirApp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val data = DefaultDataSource.Factory(this, OkHttpDataSource.Factory(app.http))
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(data))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(30_000)
            .build()
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        session = MediaSession.Builder(this, player)
            .setCallback(object : MediaSession.Callback {
                // Items from the app arrive without their address; it travels in request metadata.
                override fun onAddMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> =
                    Futures.immediateFuture(mediaItems.map { item -> item.requestMetadata.mediaUri?.let { item.buildUpon().setUri(it).build() } ?: item }.toMutableList())
            })
            .apply { open?.let(::setSessionActivity) }
            .build()
        Companion.player = player

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    if (app.sleepUntil.value == EfirApp.SLEEP_END_OF_ITEM) { player.pause(); app.sleepUntil.value = 0 }
                }
                save()
                widget()
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    finishCurrent()
                    if (app.sleepUntil.value == EfirApp.SLEEP_END_OF_ITEM) app.sleepUntil.value = 0
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (!isPlaying) save(); widget() }
        })
        scope.launch {
            app.store.settings.collect { s ->
                player.setPlaybackSpeed(s.speed.coerceIn(0.5f, 3f))
                player.skipSilenceEnabled = s.skipSilence
            }
        }
        scope.launch {
            var tick = 0
            while (isActive) {
                delay(1_000)
                val until = app.sleepUntil.value
                if (until > 0) {
                    val left = until - System.currentTimeMillis()
                    // The last ten seconds fade out, so falling asleep is not interrupted by a sudden stop.
                    player.volume = (left / 10_000f).coerceIn(0f, 1f)
                    if (left <= 0) { player.pause(); player.volume = 1f; app.sleepUntil.value = 0 }
                } else if (player.volume < 1f) player.volume = 1f
                if (++tick % 5 == 0 && player.isPlaying) save()
                if (tick % 30 == 0 && player.isPlaying) widget()
                skipEnding()
            }
        }
    }

    /** With "skip the ending" set for the podcast, the episode ends that many seconds early and counts as heard. */
    private fun skipEnding() {
        if (!player.isPlaying) return
        val item = player.currentMediaItem ?: return
        val (key, _) = parseMediaId(item.mediaId)
        if (!key.startsWith("ep:")) return
        val feed = app.store.episode(key.removePrefix("ep:"))?.feedUrl ?: return
        val skip = app.store.settings.value.show(feed).skipEnd * 1000L
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return
        if (skip <= 0 || duration < skip * 2) return
        if (player.currentPosition >= duration - skip) {
            finishCurrent()
            player.pause()
            if (app.sleepUntil.value == EfirApp.SLEEP_END_OF_ITEM) app.sleepUntil.value = 0
        }
    }

    /** Remembers the place in the current episode or book. */
    private fun save() {
        val item = player.currentMediaItem ?: return
        val (key, chapter) = parseMediaId(item.mediaId)
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
        val position = player.currentPosition.coerceAtLeast(0)
        // While nothing is loaded yet the position is not real; keep what was saved.
        if (player.playbackState == Player.STATE_IDLE) return
        val nearEnd = duration > 0 && !key.startsWith("book:") && duration - position < 20_000 && position > 60_000
        app.store.saveProgress(key, Progress(position, duration, finished = nearEnd, chapter = chapter))
    }

    private fun finishCurrent() {
        val item = player.currentMediaItem ?: return
        val (key, chapter) = parseMediaId(item.mediaId)
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
        // A finished book starts from the beginning next time; a finished episode is marked as heard.
        app.store.saveProgress(key, Progress(0, duration, finished = true, chapter = if (key.startsWith("book:")) 0 else chapter))
    }

    private fun widget() { runCatching { ContinueWidget.refresh(this) } }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) { save(); stopSelf() }
    }

    override fun onDestroy() {
        if (::player.isInitialized) save()
        scope.cancel()
        session?.run { player.release(); release() }
        session = null
        Companion.player = null
        widget()
        super.onDestroy()
    }

    companion object {
        /** The running player, for the widget's play and pause; null while the service is not running. */
        @Volatile var player: Player? = null
            private set
    }
}
