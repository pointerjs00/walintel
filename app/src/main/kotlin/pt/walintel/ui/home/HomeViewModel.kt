package pt.walintel.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.walintel.analysis.AnalysisRepository
import pt.walintel.analysis.BudgetProgress
import pt.walintel.analysis.MonthAnalysis
import pt.walintel.core.analysis.Pace
import pt.walintel.core.analysis.PersonBalance
import pt.walintel.core.statement.Account
import pt.walintel.core.summary.CategoryBar
import pt.walintel.core.summary.CategoryTotal
import pt.walintel.core.summary.MonthSummary
import pt.walintel.core.summary.categoryBars
import pt.walintel.core.tips.Tip
import pt.walintel.data.CategoryRepository
import pt.walintel.data.ImportRepository
import pt.walintel.data.TipRepository
import pt.walintel.data.TransactionRepository
import pt.walintel.data.db.CategoryEntity
import pt.walintel.data.db.TransactionEntity
import pt.walintel.data.db.TransactionWithCategory
import pt.walintel.di.DefaultDispatcher
import pt.walintel.ui.components.RingTone
import pt.walintel.ui.components.ringTone
import pt.walintel.ui.transactions.daysOf
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject
import kotlin.math.abs

/**
 * One month of the pager, from its [MonthAnalysis]: the summary, whether it has movements (none:
 * «Sem movimentos»), the «Por categoria» [bars] with their averages, the [pace] and its two
 * cumulative lines, the [budgets] and the one [tip] Início shows (the first of the analysis').
 * [toLinkCount] is the month's credits left to link, [people] the [homePeople] with an open
 * balance, [recent] the month's last [RECENT_COUNT] movements (newest first) and [ring] the
 * [categoryRing] of the grid.
 */
data class MonthPage(
    val summary: MonthSummary,
    val hasMovements: Boolean,
    val bars: List<CategoryBar> = categoryBars(summary.expenses, summary.outCents),
    val pace: Pace? = null,
    val dailyCumulative: List<Long> = emptyList(),
    val previousDailyCumulative: List<Long>? = null,
    val budgets: List<BudgetProgress> = emptyList(),
    val tip: Tip? = null,
    val toLinkCount: Int = 0,
    val people: List<Pair<String, Long>> = emptyList(),
    val recent: List<TransactionWithCategory> = emptyList(),
    val ring: List<CategoryRing> = categoryRing(summary, budgets),
)

/** How many movements Início lists under «Recentes». */
const val RECENT_COUNT = 3

/** How many categories the grid shows. */
const val RING_COUNT = 4

/** How many people with an open balance Início shows. */
const val PEOPLE_COUNT = 2

/**
 * One category of the grid: what it [spentCents] this month and the [fraction] the ring draws: of
 * its budget when it has one (over 1 when passed), else its share of everything spent. The [tone]
 * is neutral without a budget.
 */
data class CategoryRing(val categoryId: Long, val spentCents: Long, val fraction: Float, val tone: RingTone)

/** The [RING_COUNT] expense categories of [summary] with the most spending, with their rings. */
internal fun categoryRing(summary: MonthSummary, budgets: List<BudgetProgress>): List<CategoryRing> {
    val limits = budgets.associate { it.categoryId to it.limitCents }
    return summary.expenses
        .filter { it.categoryId != null && it.totalCents > 0 }
        .sortedWith(compareByDescending<CategoryTotal> { it.totalCents }.thenBy { it.categoryId })
        .take(RING_COUNT)
        .map { total ->
            val id = checkNotNull(total.categoryId)
            val limit = limits[id]?.takeIf { it > 0 }
            when {
                limit != null -> CategoryRing(
                    id,
                    total.totalCents,
                    total.totalCents.toFloat() / limit,
                    ringTone(total.totalCents, limit),
                )
                else -> CategoryRing(
                    id,
                    total.totalCents,
                    if (summary.outCents > 0) total.totalCents.toFloat() / summary.outCents else 0f,
                    RingTone.NEUTRAL,
                )
            }
        }
}

