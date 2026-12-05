package pt.walintel.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import pt.walintel.R
import pt.walintel.data.TransactionFilter
import pt.walintel.ui.analysis.AnalysisDestination
import pt.walintel.ui.analysis.AnalysisNavigation
import pt.walintel.ui.analysis.AnalysisPageDestination
import pt.walintel.ui.analysis.AnalysisPageNavigation
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.categories.CategoriesDestination
import pt.walintel.ui.categories.CategoryDetailDestination
import pt.walintel.ui.categories.CategoryDetailNavigation
import pt.walintel.ui.home.HomeNavigation
import pt.walintel.ui.home.HomeWithUpdates
import pt.walintel.ui.recap.RecapDestination
import pt.walintel.ui.recap.RecapNavigation
import pt.walintel.ui.rules.RulesDestination
import pt.walintel.ui.settings.ImportsDestination
import pt.walintel.platform.IncomingLink
import pt.walintel.ui.settings.WishlistServerDestination
import pt.walintel.ui.wishlist.ProductDestination
import pt.walintel.ui.wishlist.WishlistDestination
import pt.walintel.ui.wishlist.WishlistListDestination
import pt.walintel.ui.wishlist.WishlistNavigation
import pt.walintel.ui.wishlist.phone.PhoneReadDestination
import pt.walintel.ui.wishlist.phone.PhoneSearchDestination
import pt.walintel.ui.settings.SettingsDestination
import pt.walintel.ui.theme.ThemeMode
import pt.walintel.ui.theme.WalIntelTheme
import pt.walintel.ui.transactions.TransactionsDestination
import kotlinx.coroutines.launch
import java.time.YearMonth

/** The key each tab opens with; a tab may also be showing a variant of it (e.g. a filter). */
private val Tabs: List<NavKey> = listOf(HomeRoute, TransactionsRoute(), AnalysisRoute, WishlistRoute)
private data class NavItem(val icon: String, @StringRes val label: Int)

private val TabItems = listOf(
    NavItem("home", R.string.nav_home),
    NavItem("receipt_long", R.string.nav_transactions),
    NavItem("insights", R.string.nav_analysis),
    NavItem("favorite", R.string.nav_wishlist),
)

/** Saves the shared month as its ISO text («2026-11»); no month saves nothing. */
private val MonthSaver = Saver<YearMonth?, String>(save = { it?.toString() }, restore = YearMonth::parse)

