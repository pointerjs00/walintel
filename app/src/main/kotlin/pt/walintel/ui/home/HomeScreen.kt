package pt.walintel.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.core.format.formatMonthYear
import pt.walintel.data.TransactionFilter
import pt.walintel.platform.rememberXlsxPicker
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.components.EmptyState
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.components.entrance
import pt.walintel.ui.theme.WalTheme
import pt.walintel.ui.update.UpdateBanner
import pt.walintel.ui.update.UpdateViewModel
import pt.walintel.ui.update.activityUpdateViewModel
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * Where Início can take the user, and the month it shares with Análise. [openAnalysis] opens the tips
 * page of Análise over that month; while it is null the tips that lead there show no «Ver». [month] reads the shared
 * month (Início opens on it; null means the latest month) and [onMonthShown] reports the month
 * Início has on screen, null when it is the latest (so a new import moves both screens on).
 * [openSettle] opens the settling of a month's balances with people, [openTransaction] the
 * detail of one movement, and [openImport] replaces the file picker Início opens by itself (the
 * one the movements tab uses).
 */
@Immutable
class HomeNavigation(
    val openSettings: () -> Unit,
    val openTransactions: (TransactionFilter) -> Unit,
    val openCategory: (categoryId: Long, month: YearMonth) -> Unit,
    val openSettle: (YearMonth) -> Unit,
    val openTransaction: (Long, YearMonth) -> Unit,
    val openAnalysis: ((YearMonth) -> Unit)? = null,
    val month: () -> YearMonth? = { null },
    val onMonthShown: (YearMonth?) -> Unit = {},
    val openImport: (() -> Unit)? = null,
)

/** Início as the app shows it: [HomeDestination] plus the banner from the activity's updater. */
@Composable
fun HomeWithUpdates(
    contentPadding: PaddingValues,
    navigation: HomeNavigation,
    updates: UpdateViewModel = activityUpdateViewModel(),
) {
    val update by updates.state.collectAsStateWithLifecycle()
    HomeDestination(
        contentPadding = contentPadding,
        onOpenSettings = navigation.openSettings,
        onOpenTransactions = navigation.openTransactions,
        onOpenCategory = navigation.openCategory,
        onOpenAnalysis = navigation.openAnalysis,
        onOpenSettle = navigation.openSettle,
        onOpenTransaction = navigation.openTransaction,
        onImport = navigation.openImport,
        sharedMonth = navigation.month(),
        onMonthShown = navigation.onMonthShown,
        updateVersion = update.banner,
        onUpdate = updates::update,
        onDismissUpdate = updates::dismissBanner,
    )
}

/**
 * Início wired to its view model (scoped to the back-stack entry) and the file picker. It opens on
 * [sharedMonth] (the month Análise had on screen), when there is one, and reports every month it
 * shows to [onMonthShown] (null for the latest month). Without a shared month it follows the
 * latest month.
 */
@Composable
fun HomeDestination(
    contentPadding: PaddingValues,
    onOpenSettings: () -> Unit,
    onOpenTransactions: (TransactionFilter) -> Unit,
    onOpenCategory: (categoryId: Long, month: YearMonth) -> Unit = { _, _ -> },
    onOpenAnalysis: ((YearMonth) -> Unit)? = null,
    onOpenSettle: (YearMonth) -> Unit = {},
    onOpenTransaction: (Long, YearMonth) -> Unit = { _, _ -> },
    onImport: (() -> Unit)? = null,
    sharedMonth: YearMonth? = null,
    onMonthShown: (YearMonth?) -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
    updateVersion: String? = null,
    onUpdate: () -> Unit = {},
    onDismissUpdate: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Only the month shared when Início comes on screen: afterwards Início moves it itself.
    val openingMonth = remember { sharedMonth }
    LaunchedEffect(viewModel) {
        if (openingMonth != null) viewModel.showMonth(openingMonth) else viewModel.followLatest()
    }
    val currentOnMonthShown by rememberUpdatedState(onMonthShown)
    LaunchedEffect(state.month, state.lastMonth) {
        state.month?.let { month -> currentOnMonthShown(month.takeIf { it != state.lastMonth }) }
    }
    // The chosen file goes to IncomingFiles, and the import sheet opens by itself.
    val picker = rememberXlsxPicker()
    HomeScreen(
        state = state,
        contentPadding = contentPadding,
        onShowMonth = viewModel::showMonth,
        onOpenSettings = onOpenSettings,
        onOpenTransactions = onOpenTransactions,
        onImport = onImport ?: picker,
        onOpenCategory = onOpenCategory,
        onOpenAnalysis = onOpenAnalysis,
        onOpenSettle = onOpenSettle,
        onOpenTransaction = onOpenTransaction,
        onDismissTip = viewModel::dismissTip,
        updateVersion = updateVersion,
        onUpdate = onUpdate,
        onDismissUpdate = onDismissUpdate,
    )
}

