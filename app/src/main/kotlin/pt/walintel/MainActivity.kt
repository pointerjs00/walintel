package pt.walintel

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pt.walintel.data.SettingsRepository
import pt.walintel.platform.IncomingFiles
import pt.walintel.platform.IncomingLink
import pt.walintel.platform.IncomingLinks
import pt.walintel.platform.toIncomingLink
import pt.walintel.recap.takeRecapMonth
import pt.walintel.security.AppLock
import pt.walintel.security.DeviceLock
import pt.walintel.security.LockState
import pt.walintel.ui.importing.ImportFlow
import pt.walintel.ui.lock.LockGate
import pt.walintel.ui.lock.rememberLockPrompt
import pt.walintel.ui.navigation.WalIntelRoot
import pt.walintel.ui.theme.ThemeMode
import pt.walintel.ui.theme.WalIntelTheme
import pt.walintel.ui.theme.isDark
import pt.walintel.ui.theme.themeWithFallback
import pt.walintel.ui.update.UpdateFlow
import java.time.YearMonth
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var incomingFiles: IncomingFiles

    @Inject lateinit var incomingLinks: IncomingLinks

    @Inject lateinit var settings: SettingsRepository

    @Inject lateinit var appLock: AppLock

    @Inject lateinit var deviceLock: DeviceLock

    @Volatile private var themeRead = false

    @Volatile private var lockRead = false

    /** The month whose recap a notification asked to open; cleared once the shell opens it. */
    private var recapRequest by mutableStateOf<YearMonth?>(null)

    /**
     * The lock as the UI sees it, mirrored straight from [AppLock] on the main thread: when the app
     * comes back after the time limit, LOCKED is here before the first frame is drawn, so the app's
     * content never shows for a frame. (A lifecycle-bound collector would only restart after the
     * activity is started and could hand it over a frame late.)
     */
    private var lockState by mutableStateOf(LockState.UNKNOWN)

    private var promptKey by mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        // The splash stays until the saved theme has been read, so a light-theme user never sees
        // a dark first frame. The flag flips on a background thread: a held splash keeps the
        // main thread redrawing, so it must not wait for the main thread.
        // The same for the lock: until it is known, nothing (not even the lock screen) is drawn.
        installSplashScreen().setKeepOnScreenCondition { !themeRead || !lockRead }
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
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                appLock.state.first { it != LockState.UNKNOWN }
            } finally {
                lockRead = true
            }
        }
        lifecycleScope.launch(Dispatchers.Main.immediate, start = CoroutineStart.UNDISPATCHED) {
            appLock.state.collect { lockState = it }
        }
        lifecycleScope.launch(Dispatchers.Main.immediate, start = CoroutineStart.UNDISPATCHED) {
            appLock.promptKey.collect { promptKey = it }
        }
        // With the lock on (and a screen lock on the phone, or it never locks), the app's thumbnail
        // in Recentes is hidden; screenshots still work.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            lifecycleScope.launch {
                settings.appLock.collect { on -> setRecentsScreenshotEnabled(!(on && deviceLock.isAvailable())) }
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
            var lockError by rememberSaveable { mutableStateOf<String?>(null) }
            // The prompt tells the AppLock itself how it ended (a success unlocks).
            val authenticate = rememberLockPrompt(appLock) { result -> lockError = result.message }
            WalIntelTheme(mode) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    // While locked the app is not composed: a file received, a recap asked for or a
                    // wishlist link waits for it (the import flow, the recap request and the link live inside).
                    LockGate(lockState, promptKey, onAuthenticate = authenticate, error = lockError) {
                        val waiting by incomingLinks.links.collectAsStateWithLifecycle()
                        var link by remember { mutableStateOf<IncomingLink?>(null) }
                        LaunchedEffect(waiting) { if (waiting != null) incomingLinks.take()?.let { link = it } }
                        WalIntelRoot(
                            mode,
                            importFlow = { onClassify -> ImportFlow(incomingFiles, onClassify) },
                            recapRequest = recapRequest,
                            onRecapOpened = { recapRequest = null },
                            incomingLink = link,
                            onIncomingLinkHandled = { link = null },
                            updateFlow = { UpdateFlow() },
                        )
                    }
                }
            }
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
        intent?.toIncomingLink()?.let(incomingLinks::offer)
        val uri = intent?.incomingUri() ?: return
        incomingFiles.receive(contentResolver, uri)
    }
}

private const val PENDING_RECAP = "pendingRecap"

private fun Intent.incomingUri(): Uri? = when (action) {
    // The pairing link (walintel://) is not a file: IncomingLinks takes it.
    Intent.ACTION_VIEW -> data?.takeIf { it.scheme != "walintel" }
    Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)
    else -> null
}