/**
 * The app shell: theme, navigation bar and the Navigation 3 back stack.
 *
 * Início is always at the bottom of the stack. Another tab sits right above it and choosing a
 * tab replaces it, so tabs never pile up: back from any other tab returns to Início, and back on
 * Início leaves the app.
 *
 * The bar is the Material 3 navigation bar, opaque and fixed to the bottom. Every screen gets the
 * space the bar and the system bars take as `contentPadding` and applies it inside its content.
 *
 * [importFlow] is drawn over everything (the activity passes the import sheet); its argument opens
 * the movements filtered to the uncategorized ones. [backStack] is a parameter so tests can see
 * where the app navigated, and [home] and [transactions] so they can show the screens without
 * Hilt. Início opens the movements (filtered) the same way as their tab does, pushes a category's
 * detail ([categoryDetail]) and opens Análise from its tips. The detail goes back, or opens the
 * movements tab filtered to the category and month («Ver todos em Movimentos»).
 *
 * Início and Análise ([analysis]) share the month on screen: the shell keeps it (saved with the
 * rest of the state), Início opens on it and reports each month it shows, and Análise opens on it
 * and reports each month the user picks there. A day of Análise's calendar opens the movements of
 * that month scrolled to the day ([TransactionsRoute.focusDay]).
 *
 * Each entry gets its own ViewModelStore (cleared when it leaves the back stack), so a screen's
 * view model lives as long as its entry and a route with other arguments gets a fresh one.
 *
 * [recapRequest] (from the month recap's notification) pushes that month's recap ([recap]) over
 * whatever is open, once: [onRecapOpened] must clear it. «Ver a análise» opens Análise there.
 *
 * The Wishlist tab ([wishlist]) opens a list ([wishlistList]) and a product ([wishlistProduct]);
 * the bar keeps showing Wishlist on both. [incomingLink] (a link shared to the app, the server's
 * pairing link, or a wishlist notification's tap) is acted on once, over whatever is open:
 * [onIncomingLinkHandled] must clear it. A shared link opens the Wishlist tab with the add sheet
 * on it, except while «Procurar noutras lojas» ([phoneSearch]) is on top: then that screen adds it
 * to the product it searches for; a pairing link opens the server settings filled in; a notification opens its product
 * (or the server settings, or «Atualizar preços»). «Atualizar preços» ([phoneRead], [PhoneReadRoute]) is pushed over
 * whatever is open, without the bar (the store's page needs the room), and «Fechar» pops it.
 *
 * Definições and the screens it opens come from [settingsScreens] (Hilt by default; tests pass
 * stand-ins). [updateFlow] (the update check and dialog; the activity passes it) is drawn over
 * everything, like [importFlow]. Titles travel between those screens with shared bounds
 * ([sharedTitle]).
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun WalIntelRoot(
    mode: ThemeMode = ThemeMode.DARK,
    importFlow: @Composable (onClassify: () -> Unit) -> Unit = {},
    backStack: NavBackStack<NavKey> = rememberNavBackStack(HomeRoute),
    home: @Composable (contentPadding: PaddingValues, navigation: HomeNavigation) -> Unit =
        { padding, navigation -> HomeWithUpdates(padding, navigation) },
    transactions: @Composable (route: TransactionsRoute, contentPadding: PaddingValues) -> Unit =
        { route, padding ->
            TransactionsDestination(
                route.filter,
                padding,
                focusDay = route.focusDay,
                openDetail = route.openDetail,
                onOpenRule = { backStack.add(RulesRoute(it)) },
                onSeeMerchant = { name -> backStack.selectTab(TransactionsRoute(TransactionFilter(text = name))) },
            )
        },
    analysis: @Composable (contentPadding: PaddingValues, navigation: AnalysisNavigation) -> Unit =
        { padding, navigation -> AnalysisDestination(padding, navigation) },
    analysisPage: @Composable (route: AnalysisPageRoute, contentPadding: PaddingValues, navigation: AnalysisPageNavigation) -> Unit =
        { route, padding, navigation -> AnalysisPageDestination(route, padding, navigation) },
    categoryDetail: @Composable (route: CategoryDetailRoute, contentPadding: PaddingValues, navigation: CategoryDetailNavigation) -> Unit =
        { route, padding, navigation -> CategoryDetailDestination(route, padding, navigation) },
    wishlist: @Composable (contentPadding: PaddingValues, navigation: WishlistNavigation) -> Unit =
        { padding, navigation -> WishlistDestination(padding, navigation) },
    wishlistList: @Composable (route: WishlistListRoute, contentPadding: PaddingValues, navigation: WishlistNavigation) -> Unit =
        { route, padding, navigation -> WishlistListDestination(route, padding, navigation) },
    wishlistProduct: @Composable (
        route: WishlistProductRoute,
        contentPadding: PaddingValues,
        onBack: () -> Unit,
        onOpenTransaction: (id: Long, month: YearMonth) -> Unit,
        onUpdateOffer: (offerId: Long) -> Unit,
        onSearchPhone: () -> Unit,
    ) -> Unit =
        { route, padding, onBack, onOpenTransaction, onUpdateOffer, onSearchPhone ->
            ProductDestination(route, padding, onBack, onOpenTransaction, onUpdateOffer, onSearchPhone)
        },
    phoneRead: @Composable (route: PhoneReadRoute, contentPadding: PaddingValues, onClose: () -> Unit) -> Unit =
        { route, padding, onClose -> PhoneReadDestination(route, padding, onClose) },
    phoneSearch: @Composable (
        route: PhoneSearchRoute,
        contentPadding: PaddingValues,
        onClose: () -> Unit,
        sharedUrl: String?,
        onSharedUrlHandled: () -> Unit,
    ) -> Unit =
        { route, padding, onClose, sharedUrl, onSharedUrlHandled ->
            PhoneSearchDestination(route, padding, onClose, sharedUrl = sharedUrl, onSharedUrlHandled = onSharedUrlHandled)
        },
    settingsScreens: SettingsScreens = HiltSettingsScreens,
    recap: @Composable (route: RecapRoute, contentPadding: PaddingValues, navigation: RecapNavigation) -> Unit =
        { route, padding, navigation -> RecapDestination(route, padding, navigation) },
    recapRequest: YearMonth? = null,
    onRecapOpened: () -> Unit = {},
    incomingLink: IncomingLink? = null,
    onIncomingLinkHandled: () -> Unit = {},
    updateFlow: @Composable () -> Unit = {},
) {
    WalIntelTheme(mode) {
        val selectedTab = tabIndexOf(backStack.last())
        // While the bar slides away (e.g. Settings opened) it keeps showing the last tab.
        val lastTab = remember { mutableIntStateOf(0) }
        if (selectedTab >= 0) SideEffect { lastTab.intValue = selectedTab }
        val motion = MaterialTheme.motionScheme
        var sharedMonth by rememberSaveable(stateSaver = MonthSaver) { mutableStateOf<YearMonth?>(null) }
        val currentOnRecapOpened by rememberUpdatedState(onRecapOpened)
        // A shared link waiting for the Wishlist tab to offer it to the add sheet.
        var pendingAdd by rememberSaveable { mutableStateOf<String?>(null) }
        // A shared link waiting for «Procurar noutras lojas» (on top when it came) to add it to its product.
        var searchShare by rememberSaveable { mutableStateOf<String?>(null) }
        val top = backStack.lastOrNull()
        LaunchedEffect(top) { if (top !is PhoneSearchRoute) searchShare = null }
        val currentOnLinkHandled by rememberUpdatedState(onIncomingLinkHandled)
        val snackbar = remember { SnackbarHostState() }
        val invalidLinkText = stringResource(R.string.wishlist_link_invalid)
        val scope = rememberCoroutineScope()
        LaunchedEffect(incomingLink) {
            when (incomingLink) {
                null -> return@LaunchedEffect
                // While «Procurar noutras lojas» is on top, the link is for the product being searched.
                is IncomingLink.SharedUrl -> if (backStack.lastOrNull() is PhoneSearchRoute) {
                    searchShare = incomingLink.url
                } else {
                    pendingAdd = incomingLink.url
                    backStack.selectTab(WishlistRoute)
                }
                is IncomingLink.Pairing ->
                    backStack.add(WishlistServerRoute(incomingLink.config.url, incomingLink.config.token))
                is IncomingLink.Product -> {
                    backStack.selectTab(WishlistRoute)
                    backStack.add(WishlistProductRoute(incomingLink.productId))
                }
                IncomingLink.OpenServer -> backStack.add(WishlistServerRoute())
                // Tapped again (widget, reminder) while «Atualizar preços» is open: not a second one.
                IncomingLink.PhoneRead -> if (backStack.lastOrNull() !is PhoneReadRoute) backStack.add(PhoneReadRoute())
                IncomingLink.InvalidPairing -> {
                    // Consuming the link changes this effect's key and cancels it, so the
                    // message is shown from a scope that outlives the effect.
                    scope.launch { snackbar.showSnackbar(invalidLinkText) }
                }
            }
            currentOnLinkHandled()
        }
        LaunchedEffect(recapRequest) {
            if (recapRequest != null) {
                backStack.openRecap(recapRequest)
                currentOnRecapOpened()
            }
        }
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                AnimatedVisibility(
                    visible = selectedTab >= 0,
                    enter = slideInVertically(motion.defaultSpatialSpec<IntOffset>()) { it } +
                        fadeIn(motion.defaultEffectsSpec()),
                    exit = slideOutVertically(motion.defaultSpatialSpec<IntOffset>()) { it } +
                        fadeOut(motion.defaultEffectsSpec()),
                ) {
                    NavigationBar {
                        val shown = if (selectedTab >= 0) selectedTab else lastTab.intValue
                        TabItems.forEachIndexed { index, item ->
                            val selected = index == shown
                            NavigationBarItem(
                                selected = selected,
                                // On a page of Análise (or a list or product of Wishlist) its tab goes back to the overview.
                                onClick = {
                                    if (index != selectedTab || backStack.last().isTabSubPage()) {
                                        backStack.selectTab(Tabs[index])
                                    }
                                },
                                icon = { Symbol(item.icon, filled = selected) },
                                label = { Text(stringResource(item.label)) },
                                alwaysShowLabel = true,
                            )
                        }
                    }
                }
            },
        ) { contentPadding ->
            // The content fills the whole window; the padding is handed to the screens instead.
            SharedTransitionLayout {
                CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                    NavDisplay(
                        backStack = backStack,
                        onBack = { backStack.removeLastOrNull() },
                        modifier = Modifier.fillMaxSize(),
                        sharedTransitionScope = this,
                        transitionSpec = { forward(motion) },
                        popTransitionSpec = { backward(motion) },
                        predictivePopTransitionSpec = { backward(motion) },
                        entryDecorators = listOf(
                            rememberSaveableStateHolderNavEntryDecorator(),
                            rememberViewModelStoreNavEntryDecorator(),
                        ),
                        entryProvider = entryProvider {
                            entry<HomeRoute> {
                                val navigation = remember(backStack) {
                                    HomeNavigation(
                                        openSettings = { backStack.add(SettingsRoute) },
                                        openTransactions = { filter -> backStack.selectTab(TransactionsRoute(filter)) },
                                        openCategory = { id, month -> backStack.add(CategoryDetailRoute(id, month)) },
                                        openSettle = { month ->
                                            // Acertos over Análise, which back returns to on that month.
                                            sharedMonth = month
                                            backStack.selectTab(AnalysisRoute)
                                            backStack.add(AnalysisPageRoute(AnalysisPage.SETTLE, month))
                                        },
                                        openTransaction = { id, month ->
                                            backStack.selectTab(TransactionsRoute(TransactionFilter(month = month), openDetail = id))
                                        },
                                        openAnalysis = { month ->
                                            // The tips page over Análise, which back returns to on that month.
                                            sharedMonth = month
                                            backStack.selectTab(AnalysisRoute)
                                            backStack.add(AnalysisPageRoute(AnalysisPage.TIPS, month))
                                        },
                                        month = { sharedMonth },
                                        onMonthShown = { sharedMonth = it },
                                    )
                                }
                                home(contentPadding, navigation)
                            }
                            entry<TransactionsRoute> { route -> transactions(route, contentPadding) }
                            entry<AnalysisRoute> {
                                val navigation = remember(backStack) {
                                    AnalysisNavigation(
                                        openTransactions = { filter, day -> backStack.selectTab(TransactionsRoute(filter, day)) },
                                        openCategory = { id, month -> backStack.add(CategoryDetailRoute(id, month)) },
                                        month = { sharedMonth },
                                        onMonthChange = { sharedMonth = it },
                                        openRecap = { month -> backStack.openRecap(month) },
                                        openPage = { page, month -> backStack.add(AnalysisPageRoute(page, month)) },
                                    )
                                }
                                analysis(contentPadding, navigation)
                            }
                            entry<AnalysisPageRoute> { route ->
                                val navigation = remember(backStack) {
                                    AnalysisPageNavigation(
                                        onBack = { backStack.removeLastOrNull() },
                                        openTransactions = { filter, day -> backStack.selectTab(TransactionsRoute(filter, day)) },
                                        openCategory = { id, month -> backStack.add(CategoryDetailRoute(id, month)) },
                                    )
                                }
                                analysisPage(route, contentPadding, navigation)
                            }
                            entry<CategoryDetailRoute> { route ->
                                val navigation = remember(backStack) {
                                    CategoryDetailNavigation(
                                        onBack = { backStack.removeLastOrNull() },
                                        openTransactions = { filter -> backStack.selectTab(TransactionsRoute(filter)) },
                                        openRule = { backStack.add(RulesRoute(it)) },
                                    )
                                }
                                categoryDetail(route, contentPadding, navigation)
                            }
                            entry<RecapRoute> { route ->
                                val navigation = remember(backStack) {
                                    RecapNavigation(
                                        onClose = { backStack.removeLastOrNull() },
                                        openAnalysis = { month ->
                                            sharedMonth = month
                                            backStack.selectTab(AnalysisRoute)
                                        },
                                    )
                                }
                                recap(route, contentPadding, navigation)
                            }
                            entry<WishlistRoute> {
                                val navigation = remember(backStack) {
                                    WishlistNavigation(
                                        onBack = { backStack.removeLastOrNull() },
                                        openList = { backStack.add(WishlistListRoute(it)) },
                                        openProduct = { backStack.add(WishlistProductRoute(it)) },
                                        openServerSettings = { backStack.add(WishlistServerRoute()) },
                                        openPhoneRead = { backStack.add(PhoneReadRoute(it)) },
                                        pendingAdd = { pendingAdd },
                                        onPendingAddHandled = { pendingAdd = null },
                                    )
                                }
                                wishlist(contentPadding, navigation)
                            }
                            entry<WishlistListRoute> { route ->
                                val navigation = remember(backStack) {
                                    WishlistNavigation(
                                        onBack = { backStack.removeLastOrNull() },
                                        openProduct = { backStack.add(WishlistProductRoute(it)) },
                                    )
                                }
                                wishlistList(route, contentPadding, navigation)
                            }
                            entry<WishlistProductRoute> { route ->
                                wishlistProduct(
                                    route,
                                    contentPadding,
                                    { backStack.removeLastOrNull() },
                                    { id, month ->
                                        // The movement that paid for it, in its month, as Início's Recentes opens one.
                                        backStack.selectTab(TransactionsRoute(TransactionFilter(month = month), openDetail = id))
                                    },
                                    { offerId -> backStack.add(PhoneReadRoute(listOf(offerId))) },
                                    { backStack.add(PhoneSearchRoute(route.productId)) },
                                )
                            }
                            entry<PhoneReadRoute> { route ->
                                phoneRead(route, contentPadding) { backStack.removeLastOrNull() }
                            }
                            entry<PhoneSearchRoute> { route ->
                                phoneSearch(
                                    route, contentPadding, { backStack.removeLastOrNull() },
                                    searchShare.takeIf { backStack.lastOrNull() == route },
                                ) { searchShare = null }
                            }
                            entry<SettingsRoute> {
                                settingsScreens.settings(contentPadding, { backStack.removeLastOrNull() }) { backStack.add(it) }
                            }
                            entry<CategoriesRoute> { settingsScreens.categories(contentPadding) { backStack.removeLastOrNull() } }
                            entry<RulesRoute> { route ->
                                settingsScreens.rules(contentPadding, route.editRuleId) { backStack.removeLastOrNull() }
                            }
                            entry<ImportsRoute> { settingsScreens.imports(contentPadding) { backStack.removeLastOrNull() } }
                            entry<WishlistServerRoute> { route ->
                                settingsScreens.wishlistServer(contentPadding, route.url, route.token) { backStack.removeLastOrNull() }
                            }
                        },
                    )
                }
            }
        }
        importFlow { backStack.selectTab(TransactionsRoute(TransactionFilter(uncategorizedOnly = true))) }
        updateFlow()
    }
}

/**
 * Definições and the screens it pushes. `settings` gets the padding, back, and a way to open
 * [CategoriesRoute], [RulesRoute], [ImportsRoute] or [WishlistServerRoute]; the others get the padding and back, and
 * `rules` also the rule whose editor it opens with ([RulesRoute.editRuleId]).
 */