/**
 * Início: the month header over a pager with one page per month, from the first to the last with
 * data (empty months included). Each page scrolls on its own and applies [contentPadding] inside,
 * so its content scrolls under the system bars and the navigation bar.
 *
 * [updateVersion], when not null, shows the «Há uma versão nova» strip under the header.
 *
 * The balances stay put under the header; a month with movements shows, in this order, its card
 * («Gastaste» and the pace), «Para rever» (its rows open the movements through
 * [onOpenTransactions]; «Importar extrato» calls [onImport]), the highlights (the month's tip and
 * the people with an open balance, whose card calls [onOpenSettle]), «Categorias» (a category
 * opens [onOpenCategory]; «Ver todas» lists the bars, where «Por classificar» and «Outras» open
 * the movements) and «Recentes» (a movement calls [onOpenTransaction]). A tip's card opens its
 * category, or the tips page of Análise through [onOpenAnalysis] (no tap while that is null); its ✕ calls
 * [onDismissTip] with the tip's key.
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    contentPadding: PaddingValues,
    onShowMonth: (YearMonth) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenTransactions: (TransactionFilter) -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenCategory: (categoryId: Long, month: YearMonth) -> Unit = { _, _ -> },
    onOpenAnalysis: ((YearMonth) -> Unit)? = null,
    onOpenSettle: (YearMonth) -> Unit = {},
    onOpenTransaction: (Long, YearMonth) -> Unit = { _, _ -> },
    onDismissTip: (key: String) -> Unit = {},
    updateVersion: String? = null,
    onUpdate: () -> Unit = {},
    onDismissUpdate: () -> Unit = {},
) {
    // The same instance while the callbacks stay the same, so the pages can skip recomposition.
    val actions = remember(
        onOpenTransactions, onOpenCategory, onOpenAnalysis, onOpenSettle, onOpenTransaction, onDismissTip, onImport,
    ) {
        PageActions(
            onOpenTransactions, onOpenCategory, onOpenAnalysis, onOpenSettle, onOpenTransaction, onDismissTip, onImport,
        )
    }
    val banner: @Composable () -> Unit = {
        UpdateBanner(
            version = updateVersion,
            onUpdate = onUpdate,
            onDismiss = onDismissUpdate,
            modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
        )
    }
    val direction = LocalLayoutDirection.current
    Column(
        modifier
            .fillMaxSize()
            .padding(
                start = contentPadding.calculateStartPadding(direction),
                end = contentPadding.calculateEndPadding(direction),
            ),
    ) {
        val top = contentPadding.calculateTopPadding()
        val first = state.firstMonth
        val last = state.lastMonth
        val month = state.month
        when {
            // Nothing until the database answers, so the empty state never flashes.
            !state.loaded -> Unit
            !state.hasData || first == null || last == null || month == null -> {
                MonthHeader(null, false, false, {}, {}, onOpenSettings, Modifier.padding(top = top))
                banner()
                NoData(onImport, Modifier.weight(1f).padding(bottom = contentPadding.calculateBottomPadding()))
            }
            // Months before the first change the page indexes: start the pager over.
            else -> key(first) {
                MonthPager(state, first, last, month, top, contentPadding, onShowMonth, onOpenSettings, actions, banner)
            }
        }
    }
}

private fun monthsBetween(from: YearMonth, to: YearMonth): Int = ChronoUnit.MONTHS.between(from, to).toInt()

/** What a month's page can open or change. */
@Immutable
internal class PageActions(
    val openTransactions: (TransactionFilter) -> Unit,
    val openCategory: (Long, YearMonth) -> Unit,
    val openAnalysis: ((YearMonth) -> Unit)?,
    val openSettle: (YearMonth) -> Unit,
    val openTransaction: (Long, YearMonth) -> Unit,
    val dismissTip: (String) -> Unit,
    val import: () -> Unit,
)

