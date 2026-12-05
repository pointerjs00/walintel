package pt.walintel.ui.wishlist.phone

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.util.Log
import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import pt.walintel.core.format.formatEuros
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.navigation.PhoneSearchRoute
import pt.walintel.ui.navigation.ScreenHeader
import pt.walintel.wishlist.phone.Candidate
import pt.walintel.wishlist.phone.SearchPhase
import pt.walintel.wishlist.phone.SearchState

/** Snapshots of the page while the user browses, besides the one when each page finishes loading. */
private const val SEARCH_SNAPSHOT_EVERY_MS = 1_500L

/** Android's clipboard, as a plain text clip labelled with the screen's title. */
@Composable
internal fun rememberClipboardCopy(): (String) -> Unit {
    val context = LocalContext.current
    val label = stringResource(R.string.phone_search_title)
    return remember(context, label) {
        { text -> context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, text)) }
    }
}

/** «Abrir no Chrome»: the phone's browser (Chrome or whichever the user chose); nothing if there is none. */
@Composable
internal fun rememberOpenInBrowser(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { url ->
            try {
                context.startActivity(browserIntent(url))
            } catch (e: ActivityNotFoundException) {
                Log.w("WalIntel", "No browser to open the store's page", e)
            }
        }
    }
}

/**
 * [sharedUrl] is a product link shared to the app («Partilhar → WalIntel») while this screen is on
 * top: it is added to this product, once, and [onSharedUrlHandled] clears it.
 */
@Composable
fun PhoneSearchDestination(
    route: PhoneSearchRoute,
    contentPadding: PaddingValues,
    onClose: () -> Unit,
    viewModel: PhoneSearchViewModel = hiltViewModel<PhoneSearchViewModel, PhoneSearchViewModel.Factory>(
        creationCallback = { factory -> factory.create(route.productId) },
    ),
    host: PageHost = remember { WebViewPageHost() },
    copy: (String) -> Unit = rememberClipboardCopy(),
    openInBrowser: (String) -> Unit = rememberOpenInBrowser(),
    sharedUrl: String? = null,
    onSharedUrlHandled: () -> Unit = {},
) {
    val check by viewModel.check.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val currentOnSharedUrlHandled by rememberUpdatedState(onSharedUrlHandled)
    LaunchedEffect(sharedUrl) {
        val url = sharedUrl ?: return@LaunchedEffect
        viewModel.addShared(url)
        currentOnSharedUrlHandled()
    }
    if (check != ServerCheck.Passed) {
        ServerCheckScreen(stringResource(R.string.phone_search_title), check, viewModel::retryCheck, contentPadding, onClose)
    } else {
        PhoneSearchScreen(state, query, host, copy, openInBrowser, viewModel, contentPadding, onClose)
    }
}

object PhoneSearchTags {
    const val SENDING = "phone-search-sending"
}

/**
 * «Procurar noutras lojas»: each store's search page, one at a time, in a page the user sees and
 * uses (the search is also copied, to paste where the address does not search). The page is read
 * when it finishes loading and every 1,5 s; a price on it is offered as a card, and «Adicionar»
 * sends it and opens the next store. Nothing is loaded or read while the app is in the background.
 * Back goes to the previous page of the same store, and closes the search when there is none.
 */
