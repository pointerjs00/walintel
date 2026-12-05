package pt.walintel.ui.analysis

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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.walintel.R
import pt.walintel.analysis.MonthAnalysis
import pt.walintel.analysis.toLinkFilter
import pt.walintel.core.analysis.RecurringState
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatMonthYear
import pt.walintel.core.statement.Account
import pt.walintel.data.TransactionFilter
import pt.walintel.ui.components.entrance
import pt.walintel.ui.home.AnalysisFailed
import pt.walintel.ui.navigation.AnalysisPage
import pt.walintel.ui.navigation.AnalysisPageRoute
import pt.walintel.ui.navigation.ScreenHeader
import pt.walintel.ui.tips.inlineEuros
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

/** Where an Análise page can take the user, and how it goes back. */
@Immutable
class AnalysisPageNavigation(
    val onBack: () -> Unit,
    val openTransactions: (filter: TransactionFilter, focusDay: LocalDate?) -> Unit,
    val openCategory: (categoryId: Long, month: YearMonth) -> Unit,
)

/**
 * An Análise page wired to its view model, which loads the month of [route] (a page entry has a
 * view model store of its own).
 */
@Composable
fun AnalysisPageDestination(
    route: AnalysisPageRoute,
    contentPadding: PaddingValues,
    navigation: AnalysisPageNavigation,
    viewModel: AnalysisViewModel = hiltViewModel<AnalysisViewModel, AnalysisViewModel.Factory>(
        creationCallback = { factory -> factory.create(route.month) },
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AnalysisPageScreen(
        page = route.page,
        state = state,
        contentPadding = contentPadding,
        onBack = navigation.onBack,
        onOpenTransactions = navigation.openTransactions,
        onOpenCategory = navigation.openCategory,
        onRecurringState = viewModel::setRecurringState,
        onDismissTip = viewModel::dismissTip,
    )
}

private fun AnalysisPage.titleRes(): Int = when (this) {
    AnalysisPage.TIPS -> R.string.analysis_tips
    AnalysisPage.SPENDING -> R.string.analysis_entry_spending
    AnalysisPage.FIXED -> R.string.analysis_entry_fixed
    AnalysisPage.SETTLE -> R.string.analysis_settle
    AnalysisPage.BALANCE -> R.string.analysis_entry_balance
}

/**
 * One area of Análise on a page of its own: a back arrow with the title over the sections of the
 * area, each left out when it has nothing to show (the same conditions as ever). A page with none
 * says «Sem dados neste mês».
 */
@Composable
fun AnalysisPageScreen(
    page: AnalysisPage,
    state: AnalysisUiState,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenTransactions: (TransactionFilter, LocalDate?) -> Unit = { _, _ -> },
    onOpenCategory: (Long, YearMonth) -> Unit = { _, _ -> },
    onRecurringState: (key: String, state: RecurringState) -> Unit = { _, _ -> },
    onDismissTip: (key: String) -> Unit = {},
) {
    val direction = LocalLayoutDirection.current
    val bottom = contentPadding.calculateBottomPadding()
    Column(
        modifier
            .fillMaxSize()
            .padding(
                start = contentPadding.calculateStartPadding(direction),
                end = contentPadding.calculateEndPadding(direction),
            ),
    ) {
        ScreenHeader(
            title = stringResource(page.titleRes()),
            onBack = onBack,
            modifier = Modifier.padding(top = contentPadding.calculateTopPadding()),
            // The page is one month's: say which.
            actions = {
                state.month?.let {
                    Text(
                        formatMonthYear(it),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )
        val analysis = state.analysis
        when {
            !state.loaded -> Unit
            state.failed -> AnalysisFailed(Modifier.weight(1f).padding(bottom = bottom))
            analysis == null -> Unit
            !pageHasContent(page, analysis) -> Box(
                Modifier.weight(1f).fillMaxWidth().padding(bottom = bottom),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.analysis_no_data),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            else -> {
                val actions = remember(onOpenTransactions, onOpenCategory, onRecurringState, onDismissTip) {
                    SectionActions(onOpenTransactions, onOpenCategory, {}, onRecurringState, onDismissTip, {})
                }
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottom + 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    PageSections(page, analysis, actions)
                }
            }
        }
    }
}

/** The sections of [page], in the order Análise always had them, each under its own condition. */
@Composable
private fun PageSections(page: AnalysisPage, analysis: MonthAnalysis, actions: SectionActions) {
    val month = analysis.month
    var index = 0
    fun next() = Modifier.entrance(index++)
    when (page) {
        AnalysisPage.TIPS -> TipsSection(analysis.tips, analysis.categories, actions, next(), expanded = true)
        AnalysisPage.SPENDING -> {
            if (analysis.merchants.isNotEmpty()) MerchantsSection(analysis.merchants, month, actions, next())
            if (analysis.small.count > 0) SmallSpendsSection(analysis.small, analysis.smallLimitCents, next())
            if (showsWeekday(analysis)) {
                WeekdaySection(
                    weekday = analysis.weekday,
                    month = month,
                    lastDay = analysis.lastDay ?: month.atEndOfMonth(),
                    spend = analysis.dailySpend,
                    onDay = { day -> actions.openTransactions(TransactionFilter(month = month), day) },
                    modifier = next(),
                )
            }
        }
        AnalysisPage.FIXED ->
            if (analysis.recurring.isNotEmpty()) RecurringSection(analysis.recurring, actions.setRecurringState, next())
        AnalysisPage.SETTLE -> {
            // Refunds before the balances with people, as Análise always had them.
            if (showsRefunds(analysis)) {
                RefundsSection(
                    analysis.refunds,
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
        }
        AnalysisPage.BALANCE -> {
            val accounts = balanceAccounts(analysis)
            if (accounts.isNotEmpty()) BalanceSection(analysis.balances, accounts, analysis.cardBalanceValid, next())
            if (analysis.bettingAllTime != null) BettingSection(analysis.betting, analysis.bettingAllTime, next())
        }
    }
}

private fun showsWeekday(analysis: MonthAnalysis): Boolean =
    analysis.weekday != null || analysis.dailySpend.values.any { it > 0 }

private fun showsRefunds(analysis: MonthAnalysis): Boolean =
    analysis.refunds.receivedCents > 0 || analysis.refunds.toLinkCount > 0

/** Whether [page] has any section to show for [analysis]. */
internal fun pageHasContent(page: AnalysisPage, analysis: MonthAnalysis): Boolean = when (page) {
    AnalysisPage.TIPS -> analysis.tips.isNotEmpty()
    AnalysisPage.SPENDING -> analysis.merchants.isNotEmpty() || analysis.small.count > 0 || showsWeekday(analysis)
    AnalysisPage.FIXED -> analysis.recurring.isNotEmpty()
    AnalysisPage.SETTLE -> analysis.people.isNotEmpty() || showsRefunds(analysis)
    AnalysisPage.BALANCE -> balanceAccounts(analysis).isNotEmpty() || analysis.bettingAllTime != null
}

/**
 * The balance sheet's accounts «Saldo ao longo do tempo» shows, the checking account first. Each
 * needs history: balances from before this month.
 */
internal fun balanceAccounts(analysis: MonthAnalysis): List<Account> = Account.entries.filter { account ->
    val first = analysis.balances[account]?.firstOrNull()?.first
    first != null && YearMonth.from(first) < analysis.month
}

/** The one line an entry tile of the overview shows for [page]. */
@Composable
internal fun entrySummary(page: AnalysisPage, analysis: MonthAnalysis): String {
    val none = stringResource(R.string.analysis_no_data)
    if (!pageHasContent(page, analysis)) return none
    return when (page) {
        AnalysisPage.TIPS -> none
        AnalysisPage.SPENDING -> {
            val top = analysis.summary.expenses
                .filter { it.categoryId != null && it.categoryId in analysis.categories }
                .maxByOrNull { it.totalCents }
            if (top == null) {
                none
            } else {
                stringResource(
                    R.string.analysis_entry_spending_summary,
                    analysis.categories.getValue(top.categoryId!!).name,
                    inlineEuros(top.totalCents),
                )
            }
        }
        AnalysisPage.FIXED -> {
            // «ativos» are the confirmed ones, as the page's «Confirmados» says.
            val active = analysis.recurring.filter { it.second == RecurringState.CONFIRMED }
            if (analysis.recurring.isEmpty()) {
                none
            } else {
                pluralStringResource(
                    R.plurals.analysis_entry_fixed_summary,
                    active.size,
                    formatEuros(active.sumOf { it.first.monthlyCents }).removeSuffix(" €"),
                    active.size,
                )
            }
        }
        AnalysisPage.SETTLE -> {
            val largest = analysis.people
                .filter { it.balanceCents != 0L && it.personId in analysis.personNames }
                .maxByOrNull { abs(it.balanceCents) }
            when {
                largest != null -> {
                    val name = analysis.personNames.getValue(largest.personId)
                    stringResource(
                        if (largest.balanceCents > 0) R.string.home_person_owes else R.string.home_you_owe,
                        name,
                        inlineEuros(abs(largest.balanceCents)),
                    )
                }
                pageHasContent(page, analysis) -> stringResource(R.string.analysis_entry_settled)
                else -> none
            }
        }
        AnalysisPage.BALANCE -> {
            // The checking account's balance; with only the card's history that one's; with only
            // betting (the page has content) the section's name.
            val end = analysis.balances[Account.CHECKING]?.lastOrNull()?.second
                ?: analysis.balances[Account.MEAL_CARD]?.lastOrNull()?.second
            if (end == null) stringResource(R.string.analysis_betting) else inlineEuros(end)
        }
    }
}
