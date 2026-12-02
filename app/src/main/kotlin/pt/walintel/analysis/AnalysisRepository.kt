package pt.walintel.analysis

import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.shareIn
import pt.walintel.core.analysis.MonthTotal
import pt.walintel.core.analysis.Movement
import pt.walintel.core.analysis.RecurringState
import pt.walintel.core.analysis.bettingBalance
import pt.walintel.core.analysis.categoryAverages
import pt.walintel.core.analysis.categoryHistory
import pt.walintel.core.analysis.dailyCumulativeSpend
import pt.walintel.core.analysis.dailySpend
import pt.walintel.core.analysis.detectRecurring
import pt.walintel.core.analysis.endOfDayBalances
import pt.walintel.core.analysis.isComparable
import pt.walintel.core.analysis.monthRecap
import pt.walintel.core.analysis.monthlyHistory
import pt.walintel.core.analysis.pace
import pt.walintel.core.analysis.smallSpends
import pt.walintel.core.analysis.topMerchants
import pt.walintel.core.analysis.weekdayPattern
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.summary.SummaryItem
import pt.walintel.core.summary.summarizeMonth
import pt.walintel.core.tips.TipInput
import pt.walintel.core.tips.TipThresholds
import pt.walintel.core.tips.computeTips
import pt.walintel.data.BudgetRepository
import pt.walintel.data.CategoryRepository
import pt.walintel.data.RecurringRepository
import pt.walintel.data.RefundRepository
import pt.walintel.data.SettingsRepository
import pt.walintel.data.TipRepository
import pt.walintel.data.TransactionRepository
import pt.walintel.data.db.CategoryEntity
import pt.walintel.data.db.TransactionEntity
import pt.walintel.di.ApplicationScope
import pt.walintel.di.DefaultDispatcher
import java.time.YearMonth
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

private const val HISTORY_MONTHS = 6

/** Everything [computeAnalysis] reads, as stored. */
internal data class AnalysisInputs(
    val transactions: List<TransactionEntity>,
    val categories: List<CategoryEntity>,
    /** Category id → monthly limit in cents. */
    val budgets: Map<Long, Long>,
    /** Credit id → expense id. */
    val links: Map<Long, Long>,
    val recurringStates: Map<String, RecurringState>,
    val dismissed: Set<String>,
    val thresholds: TipThresholds,
)

/** How long the shared inputs and analyses outlive their last collector (e.g. a tab switch). */
private const val SHARE_TIMEOUT_MILLIS = 5_000L

private const val FIRST_RETRY_MILLIS = 1_000L
private const val MAX_RETRY_MILLIS = 30_000L

/** Waits 1 s before the first new try, then twice as long each time, up to 30 s. */
internal fun retryBackoff(attempt: Long): Long =
    (FIRST_RETRY_MILLIS shl attempt.coerceAtMost(5).toInt()).coerceAtMost(MAX_RETRY_MILLIS)

/**
 * The analysis of each month, from the whole history. Everything is computed off the main thread
 * (on the [DefaultDispatcher]) and only emitted when the result changes.
 *
 * The stored inputs are read once for every collector (Início's months and Análise share one set
 * of queries), and each month's analysis is computed once however many screens show it. Both stay
 * alive in [scope] for a few seconds after the last collector leaves, so switching tabs does not
 * read everything again; after that they stop and forget their last value.
 *
 * Nothing here ends the shared flows. A failed read is reported ([onError]) and handed on as a
 * failure, and the read is tried again after [retryDelayMillis]; a month whose computation fails
 * gets a failure for those inputs and is computed again with the next ones. The screens show the
 * failure instead of staying blank.
 */