/**
 * The [PEOPLE_COUNT] people with a balance other than zero, the largest in absolute value first,
 * as (name, balance): positive when they owe the user, negative when the user owes them.
 */
internal fun homePeople(people: List<PersonBalance>, names: Map<Long, String>): List<Pair<String, Long>> =
    people
        .filter { it.balanceCents != 0L && it.personId in names }
        .sortedByDescending { abs(it.balanceCents) }
        .take(PEOPLE_COUNT)
        .map { names.getValue(it.personId) to it.balanceCents }

/**
 * Início. [month] is the month on screen, between [firstMonth] and [lastMonth] (the first and last
 * with data); [summary] is its summary. The balance is the checking account's, after its latest
 * movement; the card's balance ([cardBalanceCents]) is after the card's latest movement, and null
 * without card movements or while the card's balance is not valid
 * ([TransactionRepository.observeCardBalanceValid]: read on its own, so it never waits for, nor
 * hides with, the month on screen).
 * [pages] holds [month] and the months next to it, the only ones the pager can show without
 * loading; a month in [failedMonths] could not be analysed (the analysis tries again by itself).
 * Nothing shows until [loaded], so "no data" never flashes.
 */
data class HomeUiState(
    val hasData: Boolean,
    val month: YearMonth?,
    val firstMonth: YearMonth?,
    val lastMonth: YearMonth?,
    val balanceCents: Long?,
    val balanceDate: LocalDate?,
    val summary: MonthSummary?,
    val categories: Map<Long, CategoryEntity>,
    val uncategorizedCount: Int,
    val pages: Map<YearMonth, MonthPage> = emptyMap(),
    val failedMonths: Set<YearMonth> = emptySet(),
    val loaded: Boolean = false,
    /** Today, for the balance's date (the year shows when it is another year). */
    val today: LocalDate = LocalDate.MIN,
    val cardBalanceCents: Long? = null,
    val cardBalanceDate: LocalDate? = null,
    /** Where the latest statement imported ends (the day it was imported without a range); null before any import. */
    val lastImportDate: LocalDate? = null,
)

private val Initial = HomeUiState(
    hasData = false,
    month = null,
    firstMonth = null,
    lastMonth = null,
    balanceCents = null,
    balanceDate = null,
    summary = null,
    categories = emptyMap(),
    uncategorizedCount = 0,
)

/** The months with data and the one on screen (null when there is no data). */
private data class Range(val first: YearMonth, val last: YearMonth, val month: YearMonth)

private data class Loaded(
    val range: Range?,
    val pages: Map<YearMonth, MonthPage>,
    val failed: Set<YearMonth> = emptySet(),
)

private data class Others(
    val latest: TransactionEntity?,
    /** Null while the card's balance is not valid. */
    val latestCard: TransactionEntity?,
    val uncategorized: Int,
    val categories: Map<Long, CategoryEntity>,
    val today: LocalDate,
)

internal fun pageOf(analysis: MonthAnalysis) = MonthPage(
    summary = analysis.summary,
    hasMovements = analysis.lastDay != null,
    // The averages ride on the bars (computed in :core), so the screen only draws them.
    bars = categoryBars(analysis.summary.expenses, analysis.summary.outCents, averages = analysis.averages),
    pace = analysis.pace,
    dailyCumulative = analysis.dailyCumulative,
    previousDailyCumulative = analysis.previousDailyCumulative,
    budgets = analysis.budgets,
    tip = analysis.tips.firstOrNull(),
    toLinkCount = analysis.refunds.toLinkCount,
    people = homePeople(analysis.people, analysis.personNames),
)

