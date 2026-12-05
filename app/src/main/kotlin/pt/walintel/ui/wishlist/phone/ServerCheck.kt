package pt.walintel.ui.wishlist.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.navigation.ScreenHeader
import pt.walintel.ui.wishlist.WishlistProblem
import pt.walintel.ui.wishlist.problemText
import pt.walintel.ui.wishlist.toProblem
import pt.walintel.wishlist.ApiError

/**
 * The check before a phone screen («Atualizar preços», «Procurar noutras lojas») loads anything: an
 * old server would answer every request with a 404. Only [Passed] starts the work; [Unreachable] can
 * be tried again; the others only close.
 */
sealed interface ServerCheck {
    data object Checking : ServerCheck
    data object Passed : ServerCheck
    data object Unreachable : ServerCheck
    data object NotConfigured : ServerCheck

    /** The server answered but cannot be used (another API version, mostly). */
    data class Refused(val problem: WishlistProblem) : ServerCheck
}

/** What [error] (from the server's `/info`) means for the check; null is [ServerCheck.Passed]. */
internal fun serverCheckOf(error: Throwable?): ServerCheck = when (error) {
    null -> ServerCheck.Passed
    is ApiError.NotConfigured -> ServerCheck.NotConfigured
    is ApiError.Unreachable, is ApiError.Slow -> ServerCheck.Unreachable
    is ApiError -> error.toProblem()?.let { ServerCheck.Refused(it) } ?: ServerCheck.Unreachable
    else -> ServerCheck.Unreachable
}

/**
 * Checks the server once in [scope] and calls [onPassed] when it [ServerCheck.Passed]; shared by the
 * view models of the phone screens. Every call is made from the main thread.
 */
internal class ServerCheckGate(
    private val scope: CoroutineScope,
    private val checkServer: suspend () -> Result<Unit>,
    private val onPassed: suspend () -> Unit,
) {
    private val _check = MutableStateFlow<ServerCheck>(ServerCheck.Checking)
    val check: StateFlow<ServerCheck> = _check.asStateFlow()

    fun start() {
        _check.value = ServerCheck.Checking
        scope.launch {
            val result = serverCheckOf(checkServer().exceptionOrNull())
            _check.value = result
            if (result == ServerCheck.Passed) onPassed()
        }
    }

    /** «Tentar outra vez» after [ServerCheck.Unreachable]. */
    fun retry() {
        if (_check.value == ServerCheck.Unreachable) start()
    }
}

/**
 * Before any page: the server is missing, too old, or out of reach. Texts as in the server's settings;
 * «Tentar outra vez» only without a connection.
 */
@Composable
internal fun ServerCheckScreen(
    title: String,
    check: ServerCheck,
    onRetry: () -> Unit,
    contentPadding: PaddingValues,
    onClose: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        ScreenHeader(title, onClose)
        val text = when (check) {
            ServerCheck.Checking, ServerCheck.Passed -> return@Column
            ServerCheck.Unreachable -> stringResource(R.string.phone_read_unreachable)
            ServerCheck.NotConfigured -> stringResource(R.string.wishlist_no_server_title)
            is ServerCheck.Refused -> problemText(check.problem)
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Text(text, style = MaterialTheme.typography.titleLarge)
            if (check == ServerCheck.Unreachable) {
                OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.phone_read_retry))
                }
            }
            PrimaryButton(text = stringResource(R.string.phone_read_close), onClick = onClose, modifier = Modifier.fillMaxWidth())
        }
    }
}
