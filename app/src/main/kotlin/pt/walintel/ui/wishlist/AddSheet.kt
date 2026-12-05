package pt.walintel.ui.wishlist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.core.format.formatEuros
import pt.walintel.core.wishlist.SearchResultDto
import pt.walintel.platform.firstUrlIn
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.components.Symbol
import pt.walintel.wishlist.ApiError

object AddSheetTags {
    const val LINK = "add-link"
    const val QUERY = "add-query"
    const val ADD = "add-confirm"
    const val SUGGESTION = "add-suggestion"
    const val PROGRESS = "add-progress"
}

private enum class AddMode { LINK, SEARCH }

private const val MIN_QUERY = 3
private const val SEARCH_DELAY_MS = 400L

/**
 * Adds a product to a list from a bottom sheet: «Colar link» (the link in the clipboard, if it is
 * one, is offered; [initialUrl] comes from «Partilhar») or «Pesquisar por nome» (the server's
 * search; picking a result adds that result's link). The list is chosen among [lists] unless
 * [lockedList] (a list's own page); with none, the sheet says to make one first.
 *
 * [onAdd] and [onSearch] go to the server; a failure shows under the fields, with «Tentar outra
 * vez» when the server could not be reached, and the link stays. A slow answer is a snackbar «O
 * servidor está a demorar — tenta outra vez». After a good add [onAdded] runs and the sheet closes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSheet(
    lists: List<ListCard>,
    initialListId: Long?,
    initialUrl: String?,
    onSearch: suspend (String) -> Result<List<SearchResultDto>>,
    onAdd: suspend (listId: Long?, url: String) -> Result<Unit>,
    onAdded: () -> Unit,
    onDismiss: () -> Unit,
    lockedList: Boolean = false,
    problem: WishlistProblem? = null,
    onRetryConnection: () -> Unit = {},
    clipboardUrl: String? = rememberClipboardUrl(),
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var mode by rememberSaveable { mutableStateOf(AddMode.LINK) }
    var link by rememberSaveable(initialUrl) { mutableStateOf(initialUrl.orEmpty()) }
    var query by rememberSaveable { mutableStateOf("") }
    var chosenList by rememberSaveable { mutableStateOf(initialListId) }
    val listId = lists.firstOrNull { it.id == chosenList }?.id ?: lists.firstOrNull()?.id

    // The local functions below outlive a recomposition (a retry, a slow answer): they read these.
    val currentListId by rememberUpdatedState(listId)
    val currentOnAdd by rememberUpdatedState(onAdd)
    val currentOnAdded by rememberUpdatedState(onAdded)
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    var results by remember { mutableStateOf<List<SearchResultDto>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<WishlistProblem?>(null) }
    var retry by remember { mutableStateOf<(() -> Unit)?>(null) }
    var searchAttempt by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    val slowText = stringResource(R.string.wishlist_server_slow)

    /** A slow answer is the snackbar's; any other failure stays under the fields. */
    suspend fun fail(e: Throwable) {
        val problem = (e as? ApiError)?.toProblem() ?: WishlistProblem(WishlistProblem.Kind.UNREACHABLE)
        if (problem.kind == WishlistProblem.Kind.SLOW) snackbar.showSnackbar(slowText) else error = problem
    }

    // While the server cannot be reached nothing can be added: the sheet says why, at once.
    val blocked = problem != null

    fun add(url: String) {
        if (adding || blocked) return
        // Without a list yet the first one is made on the way (the server side of it is in the view model).
        val target = currentListId
        scope.launch {
            adding = true
            error = null
            currentOnAdd(target, url)
                .onSuccess {
                    sheetState.hide()
                    currentOnAdded()
                    currentOnDismiss()
                }
                .onFailure {
                    retry = { add(url) }
                    adding = false
                    fail(it)
                }
            adding = false
        }
    }

    LaunchedEffect(query, searchAttempt, mode, blocked) {
        if (mode != AddMode.SEARCH || blocked) return@LaunchedEffect
        val text = query.trim()
        if (text.length < MIN_QUERY) {
            results = null
            error = null
            return@LaunchedEffect
        }
        delay(SEARCH_DELAY_MS)
        searching = true
        error = null
        onSearch(text)
            .onSuccess { results = it }
            .onFailure {
                results = null
                retry = { searchAttempt++ }
                searching = false
                fail(it)
            }
        searching = false
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.wishlist_add_title), style = MaterialTheme.typography.titleLarge)
            if (!lockedList && lists.size > 1) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    lists.forEach { list ->
                        FilterChip(
                            selected = list.id == listId,
                            onClick = { chosenList = list.id },
                            label = { Text(list.name) },
                        )
                    }
                }
            }
            ModeChoice(mode, onSelect = {
                mode = it
                error = null
            })
            when (mode) {
                AddMode.LINK -> {
                    OutlinedTextField(
                        value = link,
                        onValueChange = {
                            link = it
                            error = null
                        },
                        label = { Text(stringResource(R.string.wishlist_link_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth().testTag(AddSheetTags.LINK),
                    )
                    if (link.isBlank() && clipboardUrl != null) {
                        Suggestion(clipboardUrl, onClick = { link = clipboardUrl })
                    }
                    val url = firstUrlIn(link)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        PrimaryButton(
                            text = stringResource(R.string.wishlist_add),
                            onClick = { url?.let(::add) },
                            enabled = url != null && !adding && !blocked,
                            modifier = Modifier.testTag(AddSheetTags.ADD),
                        )
                        if (adding) CircularProgressIndicator(Modifier.size(24.dp).testTag(AddSheetTags.PROGRESS), strokeWidth = 3.dp)
                    }
                }
                AddMode.SEARCH -> {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text(stringResource(R.string.wishlist_search_label)) },
                        singleLine = true,
                        trailingIcon = if (searching || adding) {
                            { CircularProgressIndicator(Modifier.size(24.dp).testTag(AddSheetTags.PROGRESS), strokeWidth = 3.dp) }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth().testTag(AddSheetTags.QUERY),
                    )
                    val found = results
                    if (found != null && error == null) {
                        if (found.isEmpty()) {
                            Text(
                                stringResource(R.string.wishlist_search_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Column {
                                found.take(MAX_RESULTS).forEach { ResultRow(it, enabled = !adding && !blocked, onClick = { add(it.url) }) }
                            }
                        }
                    }
                }
            }
            (problem ?: error)?.let { shown ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Symbol("error", tint = MaterialTheme.colorScheme.error)
                    Text(
                        problemText(shown),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (shown.kind == WishlistProblem.Kind.UNREACHABLE) {
                    TextButton(onClick = { if (blocked) onRetryConnection() else retry?.invoke() }) { Text(stringResource(R.string.wishlist_retry)) }
                }
            }
            SnackbarHost(snackbar)
        }
    }
}

private const val MAX_RESULTS = 10

@Composable
private fun ModeChoice(mode: AddMode, onSelect: (AddMode) -> Unit) {
    pt.walintel.ui.components.ConnectedChoice(
        options = AddMode.entries,
        selected = mode,
        onSelect = onSelect,
        label = {
            stringResource(if (it == AddMode.LINK) R.string.wishlist_paste_link else R.string.wishlist_search_by_name)
        },
    )
}

@Composable
private fun Suggestion(url: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().testTag(AddSheetTags.SUGGESTION),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Symbol("content_paste", tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.wishlist_use_copied), style = MaterialTheme.typography.labelLarge)
                Text(
                    url,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ResultRow(result: SearchResultDto, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ProductImage(result.imageUrl, Modifier.size(48.dp))
        Column(Modifier.weight(1f)) {
            Text(result.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            result.priceCents?.let {
                Text(
                    formatEuros(it),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The link in the clipboard, if what is there holds one; read once when the sheet opens. */
@Composable
fun rememberClipboardUrl(): String? {
    val clipboard = LocalClipboard.current
    var url by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(clipboard) {
        url = try {
            clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.text?.toString()?.let(::firstUrlIn)
        } catch (_: Exception) {
            null
        }
    }
    return url
}
