package pt.walintel.ui.analysis

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.walintel.analysis.MonthAnalysis
import pt.walintel.core.analysis.RecurringState
import pt.walintel.ui.navigation.AnalysisPage
import pt.walintel.data.TransactionFilter
import pt.walintel.platform.rememberXlsxPicker
import pt.walintel.R
import pt.walintel.ui.components.EntryTile
import pt.walintel.ui.components.entrance
import pt.walintel.ui.home.AnalysisFailed
import pt.walintel.ui.home.EmptyMonth
import pt.walintel.ui.home.MonthHeader
import pt.walintel.ui.home.NoData
import pt.walintel.ui.home.TopFade
import pt.walintel.ui.home.fadeTop
import pt.walintel.ui.recap.RecapPermissionCard
import pt.walintel.ui.tips.TipSpotlight
import pt.walintel.ui.tips.rememberHiddenTips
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
    val openTransactions: (filter: TransactionFilter, focusDay: LocalDate?) -> Unit,
    val openCategory: (categoryId: Long, month: YearMonth) -> Unit,
    val month: () -> YearMonth? = { null },
    val onMonthChange: (YearMonth?) -> Unit = {},
    val openRecap: (YearMonth) -> Unit = {},
    val openPage: (AnalysisPage, YearMonth) -> Unit = { _, _ -> },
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
        onImport = onImport,
        onOpenTransactions = navigation.openTransactions,
        onOpenCategory = navigation.openCategory,
        onOpenPage = { page -> state.month?.let { navigation.openPage(page, it) } },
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
 * so it clears the bar. Without data it shows Início's empty state. [recapCard]
 * (the offer of the month recap) comes first, when it has anything to show; a month before the
 * latest one then offers its recap ([onOpenRecap]).
 */
@Composable
fun AnalysisScreen(
    state: AnalysisUiState,
    contentPadding: PaddingValues,
    onShowMonth: (YearMonth) -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenTransactions: (TransactionFilter, LocalDate?) -> Unit = { _, _ -> },
    onOpenCategory: (Long, YearMonth) -> Unit = { _, _ -> },
    onRecurringState: (key: String, state: RecurringState) -> Unit = { _, _ -> },
    onDismissTip: (key: String) -> Unit = {},
    onOpenRecap: (YearMonth) -> Unit = {},
    onOpenPage: (AnalysisPage) -> Unit = {},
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
                MonthHeader(null, false, false, {}, {}, null, Modifier.padding(top = top))
                NoData(onImport, Modifier.weight(1f).padding(bottom = bottom))
            }
            else -> {
                MonthHeader(
                    month = month,
                    canGoBack = month > first,
                    canGoForward = month < last,
                    onPrevious = { onShowMonth(month.minusMonths(1)) },
                    onNext = { onShowMonth(month.plusMonths(1)) },
                    onOpenSettings = null,
                    modifier = Modifier.padding(top = top),
                )
                val actions = remember(onOpenTransactions, onOpenCategory, onShowMonth, onRecurringState, onDismissTip, onOpenRecap) {
                    SectionActions(onOpenTransactions, onOpenCategory, onShowMonth, onRecurringState, onDismissTip, onOpenRecap)
                }
                if (state.failed) {
                    AnalysisFailed(Modifier.weight(1f).padding(bottom = bottom))
                } else {
                    MonthContent(state.analysis, last, bottom, onImport, actions, onOpenPage, recapCard, Modifier.weight(1f))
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
    onOpenPage: (AnalysisPage) -> Unit,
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
            else -> Sections(current, current.month < lastMonth, bottom, actions, onOpenPage, recapCard)
        }
    }
}

@Composable
private fun Sections(
    analysis: MonthAnalysis,
    offerRecap: Boolean,
    bottom: Dp,
    actions: SectionActions,
    onOpenPage: (AnalysisPage) -> Unit,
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
        SummaryCard(analysis.summary, next())
        if (showsHistory(analysis)) MonthsSection(analysis.history, month, actions.showMonth, next())
        TipHighlight(analysis, actions, onOpenPage, next())
        EntryGrid(analysis, onOpenPage, next())
        recapCard(next())
        if (offerRecap) RecapLink(month, { actions.openRecap(month) }, next())
    }
}

/**
 * The first tip of the month on a highlight card, and «Ver todas (N)» (which opens the page of
 * tips) when there are more. ✕ hides the tip at once and dismisses it for good; a tip that is
 * not about one category opens the page of tips.
 */
@Composable
private fun TipHighlight(
    analysis: MonthAnalysis,
    actions: SectionActions,
    onOpenPage: (AnalysisPage) -> Unit,
    modifier: Modifier,
) {
    val first = analysis.tips.firstOrNull()
    var hidden by rememberHiddenTips(listOfNotNull(first))
    val tip = first?.takeIf { it.key !in hidden } ?: return
    Column(modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TipSpotlight(
            tip = tip,
            categories = analysis.categories,
            openCategory = actions.openCategory,
            openOther = { onOpenPage(AnalysisPage.TIPS) },
            onDismiss = {
                hidden = hidden + tip.key
                actions.dismissTip(tip.key)
            },
        )
        if (analysis.tips.size > 1) {
            TextButton(onClick = { onOpenPage(AnalysisPage.TIPS) }, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.home_see_all, analysis.tips.size))
            }
        }
    }
}

/** The four areas with a page of their own, 2×2, each with a line of what is in it. */
@Composable
private fun EntryGrid(analysis: MonthAnalysis, onOpenPage: (AnalysisPage) -> Unit, modifier: Modifier) {
    val entries = listOf(
        Triple(AnalysisPage.SPENDING, "shopping_bag", R.string.analysis_entry_spending),
        Triple(AnalysisPage.FIXED, "event_repeat", R.string.analysis_entry_fixed),
        Triple(AnalysisPage.SETTLE, "group", R.string.analysis_settle),
        Triple(AnalysisPage.BALANCE, "account_balance_wallet", R.string.analysis_entry_balance),
    )
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        entries.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { (page, icon, title) ->
                    EntryTile(
                        icon = icon,
                        title = stringResource(title),
                        summary = entrySummary(page, analysis),
                        onClick = { onOpenPage(page) },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        }
    }
}

/** «Últimos 6 meses» needs at least two months with movements to compare. */
private fun showsHistory(analysis: MonthAnalysis): Boolean =
    analysis.history.count { it.inCents != 0L || it.outCents != 0L } >= 2