@Singleton
class AnalysisRepository internal constructor(
    /** Every stored input, read anew whenever one changes. */
    source: Flow<AnalysisInputs>,
    private val latestMonth: Flow<YearMonth?>,
    private val scope: CoroutineScope,
    private val computeDispatcher: CoroutineDispatcher,
    private val onError: (Throwable) -> Unit = { Log.e("WalIntel", "Analysis failed", it) },
    private val retryDelayMillis: (attempt: Long) -> Long = ::retryBackoff,
) {
    @Inject
    constructor(
        transactions: TransactionRepository,
        categories: CategoryRepository,
        budgets: BudgetRepository,
        refunds: RefundRepository,
        recurring: RecurringRepository,
        tips: TipRepository,
        settings: SettingsRepository,
        @ApplicationScope scope: CoroutineScope,
        @DefaultDispatcher computeDispatcher: CoroutineDispatcher,
    ) : this(
        source = combine(
            transactions.observeAll(),
            // Archived categories too: old movements still need their type and betting flag.
            categories.observeAll(includeArchived = true),
            budgets.observeAll(),
            refunds.observeAll(),
            recurring.observeStates(),
            tips.observeDismissed(),
            settings.tipThresholds,
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            AnalysisInputs(
                transactions = values[0] as List<TransactionEntity>,
                categories = values[1] as List<CategoryEntity>,
                budgets = values[2] as Map<Long, Long>,
                links = values[3] as Map<Long, Long>,
                recurringStates = values[4] as Map<String, RecurringState>,
                dismissed = values[5] as Set<String>,
                thresholds = values[6] as TipThresholds,
            )
        },
        latestMonth = transactions.observeLatest().map { latest -> latest?.bookingDate?.let(YearMonth::from) },
        scope = scope,
        computeDispatcher = computeDispatcher,
    )

    private val sharing = SharingStarted.WhileSubscribed(SHARE_TIMEOUT_MILLIS, replayExpirationMillis = 0)

    private val inputs: SharedFlow<Result<AnalysisInputs>> = source
        .distinctUntilChanged()
        .map { Result.success(it) }
        .retryWhen { error, attempt ->
            onError(error)
            emit(Result.failure(error))
            delay(retryDelayMillis(attempt))
            true
        }
        .shareIn(scope, sharing, replay = 1)

    /** One shared analysis per month asked for; a stopped one holds nothing but the flow itself. */
    private val months = ConcurrentHashMap<YearMonth, SharedFlow<Result<MonthAnalysis>>>()

    /**
     * The analysis of [month]; a new value whenever any stored input changes the result. A failure
     * (reading the inputs or computing) comes as a failed [Result], and the flow carries on.
     */
    fun observe(month: YearMonth): Flow<Result<MonthAnalysis>> = months.getOrPut(month) {
        inputs
            // While one month is being computed, only the newest inputs wait for the next round.
            .conflate()
            .map { result ->
                result.mapCatching { computeAnalysis(month, it) }.onFailure { if (result.isSuccess) onError(it) }
            }
            .flowOn(computeDispatcher)
            .distinctUntilChanged()
            .shareIn(scope, sharing, replay = 1)
    }

    /**
     * The [HISTORY_MONTHS] months of category [categoryId] ending at [endMonth] (see
     * [categoryHistory]), from the same shared inputs; failures come as a failed [Result], like
     * [observe]. Not shared: only the category's detail asks for it.
     */
    fun observeCategoryHistory(categoryId: Long, endMonth: YearMonth): Flow<Result<List<MonthTotal>>> = inputs
        .conflate()
        .map { result ->
            result.mapCatching { inputs ->
                val categories = inputs.categories.associateBy { it.id }
                categoryHistory(inputs.transactions.map { it.toMovement(categories) }, categoryId, endMonth, HISTORY_MONTHS)
            }.onFailure { if (result.isSuccess) onError(it) }
        }
        .flowOn(computeDispatcher)
        .distinctUntilChanged()

    /** Month of the latest movement; null without movements. */
    fun observeLatestMonth(): Flow<YearMonth?> = latestMonth.distinctUntilChanged()
}

/**
 * The movement as the analysis functions see it; a category that no longer exists counts as none.
 */
