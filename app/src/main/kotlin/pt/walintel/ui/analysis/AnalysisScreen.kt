package pt.walintel.ui.analysis

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.walintel.analysis.MonthAnalysis
import pt.walintel.analysis.toLinkFilter
import pt.walintel.core.analysis.RecurringState
import pt.walintel.core.statement.Account
import pt.walintel.data.TransactionFilter
import pt.walintel.platform.rememberXlsxPicker
import pt.walintel.ui.components.entrance
import pt.walintel.ui.home.AnalysisFailed
import pt.walintel.ui.home.EmptyMonth
import pt.walintel.ui.home.MonthHeader
import pt.walintel.ui.home.NoData
import pt.walintel.ui.home.TopFade
import pt.walintel.ui.home.fadeTop
import pt.walintel.ui.recap.RecapPermissionCard
import java.time.LocalDate
import java.time.YearMonth

/**
 * Where Análise can take the user, and the month it shares with Início. [openTransactions] gets a
 * filter and, for a day of the calendar, the day to scroll to. [month] reads the shared month (the
 * one Início had on screen; null means the latest) and [onMonthChange] reports each month the user
 * picks here, null for the latest. [openRecap] opens the recap of a month.
 */
@Immutable
class AnalysisNavigation(
    val openSettings: () -> Unit,
    val openTransactions: (filter: TransactionFilter, focusDay: LocalDate?) -> Unit,
    val openCategory: (categoryId: Long, month: YearMonth) -> Unit,
    val month: () -> YearMonth? = { null },
    val onMonthChange: (YearMonth?) -> Unit = {},
    val openRecap: (YearMonth) -> Unit = {},
)

/**
 * Análise wired to its view model (scoped to the back-stack entry, opened on the shared month) and
 * the file picker.
 */
@Composable
fun AnalysisDestination(
    contentPadding: PaddingValues,
    navigation: AnalysisNavigation,
    onImport: () -> Unit = rememberXlsxPicker(),
    viewModel: AnalysisViewModel = hiltViewModel<AnalysisViewModel, AnalysisViewModel.Factory>(
        creationCallback = { factory -> factory.create(navigation.month()) },
    ),
    recapCard: @Composable (Modifier) -> Unit = { modifier -> RecapPermissionCard(modifier) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // The shared month can change while this tab is under another screen (the month recap).
    val sharedMonth = navigation.month()
    LaunchedEffect(viewModel, sharedMonth) { viewModel.showShared(sharedMonth) }
    AnalysisScreen(
        state = state,
        contentPadding = contentPadding,
        onShowMonth = { month ->
            viewModel.showMonth(month)
            navigation.onMonthChange(month.takeIf { it != state.lastMonth })
        },
        onOpenSettings = navigation.openSettings,
        onImport = onImport,
        onOpenTransactions = navigation.openTransactions,
        onOpenCategory = navigation.openCategory,
        onRecurringState = viewModel::setRecurringState,
        onDismissTip = viewModel::dismissTip,
        onOpenRecap = navigation.openRecap,
        recapCard = recapCard,
    )
}

/** What the sections can open or change. */
@Immutable
internal class SectionActions(
    val openTransactions: (TransactionFilter, LocalDate?) -> Unit,
    val openCategory: (Long, YearMonth) -> Unit,
    val showMonth: (YearMonth) -> Unit,
    val setRecurringState: (String, RecurringState) -> Unit,
    val dismissTip: (String) -> Unit,
    val openRecap: (YearMonth) -> Unit,
)

/**
 * Análise: the month header with its arrows over the month's sections, each in its own card and
 * left out when it has nothing to show. The content scrolls and applies [contentPadding] inside,
 * so it scrolls behind the floating bar. Without data it shows Início's empty state. [recapCard]
 * (the offer of the month recap) comes first, when it has anything to show; a month before the
 * latest one then offers its recap ([onOpenRecap]).
 */
@Composable
fun AnalysisScreen(
    state: AnalysisUiState,
    contentPadding: PaddingValues,
    onShowMonth: (YearMonth) -> Unit,
    onOpenSettings: () -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenTransactions: (TransactionFilter, LocalDate?) -> Unit = { _, _ -> },
    onOpenCategory: (Long, YearMonth) -> Unit = { _, _ -> },
    onRecurringState: (key: String, state: RecurringState) -> Unit = { _, _ -> },
    onDismissTip: (key: String) -> Unit = {},
    onOpenRecap: (YearMonth) -> Unit = {},
    recapCard: @Composable (Modifier) -> Unit = {},
) {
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
        val bottom = contentPadding.calculateBottomPadding()
        val month = state.month
        val first = state.firstMonth
        val last = state.lastMonth
        when {
            // Nothing until the database answers, so the empty state never flashes.
            !state.loaded -> Unit
            !state.hasData || month == null || first == null || last == null -> {
                MonthHeader(null, false, false, {}, {}, onOpenSettings, Modifier.padding(top = top))
                NoData(onImport, Modifier.weight(1f).padding(bottom = bottom))
            }
            else -> {
                MonthHeader(
                    month = month,
                    canGoBack = month > first,
                    canGoForward = month < last,
                    onPrevious = { onShowMonth(month.minusMonths(1)) },
                    onNext = { onShowMonth(month.plusMonths(1)) },
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.padding(top = top),
                )
                val actions = remember(onOpenTransactions, onOpenCategory, onShowMonth, onRecurringState, onDismissTip, onOpenRecap) {
                    SectionActions(onOpenTransactions, onOpenCategory, onShowMonth, onRecurringState, onDismissTip, onOpenRecap)
                }
                if (state.failed) {
                    AnalysisFailed(Modifier.weight(1f).padding(bottom = bottom))
                } else {
                    MonthContent(state.analysis, last, bottom, onImport, actions, recapCard, Modifier.weight(1f))
                }
            }
        }
    }
}