@Composable
private fun PhoneSearchScreen(
    state: SearchState?,
    query: String?,
    host: PageHost,
    copy: (String) -> Unit,
    openInBrowser: (String) -> Unit,
    viewModel: PhoneSearchViewModel,
    contentPadding: PaddingValues,
    onClose: () -> Unit,
) {
    val phase = state?.phase
    val index = state?.index?.takeIf { phase != SearchPhase.DONE }
    val searchUrl = state?.searchUrl
    val reading = phase == SearchPhase.BROWSING || phase == SearchPhase.CHALLENGE
    val scope = rememberCoroutineScope()
    // The store whose search was last asked of the view, and the one whose pages the view has started
    // showing since: until then whatever the view shows is the previous store's page, not read for this one.
    var requested by remember { mutableStateOf<Int?>(null) }
    var onPage by remember { mutableStateOf<Int?>(null) }
    // Where the current store's pages start in the view's back list: its search is loaded as the entry
    // right after the page on screen then. Back never goes below it, so it never walks into the previous
    // store's pages, whether or not the search page has started or finished loading.
    var floor by remember { mutableStateOf(0) }
    // Back goes to the previous page of this store while there is one; otherwise it closes the search.
    var canGoBack by remember { mutableStateOf(false) }
    fun refreshBack() {
        canGoBack = host.canGoBack() && host.historyIndex() > floor
    }
    val snackbar = remember { SnackbarHostState() }

    // Nothing is read in the background: the loop stops, and the page and the session pause.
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

    suspend fun readPage(storeIndex: Int) {
        // Pages that change their address without loading again also add to the history.
        refreshBack()
        val (html, url) = host.snapshot() ?: return
        if (onPage == storeIndex) viewModel.onSnapshot(storeIndex, html, url)
    }

    // Pages load only in front: a store reached in the background (an answer that came meanwhile)
    // opens once the app is back. The search is copied as the store opens.
    LaunchedEffect(index, resumed) {
        val store = index ?: return@LaunchedEffect
        val url = searchUrl ?: return@LaunchedEffect
        if (!resumed || requested == store) return@LaunchedEffect
        onPage = null
        requested = store
        canGoBack = false
        floor = host.historyIndex() + 1
        host.load(url)
        query?.let(copy)
    }
    LaunchedEffect(onPage, reading, resumed) {
        val storeIndex = onPage ?: return@LaunchedEffect
        if (!reading || !resumed) return@LaunchedEffect
        while (true) {
            delay(SEARCH_SNAPSHOT_EVERY_MS)
            readPage(storeIndex)
        }
    }
    BackHandler(enabled = index != null && canGoBack) {
        host.goBack()
        refreshBack()
    }
    // The server's refusal, once per answer, in the words of «Atualizar preços» (its own text for a refusal).
    val notice = state?.error?.let { serverErrorText(it) } ?: state?.message
    LaunchedEffect(notice) { notice?.let { snackbar.showSnackbar(it) } }
    // A link shared to the app: «Oferta adicionada: Worten», or why it was not added.
    // Numbered, so the same message twice is shown twice; a newer one replaces the one on screen.
    var shared by remember { mutableStateOf<Pair<Int, ShareNotice>?>(null) }
    LaunchedEffect(viewModel) {
        var count = 0
        viewModel.notices.collect { shared = ++count to it }
    }
    val sharedText = when (val s = shared?.second) {
        is ShareNotice.Added -> stringResource(R.string.phone_search_share_added, s.store)
        is ShareNotice.Failed -> serverErrorText(s.error)
        null -> null
    }
    LaunchedEffect(shared) { sharedText?.let { snackbar.showSnackbar(it) } }

    Box(Modifier.fillMaxSize().padding(contentPadding)) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader(stringResource(R.string.phone_search_title), onClose) {
                if (reading) {
                    TextButton(onClick = viewModel::next) { Text(stringResource(R.string.phone_search_next)) }
                }
            }
            when {
                state == null -> Unit
                phase == SearchPhase.DONE -> Summary(state, onClose)
                index != null -> {
                    Column(
                        Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.phone_search_progress, state.store.orEmpty(), index + 1, state.total),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                            )
                            // When the store's verification does not draw here: the same page in the
                            // phone's browser (or the store's search, before any of its pages shows).
                            TextButton(onClick = {
                                val url = host.currentUrl()?.takeIf { onPage == index } ?: searchUrl
                                url?.let(openInBrowser)
                            }) { Text(stringResource(R.string.phone_search_open_browser)) }
                        }
                        Text(stringResource(R.string.phone_search_hint), style = MaterialTheme.typography.bodyMedium)
                        if (requested == index && query != null) {
                            Text(
                                stringResource(R.string.phone_search_copied, query),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        PhaseBanner(phase, viewModel)
                    }
                    host.Page(
                        onStarted = {
                            requested?.let { onPage = it }
                            refreshBack()
                        },
                        onFinished = {
                            refreshBack()
                            if (resumed) onPage?.let { scope.launch { readPage(it) } }
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                    val candidate = state.candidate
                    // Without the server the card stays in sight: «Tentar outra vez» sends it, «Não é este» drops it.
                    if (candidate != null && phase != SearchPhase.CHALLENGE) {
                        CandidateCard(candidate, state.store.orEmpty(), state.phase, viewModel)
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

/** The store's verification (as in «Atualizar preços»), or no answer from the server with a retry. */
@Composable
private fun PhaseBanner(phase: SearchPhase?, viewModel: PhoneSearchViewModel) {
    val text = when (phase) {
        SearchPhase.CHALLENGE -> stringResource(R.string.phone_read_challenge)
        SearchPhase.UNREACHABLE -> stringResource(R.string.phone_read_unreachable)
        else -> return
    }
    val problem = phase == SearchPhase.UNREACHABLE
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
                    OutlinedButton(onClick = viewModel::retry) { Text(stringResource(R.string.phone_read_retry)) }
                    TextButton(onClick = viewModel::next) { Text(stringResource(R.string.phone_search_next)) }
                }
            }
        }
    }
}

/** «Adicionar esta oferta?» with the page's product name (or the store) and its price. */
@Composable
private fun CandidateCard(candidate: Candidate, store: String, phase: SearchPhase, viewModel: PhoneSearchViewModel) {
    val sending = phase == SearchPhase.SENDING
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.phone_search_card_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.phone_search_card_line, candidate.name ?: store, formatEuros(candidate.priceCents)),
                style = MaterialTheme.typography.bodyLarge,
            )
            if (sending) {
                // The offer is on its way to the server.
                LinearProgressIndicator(Modifier.fillMaxWidth().testTag(PhoneSearchTags.SENDING))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PrimaryButton(
                    text = stringResource(R.string.phone_search_add),
                    onClick = viewModel::add,
                    enabled = phase == SearchPhase.BROWSING,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = viewModel::notThis, enabled = !sending, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.phone_search_not_this))
                }
            }
        }
    }
}

/** «2 lojas adicionadas», «Nenhuma loja adicionada», or «Já tens todas estas lojas» with nothing to search. */
@Composable
private fun Summary(state: SearchState, onClose: () -> Unit) {
    val text = when {
        state.added > 0 -> pluralStringResource(R.plurals.phone_search_added, state.added, state.added)
        state.total == 0 -> stringResource(R.string.phone_search_all_present)
        else -> stringResource(R.string.phone_search_none_added)
    }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Text(text, style = MaterialTheme.typography.titleLarge)
        PrimaryButton(text = stringResource(R.string.phone_read_close), onClick = onClose, modifier = Modifier.fillMaxWidth())
    }
}
