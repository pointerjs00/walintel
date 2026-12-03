package pt.walintel.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.analysis.BudgetProgress
import pt.walintel.core.analysis.Pace
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatMonthName
import pt.walintel.core.format.formatMonthYear
import pt.walintel.core.format.formatShortDay
import pt.walintel.core.summary.CategoryBar
import pt.walintel.core.summary.MonthSummary
import pt.walintel.core.tips.BudgetLevel
import pt.walintel.core.tips.Tip
import pt.walintel.core.tips.budgetLevel
import pt.walintel.data.TransactionFilter
import pt.walintel.data.db.CategoryEntity
import pt.walintel.platform.rememberXlsxPicker
import pt.walintel.ui.charts.PaceChart
import pt.walintel.ui.components.AmountText
import pt.walintel.ui.components.BudgetBar
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.components.EmptyState
import pt.walintel.ui.components.MEAL_CARD_SYMBOL
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.components.SectionCard
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.components.entrance
import pt.walintel.ui.theme.WalTheme
import pt.walintel.ui.theme.tabular
import pt.walintel.ui.tips.TipCard
import pt.walintel.ui.tips.categoryTarget
import pt.walintel.ui.tips.inlineEuros
import pt.walintel.ui.tips.rememberHiddenTips
import pt.walintel.ui.tips.tipIcon
import pt.walintel.ui.tips.tipText
import pt.walintel.ui.update.UpdateBanner
import pt.walintel.ui.update.UpdateViewModel
import pt.walintel.ui.update.activityUpdateViewModel
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * Where Início can take the user, and the month it shares with Análise. [openAnalysis] opens the
 * Análise tab; while it is null the tips that lead there show no «Ver». [month] reads the shared
 * month (Início opens on it; null means the latest month) and [onMonthShown] reports the month
 * Início has on screen, null when it is the latest (so a new import moves both screens on).
 */
@Immutable
class HomeNavigation(
    val openSettings: () -> Unit,
    val openTransactions: (TransactionFilter) -> Unit,
    val openCategory: (categoryId: Long, month: YearMonth) -> Unit,
    val openAnalysis: (() -> Unit)? = null,
    val month: () -> YearMonth? = { null },
    val onMonthShown: (YearMonth?) -> Unit = {},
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
    onOpenAnalysis: (() -> Unit)? = null,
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
    val import = rememberXlsxPicker()
    HomeScreen(
        state = state,
        contentPadding = contentPadding,
        onShowMonth = viewModel::showMonth,
        onOpenSettings = onOpenSettings,
        onOpenTransactions = onOpenTransactions,
        onImport = import,
        onOpenCategory = onOpenCategory,
        onOpenAnalysis = onOpenAnalysis,
        onDismissTip = viewModel::dismissTip,
        updateVersion = updateVersion,
        onUpdate = onUpdate,
        onDismissUpdate = onDismissUpdate,
    )
}