/** The month's sections; a new month slides in from the side it comes from, as on Início. */
@Composable
private fun MonthContent(
    analysis: MonthAnalysis?,
    lastMonth: YearMonth,
    bottom: Dp,
    onImport: () -> Unit,
    actions: SectionActions,
    recapCard: @Composable (Modifier) -> Unit,
    modifier: Modifier,
) {
    val motion = MaterialTheme.motionScheme
    AnimatedContent(
        targetState = analysis,
        // The sections fade out as they scroll under the header, as Início's pages do.
        modifier = modifier.fillMaxWidth().fadeTop(TopFade),
        contentKey = { it?.month },
        contentAlignment = Alignment.TopCenter,
        transitionSpec = {
            val from = initialState?.month
            val to = targetState?.month
            val direction = if (from != null && to != null && to < from) -1 else 1
            (slideInHorizontally(motion.defaultSpatialSpec<IntOffset>()) { direction * it / 4 } + fadeIn(motion.defaultEffectsSpec()))
                .togetherWith(slideOutHorizontally(motion.defaultSpatialSpec<IntOffset>()) { -direction * it / 4 } + fadeOut(motion.fastEffectsSpec()))
        },
        label = "analysisMonth",
    ) { current ->
        when {
            // Still computing the first month: nothing yet, rather than zeros.
            current == null -> Box(Modifier.fillMaxSize())
            current.lastDay == null -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                EmptyMonth(current.month, onImport, Modifier.padding(bottom = bottom).entrance(0))
            }
            else -> Sections(current, current.month < lastMonth, bottom, actions, recapCard)
        }
    }
}

@Composable
private fun Sections(
    analysis: MonthAnalysis,
    offerRecap: Boolean,
    bottom: Dp,
    actions: SectionActions,
    recapCard: @Composable (Modifier) -> Unit,
) {
    val month = analysis.month
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            // The top gap is as tall as the fade, so nothing is faded until it scrolls.
            .padding(start = 16.dp, end = 16.dp, top = TopFade, bottom = bottom + 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        var index = 0
        fun next() = Modifier.entrance(index++)
        recapCard(next())
        if (offerRecap) RecapLink(month, { actions.openRecap(month) }, next())
        TipsSection(analysis.tips, analysis.categories, actions, next())
        if (showsHistory(analysis)) MonthsSection(analysis.history, month, actions.showMonth, next())
        if (analysis.merchants.isNotEmpty()) MerchantsSection(analysis.merchants, month, actions, next())
        if (analysis.small.count > 0) SmallSpendsSection(analysis.small, analysis.smallLimitCents, next())
        if (analysis.recurring.isNotEmpty()) RecurringSection(analysis.recurring, actions.setRecurringState, next())
        val refunds = analysis.refunds
        if (refunds.receivedCents > 0 || refunds.toLinkCount > 0) {
            RefundsSection(
                refunds,
                onToLink = { actions.openTransactions(toLinkFilter(month), null) },
                modifier = next(),
            )
        }
        if (analysis.people.isNotEmpty()) {
            SettleSection(
                analysis.people,
                analysis.personNames,
                onOpen = { id -> actions.openTransactions(TransactionFilter(personId = id), null) },
                modifier = next(),
            )
        }
        if (analysis.weekday != null || analysis.dailySpend.values.any { it > 0 }) {
            WeekdaySection(
                weekday = analysis.weekday,
                month = month,
                lastDay = analysis.lastDay ?: month.atEndOfMonth(),
                spend = analysis.dailySpend,
                onDay = { day -> actions.openTransactions(TransactionFilter(month = month), day) },
                modifier = next(),
            )
        }
        val accounts = balanceAccounts(analysis)
        if (accounts.isNotEmpty()) BalanceSection(analysis.balances, accounts, analysis.cardBalanceValid, next())
        if (analysis.bettingAllTime != null) BettingSection(analysis.betting, analysis.bettingAllTime, next())
    }
}

/** «Últimos 6 meses» needs at least two months with movements to compare. */
private fun showsHistory(analysis: MonthAnalysis): Boolean =
    analysis.history.count { it.inCents != 0L || it.outCents != 0L } >= 2

/**
 * The accounts «Saldo ao longo do tempo» shows, the checking account first. Each needs history:
 * balances from before this month.
 */
private fun balanceAccounts(analysis: MonthAnalysis): List<Account> = Account.entries.filter { account ->
    val first = analysis.balances[account]?.firstOrNull()?.first
    first != null && YearMonth.from(first) < analysis.month
}