/**
 * Início's data. It opens on the month of the latest movement; [showMonth] moves it. Only the
 * month on screen and its neighbours are analysed (by the [AnalysisRepository], off the main
 * thread); [dismissTip] puts a tip away for good.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val transactions: TransactionRepository,
    categories: CategoryRepository,
    private val analysis: AnalysisRepository,
    private val tips: TipRepository,
    imports: ImportRepository,
    private val clock: Clock,
    @DefaultDispatcher private val computeDispatcher: CoroutineDispatcher,
) : ViewModel() {
    /** Chosen by the user; null follows the latest month. */
    private val selected = MutableStateFlow<YearMonth?>(null)

    private val range: Flow<Range?> = combine(transactions.observeMonthsWithData(), selected) { months, chosen ->
        val first = months.firstOrNull() ?: return@combine null
        val last = months.last()
        Range(first, last, (chosen ?: last).coerceIn(first, last))
    }.distinctUntilChanged()

    private val loaded: Flow<Loaded> = range.flatMapLatest { r ->
        if (r == null) return@flatMapLatest flowOf(Loaded(null, emptyMap()))
        val window = listOf(r.month.minusMonths(1), r.month, r.month.plusMonths(1)).filter { it in r.first..r.last }
        combine(
            window.map { m ->
                combine(analysis.observe(m), recentOf(m)) { result, recent ->
                    m to result.map { pageOf(it).copy(recent = recent) }
                }.flowOn(computeDispatcher)
            },
        ) { results ->
            Loaded(
                range = r,
                pages = results.mapNotNull { (m, page) -> page.getOrNull()?.let { m to it } }.toMap(),
                failed = results.filter { it.second.isFailure }.map { it.first }.toSet(),
            )
        }
    }

    /** The last [RECENT_COUNT] movements of [month], newest first, whatever their account. */
    private fun recentOf(month: YearMonth): Flow<List<TransactionWithCategory>> =
        transactions.observeMonth(month).map { it.take(RECENT_COUNT) }.distinctUntilChanged()

    /**
     * Where the statements imported reach: the latest end date among them (so importing an older
     * statement later does not move it back); without any range, the day of the latest import.
     */
    private val lastImportDate: Flow<LocalDate?> = imports.observeAll()
        .map { all ->
            all.mapNotNull { it.toDate }.maxOrNull()
                ?: all.maxByOrNull { it.importedAt }?.let { Instant.ofEpochMilli(it.importedAt).atZone(clock.zone).toLocalDate() }
        }
        .distinctUntilChanged()

    private val others: Flow<Others> = combine(
        transactions.observeLatest(Account.CHECKING),
        // The card's latest movement, only while the card's balance is valid.
        combine(transactions.observeLatest(Account.MEAL_CARD), transactions.observeCardBalanceValid()) { latest, valid ->
            latest?.takeIf { valid }
        },
        transactions.observeUncategorizedCount(),
        // Archived categories too: their movements still show under their name.
        categories.observeAll(includeArchived = true).map { all -> all.associateBy { it.id } },
        daysOf(clock),
        ::Others,
    )

    val state: StateFlow<HomeUiState> = combine(loaded, others, lastImportDate) { l, o, lastImport ->
        val card = o.latestCard
        HomeUiState(
            hasData = l.range != null,
            month = l.range?.month,
            firstMonth = l.range?.first,
            lastMonth = l.range?.last,
            balanceCents = o.latest?.balanceAfterCents,
            balanceDate = o.latest?.bookingDate,
            summary = l.range?.let { l.pages[it.month]?.summary },
            categories = o.categories,
            uncategorizedCount = o.uncategorized,
            pages = l.pages,
            failedMonths = l.failed,
            loaded = true,
            today = o.today,
            cardBalanceCents = card?.balanceAfterCents,
            cardBalanceDate = card?.bookingDate,
            lastImportDate = lastImport,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Initial)

    /** Shows [m]. Choosing the latest month goes back to following it, e.g. into a new import. */
    fun showMonth(m: YearMonth) {
        selected.value = m.takeIf { it != state.value.lastMonth }
    }

    /** Follows the latest month with data again, e.g. into a new import. */
    fun followLatest() {
        selected.value = null
    }

    /** Dismisses the tip with [key]: it does not come back for its month. */
    fun dismissTip(key: String) {
        viewModelScope.launch { tips.dismiss(key) }
    }
}
