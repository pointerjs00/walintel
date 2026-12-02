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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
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
import pt.walintel.ui.components.NavItem
import pt.walintel.ui.components.WalIntelNavBar
import pt.walintel.ui.categories.CategoriesDestination
import pt.walintel.ui.categories.CategoryDetailDestination
import pt.walintel.ui.categories.CategoryDetailNavigation
import pt.walintel.ui.home.HomeNavigation
import pt.walintel.ui.home.HomeWithUpdates
import pt.walintel.ui.recap.RecapDestination
import pt.walintel.ui.recap.RecapNavigation
import pt.walintel.ui.rules.RulesDestination
import pt.walintel.ui.settings.ImportsDestination
import pt.walintel.ui.settings.SettingsDestination
import pt.walintel.ui.theme.ThemeMode
import pt.walintel.ui.theme.WalIntelTheme
import pt.walintel.ui.transactions.TransactionsDestination
import java.time.YearMonth

/** The key each tab opens with; a tab may also be showing a variant of it (e.g. a filter). */
private val Tabs: List<NavKey> = listOf(HomeRoute, TransactionsRoute(), AnalysisRoute)
private val TabItems = listOf(
    NavItem("home", R.string.nav_home),
    NavItem("receipt_long", R.string.nav_transactions),
    NavItem("insights", R.string.nav_analysis),
)

/** Saves the shared month as its ISO text («2026-11»); no month saves nothing. */
private val MonthSaver = Saver<YearMonth?, String>(save = { it?.toString() }, restore = YearMonth::parse)

/**
 * The app shell: theme, floating navigation bar and the Navigation 3 back stack.
 *
 * Início is always at the bottom of the stack. Another tab sits right above it and choosing a
 * tab replaces it, so tabs never pile up: back from any other tab returns to Início, and back on
 * Início leaves the app.
 *
 * The bar floats over the content. Every screen gets the space the bar and the system bars take
 * as `contentPadding` and applies it inside its scrolling content, so lists scroll behind the bar.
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
        { route, padding -> TransactionsDestination(route.filter, padding, focusDay = route.focusDay) },
    analysis: @Composable (contentPadding: PaddingValues, navigation: AnalysisNavigation) -> Unit =
        { padding, navigation -> AnalysisDestination(padding, navigation) },
    categoryDetail: @Composable (route: CategoryDetailRoute, contentPadding: PaddingValues, navigation: CategoryDetailNavigation) -> Unit =
        { route, padding, navigation -> CategoryDetailDestination(route, padding, navigation) },
    settingsScreens: SettingsScreens = HiltSettingsScreens,
    recap: @Composable (route: RecapRoute, contentPadding: PaddingValues, navigation: RecapNavigation) -> Unit =
        { route, padding, navigation -> RecapDestination(route, padding, navigation) },
    recapRequest: YearMonth? = null,
    onRecapOpened: () -> Unit = {},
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
        LaunchedEffect(recapRequest) {
            if (recapRequest != null) {
                backStack.openRecap(recapRequest)
                currentOnRecapOpened()
            }
        }
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                AnimatedVisibility(
                    visible = selectedTab >= 0,
                    enter = slideInVertically(motion.defaultSpatialSpec<IntOffset>()) { it } +
                        fadeIn(motion.defaultEffectsSpec()),
                    exit = slideOutVertically(motion.defaultSpatialSpec<IntOffset>()) { it } +
                        fadeOut(motion.defaultEffectsSpec()),
                ) {
                    Box(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        WalIntelNavBar(
                            items = TabItems,
                            selected = if (selectedTab >= 0) selectedTab else lastTab.intValue,
                            onSelect = { index -> if (index != selectedTab) backStack.selectTab(Tabs[index]) },
                        )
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
                                        openAnalysis = { backStack.selectTab(AnalysisRoute) },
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
                                        openSettings = { backStack.add(SettingsRoute) },
                                        openTransactions = { filter, day -> backStack.selectTab(TransactionsRoute(filter, day)) },
                                        openCategory = { id, month -> backStack.add(CategoryDetailRoute(id, month)) },
                                        month = { sharedMonth },
                                        onMonthChange = { sharedMonth = it },
                                        openRecap = { month -> backStack.openRecap(month) },
                                    )
                                }
                                analysis(contentPadding, navigation)
                            }
                            entry<CategoryDetailRoute> { route ->
                                val navigation = remember(backStack) {
                                    CategoryDetailNavigation(
                                        onBack = { backStack.removeLastOrNull() },
                                        openTransactions = { filter -> backStack.selectTab(TransactionsRoute(filter)) },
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
                            entry<SettingsRoute> {
                                settingsScreens.settings(contentPadding, { backStack.removeLastOrNull() }) { backStack.add(it) }
                            }
                            entry<CategoriesRoute> { settingsScreens.categories(contentPadding) { backStack.removeLastOrNull() } }
                            entry<RulesRoute> { settingsScreens.rules(contentPadding) { backStack.removeLastOrNull() } }
                            entry<ImportsRoute> { settingsScreens.imports(contentPadding) { backStack.removeLastOrNull() } }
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
 * [CategoriesRoute], [RulesRoute] or [ImportsRoute]; the others get the padding and back.
 */
@Immutable
class SettingsScreens(
    val settings: @Composable (contentPadding: PaddingValues, onBack: () -> Unit, open: (NavKey) -> Unit) -> Unit,
    val categories: @Composable (contentPadding: PaddingValues, onBack: () -> Unit) -> Unit,
    val rules: @Composable (contentPadding: PaddingValues, onBack: () -> Unit) -> Unit,
    val imports: @Composable (contentPadding: PaddingValues, onBack: () -> Unit) -> Unit,
)

/** The real screens, each with its Hilt view model scoped to its back-stack entry. */
val HiltSettingsScreens = SettingsScreens(
    settings = { padding, onBack, open ->
        SettingsDestination(
            contentPadding = padding,
            onBack = onBack,
            onOpenCategories = { open(CategoriesRoute) },
            onOpenRules = { open(RulesRoute) },
            onOpenImports = { open(ImportsRoute) },
        )
    },
    categories = { padding, onBack -> CategoriesDestination(padding, onBack) },
    rules = { padding, onBack -> RulesDestination(padding, onBack) },
    imports = { padding, onBack -> ImportsDestination(padding, onBack) },
)

/** Which tab [key] belongs to, or -1 when it is not a tab (e.g. Settings). */
private fun tabIndexOf(key: NavKey): Int = when (key) {
    HomeRoute -> 0
    is TransactionsRoute -> 1
    AnalysisRoute -> 2
    else -> -1
}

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
