package pt.walintel.ui.wishlist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatShortDay
import pt.walintel.core.wishlist.ProductStatus
import pt.walintel.ui.charts.BalanceChart
import pt.walintel.ui.components.EmptyState
import pt.walintel.ui.components.EuroSheet
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.components.SectionCard
import pt.walintel.ui.navigation.ScreenHeader
import pt.walintel.ui.navigation.WishlistProductRoute
import pt.walintel.ui.theme.tabular
import pt.walintel.wishlist.ApiError
import java.time.YearMonth
import java.util.Locale

object ProductTags {
    const val ADD_STORE = "product-add-store"
    const val PHONE_SEARCH = "product-phone-search"
    const val STORE_LINK = "product-store-link"
    const val STORE_ADD = "product-store-add"
    const val REFRESH = "product-refresh"
    const val BOUGHT = "product-bought"
    const val GIVE_UP = "product-give-up"
    const val TARGET = "product-target"
    const val NOTES = "product-notes"
    const val NOTES_FIELD = "product-notes-field"
    const val NOTES_SAVE = "product-notes-save"
    const val PURCHASE = "product-purchase"
    const val HISTORY = "product-history"
    const val TIP = "product-tip"
    const val PULL = "product-pull"
    const val STORE_ERROR = "product-store-error"
}

