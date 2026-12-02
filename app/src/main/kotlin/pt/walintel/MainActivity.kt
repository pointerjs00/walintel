package pt.walintel

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pt.walintel.data.SettingsRepository
import pt.walintel.platform.IncomingFiles
import pt.walintel.recap.takeRecapMonth
import pt.walintel.ui.importing.ImportFlow
import pt.walintel.ui.navigation.WalIntelRoot
import pt.walintel.ui.theme.ThemeMode
import pt.walintel.ui.theme.isDark
import pt.walintel.ui.theme.themeWithFallback
import pt.walintel.ui.update.UpdateFlow
import java.time.YearMonth
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var incomingFiles: IncomingFiles

    @Inject lateinit var settings: SettingsRepository

    @Volatile private var themeRead = false

    /** The month whose recap a notification asked to open; cleared once the shell opens it. */
    private var recapRequest by mutableStateOf<YearMonth?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // The splash stays until the saved theme has been read, so a light-theme user never sees
        // a dark first frame. The flag flips on a background thread: a held splash keeps the
        // main thread redrawing, so it must not wait for the main thread.
        installSplashScreen().setKeepOnScreenCondition { !themeRead }
        super.onCreate(savedInstanceState)
        // The theme as start-up uses it: the saved one, or DARK if it has not arrived within
        // THEME_READ_TIMEOUT_MS (or cannot be read); a late saved value still replaces it.
        val theme = themeWithFallback(settings.themeMode)
        // The splash is always released, at the latest when the fallback kicks in.
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                theme.first()
            } finally {
                themeRead = true
            }
        }
        setContent {
            // Nothing is drawn until the theme is known, which takes at most the timeout.
            val current by theme.collectAsStateWithLifecycle(initialValue = null as ThemeMode?)
            val mode = current ?: return@setContent
            val dark = mode.isDark()
            // The bar icons follow the app's theme, not the system's.
            DisposableEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            WalIntelRoot(
                mode,
                importFlow = { onClassify -> ImportFlow(incomingFiles, onClassify) },
                recapRequest = recapRequest,
                onRecapOpened = { recapRequest = null },
                updateFlow = { UpdateFlow() },
            )
        }
        // On recreation (rotation) the same intent would import the file again.
        if (savedInstanceState == null) {
            handleIncoming(intent)
            recapRequest = intent?.takeRecapMonth()
        } else {
            recapRequest = savedInstanceState.getString(PENDING_RECAP)?.let(YearMonth::parse)
        }
    }

    /** A recap asked for but not opened yet (the theme is still being read) survives a rotation. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        recapRequest?.let { outState.putString(PENDING_RECAP, it.toString()) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncoming(intent)
        intent.takeRecapMonth()?.let { recapRequest = it }
    }

    private fun handleIncoming(intent: Intent?) {
        val uri = intent?.incomingUri() ?: return
        incomingFiles.receive(contentResolver, uri)
    }
}

private const val PENDING_RECAP = "pendingRecap"

private fun Intent.incomingUri(): Uri? = when (action) {
    Intent.ACTION_VIEW -> data
    Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)
    else -> null
}