/**
 * The months the pager asked of the view model since it last caught up, and the newest of them.
 * The view model may still answer an earlier swipe after a later one: an answer with a month
 * asked earlier is stale and must not move the pager.
 */
internal class MonthRequests {
    private val asked = HashSet<YearMonth>()
    private var latest: YearMonth? = null

    /** Whether some request is still unanswered. */
    val pending: Boolean get() = latest != null

    fun ask(month: YearMonth) {
        asked += month
        latest = month
    }

    /**
     * Whether the pager should move to [month], the view model's month now. The newest request
     * coming back clears the requests (the pager is already there). An earlier request coming
     * back is ignored. Any other month means the view model went elsewhere on its own (e.g. that
     * month's data went away): it is followed once the pager is still ([scrolling] false), rather
     * than waiting forever for a month that will not come.
     */
    fun shouldFollow(month: YearMonth, scrolling: Boolean): Boolean {
        val newest = latest ?: return true
        return when {
            month == newest -> {
                clear()
                false
            }
            month in asked || scrolling -> false
            else -> {
                clear()
                true
            }
        }
    }

    private fun clear() {
        asked.clear()
        latest = null
    }
}

@Composable
private fun ColumnScope.MonthPager(
    state: HomeUiState,
    first: YearMonth,
    last: YearMonth,
    month: YearMonth,
    top: Dp,
    contentPadding: PaddingValues,
    onShowMonth: (YearMonth) -> Unit,
    onOpenSettings: () -> Unit,
    actions: PageActions,
    banner: @Composable () -> Unit,
) {
    val count = monthsBetween(first, last) + 1
    val pager = rememberPagerState(initialPage = monthsBetween(first, month)) { count }
    val scope = rememberCoroutineScope()
    val motion = MaterialTheme.motionScheme
    val showMonth by rememberUpdatedState(onShowMonth)
    val vmMonth by rememberUpdatedState(month)
    // The months asked of the view model and not answered yet (see MonthRequests).
    val requests = remember { MonthRequests() }

    // The page the pager settles on is the month on screen. While a request is unanswered the
    // view model's month may be stale, so the settled month is asked again even if it matches.
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { page ->
            val settled = first.plusMonths(page.toLong())
            if (settled != vmMonth || requests.pending) {
                requests.ask(settled)
                showMonth(settled)
            }
        }
    }
    // And the other way round, when the view model moves on its own (its data went away, or it
    // follows a new latest month), once it has caught up with the requests.
    LaunchedEffect(month) {
        if (!requests.shouldFollow(month, scrolling = pager.isScrollInProgress)) return@LaunchedEffect
        val page = monthsBetween(first, month).coerceIn(0, count - 1)
        if (!pager.isScrollInProgress && pager.settledPage != page) pager.scrollToPage(page)
    }

    fun go(page: Int) {
        scope.launch { pager.animateScrollToPage(page, animationSpec = motion.defaultSpatialSpec()) }
    }

    val target = pager.targetPage
    MonthHeader(
        month = first.plusMonths(pager.currentPage.toLong()),
        canGoBack = target > 0,
        canGoForward = target < count - 1,
        onPrevious = { go(target - 1) },
        onNext = { go(target + 1) },
        onOpenSettings = onOpenSettings,
        modifier = Modifier.padding(top = top),
    )
    banner()
    // The balances are not the month's: they stay put while the months page by.
    BalanceCard(state, Modifier.padding(horizontal = 16.dp).entrance(0))
    HorizontalPager(
        state = pager,
        modifier = Modifier.weight(1f).fillMaxWidth().fadeTop(TopFade),
        key = { first.plusMonths(it.toLong()).toString() },
        verticalAlignment = Alignment.Top,
    ) { index ->
        val pageMonth = first.plusMonths(index.toLong())
        MonthContent(
            month = pageMonth,
            page = state.pages[pageMonth],
            failed = pageMonth in state.failedMonths,
            state = state,
            bottom = contentPadding.calculateBottomPadding(),
            actions = actions,
        )
    }
}

