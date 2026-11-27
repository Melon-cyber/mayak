package app.efir.listen

import android.app.Application
import app.efir.listen.data.AutoDownload
import app.efir.listen.data.Downloads
import kotlinx.coroutines.launch
import app.efir.listen.data.Feeds
import app.efir.listen.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import app.efir.listen.playback.ContinueWidget
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce

class EfirApp : Application() {
    /** Work that must outlive a screen, such as downloads. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val http: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS)
            .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("User-Agent", "Mayak/${BuildConfig.VERSION_NAME} (Android podcast player)").build()) }
            .build()
    }
    val store by lazy { Store(this) }
    val feeds by lazy { Feeds(http) }
    val downloads by lazy { Downloads(this, http, store, scope) }
    /** Sleep timer shared by the screen and the player: 0 = off, [SLEEP_END_OF_ITEM] = after this episode or chapter, else the time to stop. */
    val sleepUntil = MutableStateFlow(0L)

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        // The widget follows the saved places, books and episodes.
        scope.launch(Dispatchers.Main) { combine(store.progress, store.books, store.episodes) { _, _, _ -> }.debounce(1_500).collect { runCatching { ContinueWidget.refresh(this@EfirApp) } } }
        AutoDownload.schedule(this, store.settings.value.wifiOnly)
        scope.launch { runCatching { AutoDownload.cleanUp(this@EfirApp) } }
    }

    companion object { const val SLEEP_END_OF_ITEM = -1L }
}