@Immutable
class SettingsScreens(
    val settings: @Composable (contentPadding: PaddingValues, onBack: () -> Unit, open: (NavKey) -> Unit) -> Unit,
    val categories: @Composable (contentPadding: PaddingValues, onBack: () -> Unit) -> Unit,
    val rules: @Composable (contentPadding: PaddingValues, editRuleId: Long?, onBack: () -> Unit) -> Unit,
    val imports: @Composable (contentPadding: PaddingValues, onBack: () -> Unit) -> Unit,
    val wishlistServer: @Composable (contentPadding: PaddingValues, url: String?, token: String?, onBack: () -> Unit) -> Unit =
        { _, _, _, _ -> },
)

/** The real screens, each with its Hilt view model scoped to its back-stack entry. */
val HiltSettingsScreens = SettingsScreens(
    settings = { padding, onBack, open ->
        SettingsDestination(
            contentPadding = padding,
            onBack = onBack,
            onOpenCategories = { open(CategoriesRoute) },
            onOpenRules = { open(RulesRoute()) },
            onOpenImports = { open(ImportsRoute) },
            onOpenWishlistServer = { open(WishlistServerRoute()) },
        )
    },
    categories = { padding, onBack -> CategoriesDestination(padding, onBack) },
    rules = { padding, editRuleId, onBack -> RulesDestination(padding, onBack, editRuleId = editRuleId) },
    imports = { padding, onBack -> ImportsDestination(padding, onBack) },
    wishlistServer = { padding, url, token, onBack -> WishlistServerDestination(padding, onBack, url, token) },
)

