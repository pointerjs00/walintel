package pt.walintel.ui.lock

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.security.LockState
import pt.walintel.ui.components.PrimaryButton

/**
 * The app behind the lock: nothing while the setting is being read ([LockState.UNKNOWN]), the
 * [LockScreen] while [LockState.LOCKED] (the app's [content] is not composed at all, so nothing of
 * it can show) and the [content] once [LockState.UNLOCKED].
 *
 * The content's saved state (the back stack, scroll positions, …) is kept while it is away, so
 * unlocking returns to the screen that was open. The lock screen asks [onAuthenticate] by itself
 * once for each [promptKey] (AppLock changes it in a new process and on each return from the
 * background), so a rotation does not ask over the prompt already open and cancelling the system's
 * PIN screen does not reopen it; «Desbloquear» always asks. [error] is the system's message for
 * the last failed attempt, if any.
 */
@Composable
fun LockGate(
    state: LockState,
    promptKey: Long,
    onAuthenticate: () -> Unit,
    error: String?,
    content: @Composable () -> Unit,
) {
    val holder = rememberSaveableStateHolder()
    when (state) {
        LockState.UNKNOWN -> Unit
        LockState.LOCKED -> {
            // Saved, so it survives a rotation; it leaves the composition with the lock screen.
            var askedFor by rememberSaveable { mutableStateOf<Long?>(null) }
            val authenticate by rememberUpdatedState(onAuthenticate)
            LaunchedEffect(promptKey) {
                if (askedFor != promptKey) {
                    askedFor = promptKey
                    authenticate()
                }
            }
            LockScreen(onUnlock = onAuthenticate, error = error)
        }
        LockState.UNLOCKED -> holder.SaveableStateProvider(APP_KEY) { content() }
    }
}

private const val APP_KEY = "app"

@Composable
fun LockScreen(onUnlock: () -> Unit, error: String?, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Decorative: the name below says what it is.
            Image(
                painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.size(144.dp),
            )
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            PrimaryButton(
                text = stringResource(R.string.lock_unlock),
                onClick = onUnlock,
                icon = "lock_open",
                modifier = Modifier.padding(top = 16.dp),
            )
            if (error != null) {
                Text(
                    error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}
