package pt.walintel.ui.wishlist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import pt.walintel.R
import pt.walintel.core.format.formatEuros
import pt.walintel.core.wishlist.ProductStatus
import pt.walintel.ui.categories.FloatingButtonSpace
import pt.walintel.ui.components.EmptyState
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.navigation.ScreenHeader
import pt.walintel.ui.navigation.WishlistListRoute
import pt.walintel.ui.theme.WalTheme
import pt.walintel.ui.theme.tabular

object ListTags {
    const val ADD = "list-add"
    const val PRODUCT = "list-product-"
    const val PULL = "list-pull"
}

@Composable
fun WishlistListDestination(
    route: WishlistListRoute,
    contentPadding: PaddingValues,
    navigation: WishlistNavigation,
    viewModel: WishlistViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    KeepFreshEffect { viewModel.keepFresh(route.listId) }
    WishlistListScreen(state, route.listId, contentPadding, viewModel.actions, navigation, notifications = rememberWishlistNotifications())
}

/**
 * One list's products as a grid: image, name, the lowest price and its store, and a ↓ when that
 * price fell and was read in the last 7 days. «Adicionar» adds to this list. The list's menu
 * renames or deletes it (deleting goes back). Pulling down syncs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WishlistListScreen(
    state: WishlistUiState,
    listId: Long,
    contentPadding: PaddingValues,
    actions: WishlistActions,
    navigation: WishlistNavigation,
    modifier: Modifier = Modifier,
    notifications: WishlistNotifications = WishlistNotifications(),
) {
    val list = state.lists.firstOrNull { it.id == listId }
    // Every write goes to the server: with no connection they wait (the status line says why).
    val offline = state.problem != null
    val direction = LocalLayoutDirection.current
    val bottom = contentPadding.calculateBottomPadding()
    val snackbar = remember { SnackbarHostState() }
    NoticeEffect(state.notice, snackbar, actions.noticeShown)
    var adding by rememberSaveable { mutableStateOf(false) }
    // A list that is gone (deleted here or from another phone) leaves nothing to show.
    LaunchedEffect(state.loaded, list == null) { if (state.loaded && list == null) navigation.onBack() }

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
            ScreenHeader(list?.name.orEmpty(), navigation.onBack, actions = {
                if (list != null) {
                    ListMenu(
                        list,
                        onUpdate = actions.updateList,
                        // The screen goes back by itself once the list is gone from the copy.
                        onDelete = { id -> actions.deleteList(id) {} },
                        enabled = !offline,
                    )
                }
            })
            if (list != null) {
                StatusLine(state, onRetry = actions.refresh, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                PullToRefreshBox(
                    isRefreshing = state.refreshing,
                    onRefresh = actions.pullRefresh,
                    modifier = Modifier.fillMaxSize().testTag(ListTags.PULL),
                ) {
                    if (list.products.isEmpty()) {
                        EmptyState(
                            icon = list.icon,
                            title = stringResource(R.string.wishlist_empty_list_title),
                            text = stringResource(R.string.wishlist_empty_list_text),
                        )
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottom + FloatingButtonSpace + 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(list.products, key = { it.id }) { product ->
                                ProductTile(product, onClick = { navigation.openProduct(product.id) })
                            }
                        }
                    }
                }
            }
        }
        if (list != null) {
            PrimaryButton(
                text = stringResource(R.string.wishlist_add),
                onClick = { adding = true },
                enabled = !offline,
                icon = "add",
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = bottom + 16.dp)
                    .testTag(ListTags.ADD),
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = bottom))
    }

    if (adding && list != null) {
        AddSheet(
            lists = listOf(list),
            initialListId = list.id,
            initialUrl = null,
            onSearch = actions.search,
            onAdd = actions.addProduct,
            onAdded = notifications.askOnce,
            onDismiss = { adding = false },
            lockedList = true,
            problem = state.problem,
            onRetryConnection = actions.refresh,
        )
    }
}

/** A product of a list: its picture, name, lowest price (with ↓ when it fell) and store. */
@Composable
private fun ProductTile(product: ProductCard, onClick: () -> Unit) {
    val active = product.status == ProductStatus.WANT
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().alpha(if (active) 1f else 0.6f).testTag(ListTags.PRODUCT + product.id),
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ProductImage(product.imageUrl, Modifier.fillMaxWidth().aspectRatio(1f))
            Column(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    product.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                when {
                    !active -> Text(
                        stringResource(
                            if (product.status == ProductStatus.BOUGHT) R.string.wishlist_status_bought else R.string.wishlist_status_gave_up,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    product.priceCents == null -> Text(
                        stringResource(R.string.wishlist_no_price),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (product.dropped) {
                            val description = stringResource(R.string.wishlist_price_dropped)
                            Symbol(
                                "arrow_downward",
                                tint = WalTheme.colors.income,
                                size = 20.dp,
                                modifier = Modifier.semantics { contentDescription = description },
                            )
                        }
                        Text(
                            formatEuros(product.priceCents),
                            style = MaterialTheme.typography.titleMedium.tabular(),
                            color = if (product.dropped) WalTheme.colors.income else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                product.store?.takeIf { active && product.priceCents != null }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * A product's picture over a placeholder (the `favorite` symbol on a soft box), so it never
 * leaves a hole: no picture, no network, or one that fails to load shows the placeholder.
 */
@Composable
internal fun ProductImage(url: String?, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Symbol("favorite", tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f), filled = true)
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

/** «Atualizado há …», or the problem reaching the server (the copy shown is the last good one). */
@Composable
internal fun StatusLine(state: WishlistUiState, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val problem = state.problem
    if (problem != null) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            modifier = modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Symbol("cloud_off")
                Text(problemText(problem), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = onRetry) { Text(stringResource(R.string.wishlist_retry)) }
            }
        }
    } else if (state.syncedAt != null) {
        Text(
            stringResource(R.string.wishlist_updated, elapsedText(state.syncedAt, state.now)),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier,
        )
    }
}

/** Shows [notice] (the answer to a write that failed) once, then tells the view model it was shown. */
@Composable
internal fun NoticeEffect(notice: WishlistProblem?, snackbar: SnackbarHostState, onShown: () -> Unit) {
    val text = notice?.let { problemText(it) }
    LaunchedEffect(text) {
        if (text != null) {
            snackbar.showSnackbar(text)
            onShown()
        }
    }
}
