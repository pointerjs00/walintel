package pt.walintel.ui.wishlist.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.ui.components.EuroSheet
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.navigation.PhoneReadRoute
import pt.walintel.ui.navigation.ScreenHeader
import pt.walintel.ui.wishlist.NoticeEffect
import pt.walintel.ui.wishlist.WishlistProblem
import pt.walintel.ui.wishlist.problemText
import pt.walintel.ui.wishlist.toProblem
import pt.walintel.wishlist.ApiError
import pt.walintel.wishlist.phone.Phase
import pt.walintel.wishlist.phone.SessionState

/** Snapshots of the page while it is being read, besides the one when it finishes loading. */
private const val SNAPSHOT_EVERY_MS = 1_500L
private const val TICK_EVERY_MS = 1_000L

@Composable
fun PhoneReadDestination(
    route: PhoneReadRoute,
    contentPadding: PaddingValues,
    onClose: () -> Unit,
    viewModel: PhoneReadViewModel = hiltViewModel<PhoneReadViewModel, PhoneReadViewModel.Factory>(
        creationCallback = { factory -> factory.create(route.offerIds) },
    ),
    host: PageHost = remember { WebViewPageHost() },
) {
    val check by viewModel.check.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    if (check != ServerCheck.Passed) {
        ServerCheckScreen(check, viewModel::retryCheck, contentPadding, onClose)
    } else {
        PhoneReadScreen(state, notice, host, viewModel, contentPadding, onClose)
    }
}

object PhoneReadTags {
    const val SENDING = "phone-read-sending"
}

/**
 * «Atualizar preços»: the due offers' store pages, one at a time, in a page the user sees and can
 * use (a store's verification is theirs to solve). Each page is read when it finishes loading and
 * every 1,5 s; a price is sent to the server and the next offer opens. Without a price the user can
 * write it or skip; at the end, what was updated and what failed.
 */