/** Which tab [key] belongs to, or -1 when it is not a tab (e.g. Settings). */
private fun tabIndexOf(key: NavKey): Int = when (key) {
    HomeRoute -> 0
    is TransactionsRoute -> 1
    AnalysisRoute, is AnalysisPageRoute -> 2
    WishlistRoute, is WishlistListRoute, is WishlistProductRoute -> 3
    else -> -1
}

/** A page pushed over a tab, which the tab's own button goes back from. */
private fun NavKey.isTabSubPage(): Boolean =
    this is AnalysisPageRoute || this is WishlistListRoute || this is WishlistProductRoute

/** Shows [tab]: Início alone at the base, or Início plus [tab]. Never stacks tab history. */
private fun NavBackStack<NavKey>.selectTab(tab: NavKey) {
    if (last() == tab) return
    while (size > 1) removeAt(lastIndex)
    if (tab != HomeRoute) add(tab)
}

/** Puts the recap of [month] on top; one already open is replaced, so recaps never pile up. */
private fun NavBackStack<NavKey>.openRecap(month: YearMonth) {
    if (last() == RecapRoute(month)) return
    removeAll { it is RecapRoute }
    add(RecapRoute(month))
}

private fun forward(motion: MotionScheme): ContentTransform =
    (slideInHorizontally(motion.defaultSpatialSpec()) { it / 4 } + fadeIn(motion.defaultEffectsSpec()))
        .togetherWith(slideOutHorizontally(motion.defaultSpatialSpec()) { -it / 4 } + fadeOut(motion.fastEffectsSpec()))

private fun backward(motion: MotionScheme): ContentTransform =
    (slideInHorizontally(motion.defaultSpatialSpec()) { -it / 4 } + fadeIn(motion.defaultEffectsSpec()))
        .togetherWith(slideOutHorizontally(motion.defaultSpatialSpec()) { it / 4 } + fadeOut(motion.fastEffectsSpec()))