/** How far the paged content fades out as it scrolls under the fixed balance and chip. */
internal val TopFade = 12.dp

/** Fades the top [height] of the content to transparent, whatever is behind it. */
internal fun Modifier.fadeTop(height: Dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = height.toPx()
        drawRect(
            brush = Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = 0f, endY = fade),
            size = Size(size.width, fade),
            blendMode = BlendMode.DstIn,
        )
    }

@Composable
private fun MonthContent(
    month: YearMonth,
    page: MonthPage?,
    failed: Boolean,
    state: HomeUiState,
    bottom: Dp,
    actions: PageActions,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            // The top gap is as tall as the fade, so nothing is faded until it scrolls.
            .padding(start = 16.dp, end = 16.dp, top = TopFade, bottom = bottom + 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when {
            // Still loading this month: nothing yet, rather than zeros.
            page == null && failed -> AnalysisFailed(Modifier.entrance(2))
            page == null -> Unit
            !page.hasMovements -> EmptyMonth(month, actions.import, Modifier.entrance(2))
            else -> {
                MonthHero(page, month, Modifier.entrance(2))
                ReviewCard(
                    uncategorized = state.uncategorizedCount,
                    toLink = page.toLinkCount,
                    lastImportDate = state.lastImportDate,
                    today = state.today,
                    month = month,
                    actions = actions,
                    modifier = Modifier.entrance(3),
                )
                Highlights(page, state.categories, month, actions, Modifier.entrance(4))
                CategoriesBlock(page, state.categories, month, actions, Modifier.entrance(5))
                RecentBlock(page, month, state.today, actions, Modifier.entrance(6))
            }
        }
    }
}

/** What a month shows when its analysis failed; the analysis tries again by itself. */
@Composable
internal fun AnalysisFailed(modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        CategoryAvatar(icon = "error", color = WalTheme.colors.warning, size = 72.dp)
        Text(
            stringResource(R.string.analysis_failed),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun EmptyMonth(month: YearMonth, onImport: () -> Unit, modifier: Modifier) {
    Box(modifier.fillMaxWidth().padding(top = 32.dp), contentAlignment = Alignment.Center) {
        EmptyState(
            icon = "event_busy",
            title = stringResource(R.string.home_empty_month, formatMonthYear(month)),
            text = stringResource(R.string.home_empty_month_text),
        ) {
            PrimaryButton(stringResource(R.string.action_import), onClick = onImport, icon = "add")
        }
    }
}

@Composable
internal fun NoData(onImport: () -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.Center) {
        EmptyState(
            icon = "upload_file",
            title = stringResource(R.string.home_empty_title),
            text = stringResource(R.string.home_empty_text),
        ) {
            PrimaryButton(stringResource(R.string.home_empty_action), onClick = onImport, icon = "folder_open")
        }
        Spacer(Modifier.height(32.dp))
    }
}