@Composable
private fun PhoneReadScreen(
    state: SessionState?,
    notice: WishlistProblem?,
    host: PageHost,
    viewModel: PhoneReadViewModel,
    contentPadding: PaddingValues,
    onClose: () -> Unit,
) {
    val phase = state?.phase
    val current = state?.current?.takeIf { phase != Phase.DONE }
    val reading = phase == Phase.LOADING || phase == Phase.CHALLENGE
    val scope = rememberCoroutineScope()
    // The offer last asked of the view, and the one whose page the view has started showing since:
    // until then whatever the view shows is the previous page, which must not be read for this offer.
    var requested by remember { mutableStateOf<Long?>(null) }
    var onPage by remember { mutableStateOf<Long?>(null) }
    var pricing by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    NoticeEffect(notice, snackbar, viewModel::noticeShown)

    // Nothing is read in the background: the loops stop, the page pauses, and so does the session's clock.
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(viewModel, host) {
        resumed = true
        viewModel.onResume()
        host.resume()
        onPauseOrDispose {
            resumed = false
            viewModel.onPause()
            host.pause()
        }
    }

    suspend fun readPage(offerId: Long) {
        val (html, url) = host.snapshot() ?: return
        if (onPage == offerId) viewModel.onSnapshot(offerId, html, url)
    }

    // Pages load only in front: an offer reached while in the background loads once the app is back.
    LaunchedEffect(current?.offerId, resumed) {
        val offer = current ?: return@LaunchedEffect
        if (!resumed || requested == offer.offerId) return@LaunchedEffect
        onPage = null
        requested = offer.offerId
        host.load(offer.url)
    }
    LaunchedEffect(current?.offerId, resumed) {
        if (current == null || !resumed) return@LaunchedEffect
        while (true) {
            delay(TICK_EVERY_MS)
            viewModel.onTick()
        }
    }
    LaunchedEffect(onPage, reading, resumed) {
        val offerId = onPage ?: return@LaunchedEffect
        if (!reading || !resumed) return@LaunchedEffect
        while (true) {
            delay(SNAPSHOT_EVERY_MS)
            readPage(offerId)
        }
    }

    Box(Modifier.fillMaxSize().padding(contentPadding)) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader(stringResource(R.string.phone_read_title), onClose) {
                if (reading) {
                    TextButton(onClick = viewModel::skip) { Text(stringResource(R.string.phone_read_skip)) }
                }
            }
            when {
                state == null -> Unit
                phase == Phase.DONE -> Summary(state, onClose)
                current != null -> {
                    Column(
                        Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            stringResource(R.string.phone_read_progress, state.index + 1, state.total, current.store),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (phase == Phase.SENDING) {
                            // The price is on its way to the server.
                            LinearProgressIndicator(Modifier.fillMaxWidth().testTag(PhoneReadTags.SENDING))
                        } else {
                            LinearProgressIndicator(
                                progress = { state.index.toFloat() / state.total },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        PhaseBanner(state, viewModel, onWritePrice = { pricing = true })
                    }
                    host.Page(
                        onStarted = {
                            requested?.let {
                                onPage = it
                                viewModel.onPageStarted(it)
                            }
                        },
                        onFinished = { if (resumed) onPage?.let { scope.launch { readPage(it) } } },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    // The same sheet as a product's «preço à mão»; it goes away if the session moves on meanwhile.
    LaunchedEffect(phase) { if (phase != Phase.NO_PRICE) pricing = false }
    if (pricing && current != null && phase == Phase.NO_PRICE) {
        EuroSheet(
            label = stringResource(R.string.wishlist_manual_price_label),
            currentCents = null,
            onSave = viewModel::manualPrice,
            onDismiss = { pricing = false },
        ) {
            Text(stringResource(R.string.wishlist_manual_price_title, current.store), style = MaterialTheme.typography.titleLarge)
        }
    }
}

/**
 * Before any page: the server is missing, too old, or out of reach. Texts as in the server's settings;
 * «Tentar outra vez» only without a connection.
 */
@Composable
private fun ServerCheckScreen(check: ServerCheck, onRetry: () -> Unit, contentPadding: PaddingValues, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        ScreenHeader(stringResource(R.string.phone_read_title), onClose)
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

/** The server's refusal in words: its own message, or the settings' text for a wrong code or no server. */
@Composable
private fun serverErrorText(error: ApiError?): String =
    error?.toProblem()?.let { problemText(it) } ?: stringResource(R.string.wishlist_no_server_title)

@Composable
private fun PhaseBanner(state: SessionState, viewModel: PhoneReadViewModel, onWritePrice: () -> Unit) {
    val phase = state.phase
    val text = when (phase) {
        Phase.CHALLENGE -> stringResource(R.string.phone_read_challenge)
        Phase.NO_PRICE -> stringResource(R.string.phone_read_no_price)
        Phase.OTHER_PRODUCT -> stringResource(R.string.phone_read_other_product)
        Phase.UNREACHABLE -> stringResource(R.string.phone_read_unreachable)
        Phase.SERVER_ERROR -> serverErrorText(state.error)
        else -> return
    }
    val problem = phase != Phase.CHALLENGE
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (problem) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (problem) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (problem) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    when (phase) {
                        Phase.NO_PRICE -> OutlinedButton(onClick = onWritePrice) {
                            Text(stringResource(R.string.phone_read_write_price))
                        }
                        else -> Unit
                    }
                    if (state.canRetry) {
                        OutlinedButton(onClick = viewModel::retry) { Text(stringResource(R.string.phone_read_retry)) }
                    }
                    TextButton(onClick = viewModel::skip) { Text(stringResource(R.string.phone_read_skip)) }
                }
            }
        }
    }
}

/** «1 atualizado · 2 falharam» (a part that is 0 is left out), or «Nada para atualizar». */
@Composable
private fun Summary(state: SessionState, onClose: () -> Unit) {
    val parts = buildList {
        if (state.updated > 0) add(pluralStringResource(R.plurals.phone_read_updated, state.updated, state.updated))
        if (state.failed > 0) add(pluralStringResource(R.plurals.phone_read_failed, state.failed, state.failed))
    }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Text(
            if (parts.isEmpty()) stringResource(R.string.phone_read_nothing) else parts.joinToString(" · "),
            style = MaterialTheme.typography.titleLarge,
        )
        PrimaryButton(text = stringResource(R.string.phone_read_close), onClick = onClose, modifier = Modifier.fillMaxWidth())
    }
}