@Composable
fun ProductDestination(
    route: WishlistProductRoute,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenTransaction: (id: Long, month: YearMonth) -> Unit = { _, _ -> },
    onUpdateOffer: (offerId: Long) -> Unit = {},
    onSearchPhone: () -> Unit = {},
    viewModel: ProductViewModel = hiltViewModel<ProductViewModel, ProductViewModel.Factory>(
        creationCallback = { factory -> factory.create(route.productId) },
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    KeepFreshEffect { viewModel.keepFresh() }
    ProductScreen(state, contentPadding, viewModel.actions, onBack, onOpenTransaction, onUpdateOffer, onSearchPhone)
}

/**
 * A product's page: its cheapest price, the stores with their prices and links, the offers to
 * confirm, the price history (from the server), the saving tip, the target price and notes, and
 * (for a product bought) the debit that paid for it. While the server cannot be reached every
 * write is off, with «Sem ligação ao servidor» as the reason. Pulling down syncs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductScreen(
    state: ProductUiState,
    contentPadding: PaddingValues,
    actions: ProductActions,
    onBack: () -> Unit,
    onOpenTransaction: (id: Long, month: YearMonth) -> Unit = { _, _ -> },
    onUpdateOffer: (offerId: Long) -> Unit = {},
    onSearchPhone: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val snackbar = remember { SnackbarHostState() }
    NoticeEffect(state.notice, snackbar, actions.noticeShown)
    Box(modifier.fillMaxSize().padding(contentPadding)) {
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = actions.pullRefresh,
            modifier = Modifier.fillMaxSize().testTag(ProductTags.PULL),
        ) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                ScreenHeader(state.name.orEmpty(), onBack)
                if (state.loaded && state.name == null) {
                    EmptyState(icon = "favorite", title = stringResource(R.string.wishlist_product_not_found), text = "")
                } else if (state.loaded) {
                    ProductContent(state, actions, onOpenTransaction, onUpdateOffer, onSearchPhone)
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun ProductContent(
    state: ProductUiState,
    actions: ProductActions,
    onOpenTransaction: (Long, YearMonth) -> Unit,
    onUpdateOffer: (Long) -> Unit,
    onSearchPhone: () -> Unit,
) {
    val offline = state.problem != null
    val uri = LocalUriHandler.current
    var addingStore by rememberSaveable { mutableStateOf(false) }
    var editingTarget by rememberSaveable { mutableStateOf(false) }
    var editingNotes by rememberSaveable { mutableStateOf(false) }
    var pricing by rememberSaveable { mutableStateOf<Long?>(null) }

    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (offline) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ) {
                Text(
                    stringResource(R.string.wishlist_offline_reason),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            ProductImage(state.imageUrl, Modifier.size(96.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                state.cheapest?.effectiveCents?.let {
                    Text(formatEuros(it), style = MaterialTheme.typography.headlineMedium.tabular())
                    Text(
                        state.cheapest?.store.orEmpty(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                when (state.status) {
                    ProductStatus.WANT -> Unit
                    ProductStatus.BOUGHT -> StatusLabel(stringResource(R.string.wishlist_status_bought))
                    ProductStatus.GAVE_UP -> StatusLabel(stringResource(R.string.wishlist_status_gave_up))
                }
            }
        }

        state.purchase?.let { purchase ->
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(ProductTags.PURCHASE)
                    .clickable(role = Role.Button) { onOpenTransaction(purchase.transactionId, purchase.month) },
            ) {
                Text(
                    stringResource(R.string.wishlist_purchase_linked, formatEuros(purchase.amountCents), formatShortDay(purchase.date)),
                    style = MaterialTheme.typography.titleMedium.tabular(),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }
        }

        if (state.offers.isNotEmpty() || state.discovering) {
            SectionTitle(stringResource(R.string.wishlist_stores))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.offers.forEach { row ->
                    OfferRowItem(
                        row = row,
                        now = state.now,
                        editable = !offline,
                        onEditPrice = { pricing = row.id },
                        onOpen = { runCatching { uri.openUri(row.url) } },
                        onUpdate = { onUpdateOffer(row.id) },
                    )
                }
            }
            if (state.discovering) {
                Text(
                    stringResource(R.string.wishlist_discovering),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (state.proposals.isNotEmpty()) {
            SectionTitle(stringResource(R.string.wishlist_confirm_title))
            state.proposals.forEach { proposal ->
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(proposal.store, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Text(
                            proposal.priceCents?.let(::formatEuros) ?: stringResource(R.string.wishlist_no_price),
                            style = MaterialTheme.typography.bodyLarge.tabular(),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { actions.confirm(proposal.id) },
                            enabled = !offline,
                            modifier = Modifier.testTag(OfferTags.confirm(proposal.id)),
                        ) { Text(stringResource(R.string.wishlist_confirm_yes)) }
                        OutlinedButton(
                            onClick = { actions.reject(proposal.id) },
                            enabled = !offline,
                            modifier = Modifier.testTag(OfferTags.reject(proposal.id)),
                        ) { Text(stringResource(R.string.wishlist_confirm_no)) }
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { addingStore = true },
                enabled = !offline,
                modifier = Modifier.weight(1f).testTag(ProductTags.ADD_STORE),
            ) { Text(stringResource(R.string.wishlist_add_store)) }
            OutlinedButton(
                onClick = actions.refresh,
                enabled = !offline,
                modifier = Modifier.weight(1f).testTag(ProductTags.REFRESH),
            ) { Text(stringResource(R.string.wishlist_refresh_now)) }
        }
        // The stores the server cannot search are added by hand on the phone, one search page at a time.
        if (state.searchStores.isNotEmpty()) {
            OutlinedButton(
                onClick = onSearchPhone,
                enabled = !offline,
                modifier = Modifier.fillMaxWidth().testTag(ProductTags.PHONE_SEARCH),
            ) { Text(stringResource(R.string.wishlist_phone_search)) }
        }

        History(state.history)

        state.tip?.let { tip ->
            SectionCard(Modifier.testTag(ProductTags.TIP)) {
                Text(pluralStringResource(R.plurals.wishlist_tip_weeks, tip.weeks, tip.weeks), style = MaterialTheme.typography.titleMedium)
                if (tip.visits != null && tip.categoryName != null) {
                    Text(
                        stringResource(R.string.wishlist_tip_visits, formatVisits(tip.visits), tip.categoryName),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        EditableLine(
            label = stringResource(R.string.wishlist_target_label),
            value = state.targetPriceCents?.let(::formatEuros) ?: stringResource(R.string.wishlist_target_none),
            enabled = !offline,
            onClick = { editingTarget = true },
            modifier = Modifier.testTag(ProductTags.TARGET),
        )
        EditableLine(
            label = stringResource(R.string.wishlist_notes_label),
            value = state.notes?.takeIf { it.isNotBlank() } ?: stringResource(R.string.wishlist_notes_none),
            enabled = !offline,
            onClick = { editingNotes = true },
            modifier = Modifier.testTag(ProductTags.NOTES),
        )

        if (state.status == ProductStatus.WANT) {
            PrimaryButton(
                text = stringResource(R.string.wishlist_mark_bought),
                onClick = actions.markBought,
                enabled = !offline,
                icon = "check",
                modifier = Modifier.fillMaxWidth().testTag(ProductTags.BOUGHT),
            )
            TextButton(
                onClick = actions.giveUp,
                enabled = !offline,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(ProductTags.GIVE_UP),
            ) { Text(stringResource(R.string.wishlist_give_up)) }
        }
    }

    if (addingStore) {
        AddStoreSheet(onAdd = actions.addOffer, onDismiss = { addingStore = false })
    }
    if (editingTarget) {
        EuroSheet(
            label = stringResource(R.string.wishlist_target_label),
            currentCents = state.targetPriceCents,
            onSave = { actions.setTarget(it) },
            onDismiss = { editingTarget = false },
            removeLabel = state.targetPriceCents?.let { stringResource(R.string.wishlist_target_remove) },
            onRemove = { actions.setTarget(null) },
        ) {
            Text(stringResource(R.string.wishlist_target_label), style = MaterialTheme.typography.titleLarge)
        }
    }
    if (editingNotes) {
        NotesSheet(current = state.notes.orEmpty(), onSave = actions.setNotes, onDismiss = { editingNotes = false })
    }
    pricing?.let { id ->
        state.offers.firstOrNull { it.id == id }?.let { row ->
            EuroSheet(
                label = stringResource(R.string.wishlist_manual_price_label),
                currentCents = row.priceCents,
                onSave = { actions.manualPrice(id, it) },
                onDismiss = { pricing = null },
            ) {
                Text(stringResource(R.string.wishlist_manual_price_title, row.store), style = MaterialTheme.typography.titleLarge)
            }
        } ?: run { pricing = null }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun StatusLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
}

/** The last 90 days of the lowest price (from the server), with their minimum; or why there is none. */
@Composable
private fun History(history: HistoryUi) {
    when (history) {
        HistoryUi.Loading -> Unit
        HistoryUi.Unavailable -> {
            SectionTitle(stringResource(R.string.wishlist_history_title))
            Text(
                stringResource(R.string.wishlist_history_offline),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(ProductTags.HISTORY),
            )
        }
        is HistoryUi.Loaded -> if (history.points.isNotEmpty() || history.min90Cents != null) {
            SectionTitle(stringResource(R.string.wishlist_history_title))
            history.min90Cents?.let {
                Text(
                    stringResource(R.string.wishlist_history_min, formatEuros(it)),
                    style = MaterialTheme.typography.titleMedium.tabular(),
                    modifier = Modifier.testTag(ProductTags.HISTORY),
                )
            }
            if (history.points.size >= 2) {
                val first = history.points.first().first
                val last = history.points.last().first
                val low = history.points.minOf { it.second }
                val description = stringResource(
                    R.string.wishlist_history_description, formatShortDay(first), formatShortDay(last), formatEuros(low),
                )
                Box(Modifier.clearAndSetSemantics { contentDescription = description }) {
                    BalanceChart(history.points, Modifier.fillMaxWidth().height(160.dp))
                }
            }
        }
    }
}

@Composable
private fun EditableLine(label: String, value: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    SectionCard(modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(value, style = MaterialTheme.typography.bodyLarge.tabular())
    }
}

private fun formatVisits(visits: Double): String = String.format(Locale.forLanguageTag("pt-PT"), "%.1f", visits)

/**
 * «Adicionar outra loja»: a link to the same product in another store. When the server refuses it
 * (or cannot be reached) the sheet stays open with the link and says why; a slow answer is a
 * snackbar «O servidor está a demorar — tenta outra vez».
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddStoreSheet(onAdd: suspend (String) -> Result<Unit>, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var link by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<WishlistProblem?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val slowText = stringResource(R.string.wishlist_server_slow)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier.navigationBarsPadding().imePadding().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.wishlist_add_store), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = link,
                onValueChange = {
                    link = it
                    error = null
                },
                label = { Text(stringResource(R.string.wishlist_add_store_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth().testTag(ProductTags.STORE_LINK),
            )
            error?.let {
                Text(
                    problemText(it),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag(ProductTags.STORE_ERROR),
                )
            }
            PrimaryButton(
                text = stringResource(R.string.wishlist_add_store_confirm),
                enabled = link.isNotBlank() && !busy,
                onClick = {
                    scope.launch {
                        busy = true
                        error = null
                        val result = onAdd(link)
                        busy = false
                        if (result.isSuccess) {
                            sheetState.hide()
                            onDismiss()
                        } else {
                            val problem = (result.exceptionOrNull() as? ApiError)?.toProblem()
                                ?: WishlistProblem(WishlistProblem.Kind.UNREACHABLE)
                            if (problem.kind == WishlistProblem.Kind.SLOW) snackbar.showSnackbar(slowText) else error = problem
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag(ProductTags.STORE_ADD),
            )
            SnackbarHost(snackbar)
        }
    }
}

/** The product's notes, as free text. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotesSheet(current: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf(current) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier.navigationBarsPadding().imePadding().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.wishlist_notes_label), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(R.string.wishlist_notes_label)) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth().testTag(ProductTags.NOTES_FIELD),
            )
            PrimaryButton(
                text = stringResource(R.string.action_save),
                onClick = {
                    scope.launch {
                        sheetState.hide()
                        onSave(text)
                        onDismiss()
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag(ProductTags.NOTES_SAVE),
            )
        }
    }
}
