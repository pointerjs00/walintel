package pt.walintel.ui.wishlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import pt.walintel.R
import pt.walintel.ui.categories.FloatingButtonSpace
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.components.EmptyState
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.theme.WalTheme

object WishlistTags {
    const val ADD = "wishlist-add"
    const val NEW_LIST = "wishlist-new-list"
    const val SERVER_SETTINGS = "wishlist-server-settings"
    const val LIST = "wishlist-list-"
    const val PULL = "wishlist-pull"
    const val PHONE_DUE = "wishlist-phone-due"
    const val PHONE_UPDATE = "wishlist-phone-update"
}

@Composable
fun WishlistDestination(
    contentPadding: PaddingValues,
    navigation: WishlistNavigation,
    viewModel: WishlistViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Opening the tab brings the copy up to date.
    LaunchedEffect(Unit) { viewModel.refresh() }
    KeepFreshEffect { viewModel.keepFresh() }
    WishlistScreen(state, contentPadding, viewModel.actions, navigation, notifications = rememberWishlistNotifications())
}

/** Runs [keepFresh] (the screen's own re-syncs) while the screen is started; it stops when it leaves. */
@Composable
internal fun KeepFreshEffect(keepFresh: suspend () -> Unit) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { keepFresh() } }
}

/**
 * The Wishlist tab: the lists as cards («2 produtos · 189,98 €» — the wanted products and the
 * sum of their lowest prices), «Nova lista» and «Adicionar». Without a server it says how to set
 * one up. A link shared to the app ([WishlistNavigation.pendingAdd]) opens the add sheet with it
 * once the copy is loaded (without a server there is nothing to add to, so it is dropped).
 * Pulling down syncs; «Avisos desligados — ativar» shows while the notices could not show.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WishlistScreen(
    state: WishlistUiState,
    contentPadding: PaddingValues,
    actions: WishlistActions,
    navigation: WishlistNavigation,
    modifier: Modifier = Modifier,
    notifications: WishlistNotifications = WishlistNotifications(),
) {
    val direction = LocalLayoutDirection.current
    val bottom = contentPadding.calculateBottomPadding()
    // Every write goes to the server: with no connection they wait (the status line says why).
    val offline = state.problem != null
    val snackbar = remember { SnackbarHostState() }
    NoticeEffect(state.notice, snackbar, actions.noticeShown)
    var adding by rememberSaveable { mutableStateOf(false) }
    var addUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }

    val pending = navigation.pendingAdd()
    LaunchedEffect(pending, state.loaded, state.configured) {
        if (pending != null && state.loaded) {
            if (state.configured) {
                // A link of an offer already in the wishlist does not open the add sheet: «Atualizar
                // preços» if the offer needs the phone, else its product.
                when (val link = actions.sharedLink(pending)) {
                    is SharedLink.PhoneRead -> navigation.openPhoneRead(listOf(link.offerId))
                    is SharedLink.Product -> navigation.openProduct(link.productId)
                    null -> {
                        addUrl = pending
                        adding = true
                    }
                }
            }
            navigation.onPendingAddHandled()
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .padding(
                start = contentPadding.calculateStartPadding(direction),
                end = contentPadding.calculateEndPadding(direction),
                top = contentPadding.calculateTopPadding(),
            ),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 16.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.wishlist_title),
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 1,
                    modifier = Modifier.semantics { heading() },
                )
            }
            if (state.loaded) {
                if (!state.configured) {
                    NoServer(onOpenSettings = navigation.openServerSettings)
                } else {
                    StatusLine(state, onRetry = actions.refresh, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    if (notifications.off) {
                        NotificationsOffRow(notifications.enable, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    }
                    if (state.phoneDueIds.isNotEmpty()) {
                        PhoneDueNotice(
                            count = state.phoneDueIds.size,
                            onUpdate = { navigation.openPhoneRead(state.phoneDueIds) },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                    PullToRefreshBox(
                        isRefreshing = state.refreshing,
                        onRefresh = actions.pullRefresh,
                        modifier = Modifier.fillMaxSize().testTag(WishlistTags.PULL),
                    ) {
                        if (state.lists.isEmpty()) {
                            EmptyState(
                                icon = "favorite",
                                title = stringResource(R.string.wishlist_no_lists_title),
                                text = stringResource(R.string.wishlist_no_lists_text),
                                action = {
                                    PrimaryButton(
                                        text = stringResource(R.string.wishlist_new_list),
                                        onClick = { creating = true },
                                        enabled = !offline,
                                        icon = "add",
                                        modifier = Modifier.testTag(WishlistTags.NEW_LIST),
                                    )
                                },
                            )
                        } else {
                            ListCards(state, actions, navigation, bottom + FloatingButtonSpace + 16.dp, offline = offline, onNewList = { creating = true })
                        }
                    }
                }
            }
        }
        if (state.loaded && state.configured && state.lists.isNotEmpty()) {
            PrimaryButton(
                text = stringResource(R.string.wishlist_add),
                onClick = {
                    addUrl = null
                    adding = true
                },
                enabled = !offline,
                icon = "add",
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = bottom + 16.dp)
                    .testTag(WishlistTags.ADD),
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = bottom))
    }

    if (adding && state.configured) {
        AddSheet(
            lists = state.lists,
            initialListId = state.lists.firstOrNull()?.id,
            initialUrl = addUrl,
            onSearch = actions.search,
            onAdd = actions.addProduct,
            // The first product: the time to ask for the notices it will send.
            onAdded = notifications.askOnce,
            onDismiss = {
                adding = false
                addUrl = null
            },
            problem = state.problem,
            onRetryConnection = actions.refresh,
        )
    }
    if (creating) {
        ListEditor(
            title = stringResource(R.string.wishlist_new_list),
            initial = ListDraft(colorIndex = state.lists.size % WalTheme.colors.categories.size),
            onSave = actions.createList,
            onDismiss = { creating = false },
        )
    }
}

/** «2 preços por confirmar» with «Atualizar»: the offers only the phone can read. */
@Composable
private fun PhoneDueNotice(count: Int, onUpdate: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier.fillMaxWidth().testTag(WishlistTags.PHONE_DUE),
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                pluralStringResource(R.plurals.wishlist_phone_due, count, count),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onUpdate, modifier = Modifier.testTag(WishlistTags.PHONE_UPDATE)) {
                Text(stringResource(R.string.wishlist_phone_update))
            }
        }
    }
}

