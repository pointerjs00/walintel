package pt.walintel.ui.theme

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** How long start-up waits for the saved theme before drawing with the default. */
const val THEME_READ_TIMEOUT_MS = 1_500L

/**
 * [saved] as the app should use it at start-up: if nothing arrives within [timeoutMs] (or the
 * read fails), [ThemeMode.DARK] is used so the UI always draws; a saved value that arrives later
 * still replaces it.
 */
fun themeWithFallback(saved: Flow<ThemeMode>, timeoutMs: Long = THEME_READ_TIMEOUT_MS): Flow<ThemeMode> =
    channelFlow {
        val fallback = launch {
            delay(timeoutMs)
            send(ThemeMode.DARK)
        }
        saved
            .catch { emit(ThemeMode.DARK) }
            .collect { mode ->
                fallback.cancel()
                send(mode)
            }
    }.distinctUntilChanged()
