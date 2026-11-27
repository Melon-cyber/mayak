package app.efir.listen

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.efir.listen.ui.EfirRoot
import app.efir.listen.ui.EfirTheme

class MainActivity : ComponentActivity() {
    private val model: AppViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        setContent { EfirTheme { EfirRoot(model) } }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }
    /** A podcast link shared from a browser or another app subscribes to it. */
    private fun handle(intent: Intent?) {
        if (intent?.action == ACTION_RESUME) { model.resumeLast(); return }
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") intent.getStringExtra(Intent.EXTRA_TEXT)?.let(model::receiveShared)
    }
    companion object {
        /** The widget's ▶: continue what was heard last. */
        const val ACTION_RESUME = "app.efir.listen.RESUME"
    }
}