internal fun TransactionEntity.toMovement(categories: Map<Long, CategoryEntity>): Movement {
    val category = categoryId?.let(categories::get)
    return Movement(
        id = id,
        date = bookingDate,
        orderInDay = orderInDay,
        amountCents = amountCents,
        balanceAfterCents = balanceAfterCents,
        categoryId = category?.id,
        categoryType = category?.type,
        isBetting = category?.isBetting == true,
        kind = kind,
        merchant = merchant,
        counterparty = counterparty,
    )
}

internal fun computeAnalysis(month: YearMonth, inputs: AnalysisInputs): MonthAnalysis {
    val categories = inputs.categories.associateBy { it.id }
    val ms = inputs.transactions.map { it.toMovement(categories) }
    val inMonth = ms.filter { YearMonth.from(it.date) == month }
    val lastDay = inMonth.maxOfOrNull { it.date }
    val latest = ms.maxOfOrNull { it.date }

    val summary = summarizeMonth(inMonth.map { SummaryItem(it.amountCents, it.categoryId, it.categoryType) })
    val spentByCategory = summary.expenses.mapNotNull { t -> t.categoryId?.let { it to t.totalCents } }.toMap()

    // Budgets limit spending: one stored for a category that is not an expense is left out.
    val budgets = inputs.budgets.filterKeys { categories[it]?.type == CategoryType.EXPENSE }

    val previous = month.minusMonths(1)
    val previousComparable = isComparable(ms, previous)

    val historyStart = month.minusMonths(HISTORY_MONTHS - 1L).atDay(1)
    val balancesEnd = lastDay ?: latest?.let { minOf(it, month.atEndOfMonth()) }
    val balances = if (balancesEnd == null || balancesEnd < historyStart) {
        emptyList()
    } else {
        endOfDayBalances(ms, historyStart, balancesEnd)
    }

    val credits = inMonth.filter { it.amountCents > 0 }
    val refunds = RefundsSummary(
        receivedCents = credits.filter { it.id in inputs.links }.sumOf { it.amountCents },
        toLinkCount = credits.count {
            it.kind == TransactionKind.TRANSFER_IN && it.categoryId == null && it.id !in inputs.links
        },
    )

    return MonthAnalysis(
        month = month,
        lastDay = lastDay,
        summary = summary,
        pace = pace(ms, month),
        dailyCumulative = dailyCumulativeSpend(ms, month),
        previousDailyCumulative = if (previousComparable) dailyCumulativeSpend(ms, previous) else null,
        previousComparable = previousComparable,
        averages = categoryAverages(ms, month),
        history = monthlyHistory(ms, month, HISTORY_MONTHS),
        balances = balances,
        merchants = topMerchants(ms, month),
        small = smallSpends(ms, month, inputs.thresholds.smallSpendCents),
        smallLimitCents = inputs.thresholds.smallSpendCents,
        weekday = lastDay?.let { weekdayPattern(ms, it, inputs.thresholds.weekdayFactor) },
        dailySpend = dailySpend(ms, month),
        recurring = detectRecurring(ms, month).map { it to (inputs.recurringStates[it.key] ?: RecurringState.CANDIDATE) },
        refunds = refunds,
        betting = if (inMonth.any { it.isBetting }) bettingBalance(ms, month) else null,
        bettingAllTime = if (ms.any { it.isBetting }) bettingBalance(ms, null) else null,
        budgets = budgets.map { (id, limit) ->
            BudgetProgress(id, spentByCategory[id] ?: 0L, limit)
        }.sortedWith(compareBy({ categories.getValue(it.categoryId).sortOrder }, { it.categoryId })),
        tips = computeTips(
            TipInput(
                month = month,
                movements = ms,
                budgets = budgets,
                recurringStates = inputs.recurringStates,
                thresholds = inputs.thresholds,
                dismissed = inputs.dismissed,
            ),
        ),
        recap = monthRecap(ms, month, latest),
        categories = categories,
    )
}