@Composable
private fun NoServer(onOpenSettings: () -> Unit) {
    EmptyState(
        icon = "favorite",
        title = stringResource(R.string.wishlist_no_server_title),
        text = stringResource(R.string.wishlist_no_server_text),
        action = {
            PrimaryButton(
                text = stringResource(R.string.wishlist_open_server_settings),
                onClick = onOpenSettings,
                icon = "settings",
                modifier = Modifier.testTag(WishlistTags.SERVER_SETTINGS),
            )
        },
    )
}

@Composable
private fun ListCards(
    state: WishlistUiState,
    actions: WishlistActions,
    navigation: WishlistNavigation,
    bottomPadding: androidx.compose.ui.unit.Dp,
    offline: Boolean,
    onNewList: () -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(state.lists, key = { it.id }) { list ->
            ListCardRow(list, actions, enabled = !offline, onClick = { navigation.openList(list.id) })
        }
        item(key = "new") {
            FilledTonalButton(onClick = onNewList, enabled = !offline, modifier = Modifier.testTag(WishlistTags.NEW_LIST)) {
                Symbol("add", size = 20.dp)
                Text(stringResource(R.string.wishlist_new_list), modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
private fun ListCardRow(list: ListCard, actions: WishlistActions, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().testTag(WishlistTags.LIST + list.id),
    ) {
        Row(
            Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CategoryAvatar(icon = list.icon, color = Color(list.color), size = 48.dp)
            Column(Modifier.weight(1f)) {
                Text(list.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(
                    listSummary(list),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ListMenu(list, onUpdate = actions.updateList, onDelete = { id -> actions.deleteList(id) {} }, enabled = enabled)
        }
    }
}