/**
 * Início: the month header over a pager with one page per month, from the first to the last with
 * data (empty months included). Each page scrolls on its own and applies [contentPadding] inside,
 * so it scrolls behind the floating bar.
 *
 * [updateVersion], when not null, shows the «Há uma versão nova» strip under the header.
 *
 * A month with movements shows the tiles, «Ritmo do mês», «Por categoria» (a category opens
 * [onOpenCategory]; «Por classificar» and «Outras» open the movements), «Orçamentos» and at most
 * one tip. A tip's «Ver» opens its category, or Análise through [onOpenAnalysis] (hidden while
 * that is null); its ✕ calls [onDismissTip] with the tip's key.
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
    onOpenAnalysis: (() -> Unit)? = null,
    onDismissTip: (key: String) -> Unit = {},
    updateVersion: String? = null,
    onUpdate: () -> Unit = {},
    onDismissUpdate: () -> Unit = {},
) {
    // The same instance while the callbacks stay the same, so the pages can skip recomposition.
    val actions = remember(onOpenTransactions, onOpenCategory, onOpenAnalysis, onDismissTip, onImport) {
        PageActions(onOpenTransactions, onOpenCategory, onOpenAnalysis, onDismissTip, onImport)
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
private class PageActions(
    val openTransactions: (TransactionFilter) -> Unit,
    val openCategory: (Long, YearMonth) -> Unit,
    val openAnalysis: (() -> Unit)?,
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
    // The accounts' balances and what is left to classify are not the month's: they stay put
    // while the months page by.
    Column(
        Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val card = state.cardBalanceCents?.let { cents -> state.cardBalanceDate?.let { cents to it } }
        if (state.balanceCents != null && state.balanceDate != null) {
            Balance(
                cents = state.balanceCents,
                // With the card too, each balance says its account.
                label = stringResource(
                    if (card == null) R.string.home_balance else R.string.home_balance_checking,
                    formatShortDay(state.balanceDate, state.today),
                ),
                modifier = Modifier.entrance(0),
            )
        }
        if (card != null) {
            CardBalance(card.first, formatShortDay(card.second, state.today), Modifier.entrance(0))
        }
        if (state.uncategorizedCount > 0) {
            UncategorizedChip(
                count = state.uncategorizedCount,
                onClick = { actions.openTransactions(TransactionFilter(uncategorizedOnly = true)) },
                modifier = Modifier.entrance(1),
            )
        }
    }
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
            categories = state.categories,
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
    categories: Map<Long, CategoryEntity>,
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
                Tiles(page.summary, Modifier.entrance(2))
                if (page.pace != null) MonthPace(page.pace, page, month, Modifier.entrance(3))
                ByCategory(page.bars, categories, month, actions, Modifier.entrance(4))
                if (page.budgets.isNotEmpty()) Budgets(page.budgets, categories, Modifier.entrance(5))
                // No spacing between the tip and the button: the tip brings its own gap, so
                // without a tip (or as it leaves) there is no empty slot.
                Column(Modifier.fillMaxWidth()) {
                    HomeTip(page.tip, categories, actions, Modifier.entrance(6))
                    PrimaryButton(
                        text = stringResource(R.string.action_import),
                        onClick = actions.import,
                        icon = "add",
                        modifier = Modifier.align(Alignment.CenterHorizontally).entrance(7),
                    )
                }
            }
        }
    }
}

@Composable
private fun Balance(cents: Long, label: String, modifier: Modifier) {
    Column(modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AmountText(cents, MaterialTheme.typography.displayMedium)
    }
}

/** The meal card's balance: a second, smaller line under the checking account's. */
@Composable
private fun CardBalance(cents: Long, day: String, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Symbol(MEAL_CARD_SYMBOL, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 20.dp)
        Text(
            stringResource(R.string.home_balance_meal_card, day),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        AmountText(cents, MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun Tiles(summary: MonthSummary, modifier: Modifier) {
    val colors = WalTheme.colors
    Row(
        modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Tile(stringResource(R.string.home_in), summary.inCents, colors.income)
        Tile(stringResource(R.string.home_out), summary.outCents, colors.expense)
        val saved = summary.savedCents
        Tile(
            label = stringResource(R.string.home_left),
            cents = saved,
            color = if (saved < 0) colors.expense else MaterialTheme.colorScheme.onSurface,
            signed = true,
            // No negative percentages: spending more than came in says so in words.
            detail = when {
                saved < 0 -> stringResource(R.string.home_overspent)
                else -> summary.savingsRate?.let { stringResource(R.string.home_saved, (it * 100).roundToInt()) }
            },
        )
    }
}

@Composable
private fun RowScope.Tile(label: String, cents: Long, color: Color, signed: Boolean = false, detail: String? = null) {
    Surface(
        modifier = Modifier.weight(1f).fillMaxHeight(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Tiles are a third of the width: amounts over 11 characters (e.g. «+12.345,67 €») step down a size.
            val long = formatEuros(cents, signed).length > 11
            val style = if (long) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium
            AmountText(cents, style, signed = signed, color = color)
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun UncategorizedChip(count: Int, onClick: () -> Unit, modifier: Modifier) {
    AssistChip(
        onClick = onClick,
        label = { Text(pluralStringResource(R.plurals.home_uncategorized, count, count)) },
        leadingIcon = { Symbol("help", tint = WalTheme.colors.warning, size = AssistChipDefaults.IconSize) },
        trailingIcon = { Symbol("chevron_right", size = AssistChipDefaults.IconSize) },
        modifier = modifier,
    )
}

/**
 * «Ritmo do mês»: this month's cumulative spend against the previous month's, and what it means.
 */
@Composable
private fun MonthPace(pace: Pace, page: MonthPage, month: YearMonth, modifier: Modifier) {
    val previousName = formatMonthName(month.minusMonths(1))
    val spent = inlineEuros(pace.spentCents)
    val change = pace.changePercent
    // Without a comparable previous month (or with nothing spent in it) there is no percentage.
    val text = when {
        change == null || pace.previousCents == null -> stringResource(R.string.home_pace_alone, pace.day, spent)
        change < 0 -> stringResource(R.string.home_pace_less, pace.day, spent, -change, previousName)
        change > 0 -> stringResource(R.string.home_pace_more, pace.day, spent, change, previousName)
        else -> stringResource(R.string.home_pace_same, pace.day, spent, previousName)
    }
    SectionCard(modifier) {
        Text(
            stringResource(R.string.home_pace_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        PaceChart(
            current = page.dailyCumulative,
            previous = page.previousDailyCumulative,
            day = pace.day,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ByCategory(
    bars: List<CategoryBar>,
    categories: Map<Long, CategoryEntity>,
    month: YearMonth,
    actions: PageActions,
    modifier: Modifier,
) {
    if (bars.isEmpty()) return
    SectionCard(modifier) {
        Text(
            stringResource(R.string.home_by_category),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        CategoryBars(
            bars = bars,
            categories = categories,
            onOpen = { target ->
                when (target) {
                    is BarTarget.Category -> actions.openCategory(target.id, month)
                    BarTarget.Uncategorized -> actions.openTransactions(TransactionFilter(uncategorizedOnly = true, month = month))
                    BarTarget.Others -> actions.openTransactions(TransactionFilter(month = month))
                }
            },
        )
    }
}

/** «Orçamentos»: each budget's category, what was spent of the limit and a bar that warns. */
@Composable
private fun Budgets(budgets: List<BudgetProgress>, categories: Map<Long, CategoryEntity>, modifier: Modifier) {
    SectionCard(modifier) {
        Text(
            stringResource(R.string.home_budgets_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            budgets.forEach { budget -> key(budget.categoryId) { BudgetRow(budget, categories[budget.categoryId]) } }
        }
    }
}

@Composable
private fun BudgetRow(budget: BudgetProgress, category: CategoryEntity?) {
    val colors = WalTheme.colors
    val tint = category?.let { colors.categories[it.colorIndex.mod(colors.categories.size)] }
    val level = budgetLevel(budget.spentCents, budget.limitCents)
    val name = category?.name.orEmpty()
    val spent = formatEuros(budget.spentCents)
    val limit = formatEuros(budget.limitCents)
    val description = stringResource(R.string.home_budget_description, name, spent, limit)
    // Colour alone does not say it: the level is read out too.
    val state = when (level) {
        BudgetLevel.OVER_100 -> stringResource(R.string.home_budget_over)
        BudgetLevel.AT_LIMIT -> stringResource(R.string.home_budget_at_limit)
        BudgetLevel.WARN_80 -> stringResource(R.string.home_budget_near)
        null -> null
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clearAndSetSemantics {
                contentDescription = description
                if (state != null) stateDescription = state
            }
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CategoryAvatar(icon = category?.icon ?: "category", color = tint, size = 36.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                Text(
                    stringResource(R.string.home_budget_amount, spent, limit),
                    style = MaterialTheme.typography.labelLarge.tabular(),
                    color = if (level == BudgetLevel.OVER_100) colors.expense else Color.Unspecified,
                )
            }
            BudgetBar(budget.spentCents, budget.limitCents, tint = tint ?: MaterialTheme.colorScheme.primary)
        }
    }
}

/**
 * The month's tip, if any. ✕ hides it at once (it shrinks and fades out) and dismisses it for
 * good; the next tip, if the analysis has one, comes in after it.
 */
@Composable
private fun HomeTip(tip: Tip?, categories: Map<Long, CategoryEntity>, actions: PageActions, modifier: Modifier) {
    var hidden by rememberHiddenTips(listOfNotNull(tip))
    val shown = tip?.takeIf { it.key !in hidden }
    val motion = MaterialTheme.motionScheme
    AnimatedContent(
        targetState = shown,
        modifier = modifier.fillMaxWidth(),
        contentKey = { it?.key },
        transitionSpec = {
            (fadeIn(motion.defaultEffectsSpec()) + expandVertically(motion.defaultSpatialSpec()))
                .togetherWith(fadeOut(motion.fastEffectsSpec()) + shrinkVertically(motion.defaultSpatialSpec()))
                .using(SizeTransform(clip = true))
        },
        label = "tip",
    ) { current ->
        if (current == null) return@AnimatedContent
        val target = current.categoryTarget()
        val onView = when {
            target != null -> { { actions.openCategory(target.first, target.second) } }
            else -> actions.openAnalysis
        }
        TipCard(
            text = tipText(current, categories),
            icon = tipIcon(current),
            onView = onView,
            onDismiss = {
                hidden = hidden + current.key
                actions.dismissTip(current.key)
            },
            modifier = Modifier.padding(bottom = 16.dp),
        )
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
