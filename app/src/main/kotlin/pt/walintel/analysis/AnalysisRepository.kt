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
import pt.walintel.core.analysis.MerchantTotal
import pt.walintel.core.analysis.MonthTotal
import pt.walintel.core.analysis.Movement
import pt.walintel.core.analysis.PersonBalance
import pt.walintel.core.analysis.PersonItem
import pt.walintel.core.analysis.RecurringState
import pt.walintel.core.analysis.bettingBalance
import pt.walintel.core.analysis.categoryAverages
import pt.walintel.core.analysis.categoryDailyCumulative
import pt.walintel.core.analysis.categoryHistory
import pt.walintel.core.analysis.dailyCumulativeSpend
import pt.walintel.core.analysis.dailySpend
import pt.walintel.core.analysis.detectRecurring
import pt.walintel.core.analysis.endOfDayBalances
import pt.walintel.core.analysis.isComparable
import pt.walintel.core.analysis.lastCoveredDate
import pt.walintel.core.analysis.monthRecap
import pt.walintel.core.analysis.monthlyHistory
import pt.walintel.core.analysis.ownAmountCents
import pt.walintel.core.analysis.pace
import pt.walintel.core.analysis.personBalances
import pt.walintel.core.analysis.smallSpends
import pt.walintel.core.analysis.topMerchants
import pt.walintel.core.analysis.topMerchantsIn
import pt.walintel.core.analysis.weekdayPattern
import pt.walintel.core.importing.runningBalances
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.statement.Account
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.summary.SummaryItem
import pt.walintel.core.summary.summarizeMonth
import pt.walintel.core.tips.TipInput
import pt.walintel.core.tips.TipThresholds
import pt.walintel.core.tips.computeTips
import pt.walintel.data.BudgetRepository
import pt.walintel.data.CategoryRepository
import pt.walintel.data.PersonRepository
import pt.walintel.data.RecurringRepository
import pt.walintel.data.RefundRepository
import pt.walintel.data.SettingsRepository
import pt.walintel.data.TipRepository
import pt.walintel.data.TransactionRepository
import pt.walintel.data.db.CategoryEntity
import pt.walintel.data.db.PersonEntity
import pt.walintel.data.db.TransactionEntity
import pt.walintel.di.ApplicationScope
import pt.walintel.di.DefaultDispatcher
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** How many merchants «Onde mais gastas» lists. */
private const val CATEGORY_MERCHANTS = 3

/**
 * What one category's pace needs of a month: [lastDay] the date of the month's last movement
 * (any account; null without), [daily] and [previousDaily] the category's cumulative spend per
 * day (null for the previous month when it is not comparable or the category spent nothing in
 * it), [merchants] its top ones.
 */
data class CategoryPace(
    val lastDay: LocalDate?,
    val daily: List<Long>,
    val previousDaily: List<Long>?,
    val merchants: List<MerchantTotal>,
)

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
    /** Everyone the user settles up with, also those without movements. */
    val people: List<PersonEntity> = emptyList(),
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
        people: PersonRepository,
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
            people.observeAll(),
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
                people = values[7] as List<PersonEntity>,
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
                categoryHistory(inputs.transactions.toMovements(categories), categoryId, endMonth, HISTORY_MONTHS)
            }.onFailure { if (result.isSuccess) onError(it) }
        }
        .flowOn(computeDispatcher)
        .distinctUntilChanged()

    /**
     * The pace of category [categoryId] in [month] (see [CategoryPace]), from the same shared
     * inputs; failures come as a failed [Result], like [observe]. Not shared: only the category's
     * detail asks for it.
     */
    fun observeCategoryPace(categoryId: Long, month: YearMonth): Flow<Result<CategoryPace>> = inputs
        .conflate()
        .map { result ->
            result.mapCatching { inputs ->
                val categories = inputs.categories.associateBy { it.id }
                val ms = inputs.transactions.toMovements(categories)
                val all = inputs.transactions.map { it.toMovement(categories) }
                val previous = month.minusMonths(1)
                val previousDaily = categoryDailyCumulative(ms, categoryId, previous)
                CategoryPace(
                    lastDay = all.filter { YearMonth.from(it.date) == month }.maxOfOrNull { it.date },
                    daily = categoryDailyCumulative(ms, categoryId, month),
                    // Only against a whole previous month in which the category spent something.
                    previousDaily = previousDaily.takeIf { isComparable(all, previous) && it.any { v -> v != 0L } },
                    merchants = topMerchantsIn(ms, categoryId, month, CATEGORY_MERCHANTS),
                )
            }.onFailure { if (result.isSuccess) onError(it) }
        }
        .flowOn(computeDispatcher)
        .distinctUntilChanged()

    /** What the wishlist's saving tip needs (see [SavingContext]); null without movements. Failures come as a failed [Result]. */
    fun observeSavingContext(): Flow<Result<SavingContext?>> = inputs
        .conflate()
        .map { result ->
            result.mapCatching { inputs ->
                val categories = inputs.categories.associateBy { it.id }
                savingContext(
                    inputs.transactions.toMovements(categories),
                    inputs.transactions.map { it.toMovement(categories) },
                    categories,
                )
            }.onFailure { if (result.isSuccess) onError(it) }
        }
        .flowOn(computeDispatcher)
        .distinctUntilChanged()

    /** Month of the latest movement; null without movements. */
    fun observeLatestMonth(): Flow<YearMonth?> = latestMonth.distinctUntilChanged()
}

/**
 * The movement as the analysis functions see it: its own share ([ownAmountCents]) as the amount,
 * the bank's in [Movement.fullAmountCents]. A category that no longer exists counts as none.
 */
internal fun TransactionEntity.toMovement(categories: Map<Long, CategoryEntity>): Movement {
    val category = categoryId?.let(categories::get)
    return Movement(
        id = id,
        date = bookingDate,
        orderInDay = orderInDay,
        amountCents = ownAmountCents(amountCents, personId, personShareCents),
        balanceAfterCents = balanceAfterCents,
        categoryId = category?.id,
        categoryType = category?.type,
        isBetting = category?.isBetting == true,
        kind = kind,
        merchant = merchant,
        counterparty = counterparty,
        account = account,
        fullAmountCents = amountCents,
    )
}

/**
 * What the analysis sees of a movement: none of it when it is wholly someone else's (a purchase
 * all theirs, or their payment). Only the balances see those.
 */
private fun Movement.isAnalysed(personId: Long?) = personId == null || amountCents != 0L

/** [toMovement] for each of these, leaving out those wholly someone else's (see [isAnalysed]). */
internal fun List<TransactionEntity>.toMovements(categories: Map<Long, CategoryEntity>): List<Movement> =
    mapNotNull { tx -> tx.toMovement(categories).takeIf { it.isAnalysed(tx.personId) } }

/**
 * Per account with movements, its end-of-day balances over the [HISTORY_MONTHS] months ending at
 * [month], up to the account's last movement in [month] (or its latest before the month's end,
 * when the month has none).
 */
private fun accountBalances(all: List<Movement>, month: YearMonth): Map<Account, List<Pair<LocalDate, Long>>> {
    val historyStart = month.minusMonths(HISTORY_MONTHS - 1L).atDay(1)
    return all.groupBy { it.account }.mapValues { (_, ms) ->
        val lastInMonth = ms.filter { YearMonth.from(it.date) == month }.maxOfOrNull { it.date }
        val end = lastInMonth ?: minOf(ms.maxOf { it.date }, month.atEndOfMonth())
        if (end < historyStart) emptyList() else endOfDayBalances(ms, historyStart, end)
    }
}

/** Whether the card's running sum from 0, oldest first, never goes negative (see [runningBalances]). */
private fun cardBalanceValid(all: List<Movement>): Boolean = runningBalances(
    all.filter { it.account == Account.MEAL_CARD }
        .sortedWith(compareBy({ it.date }, { it.orderInDay }, { it.id }))
        .map { it.fullAmountCents },
) != null

/** Everyone's balance; a person without movements is even. Same order as [personBalances]. */
private fun peopleBalances(transactions: List<TransactionEntity>, people: List<PersonEntity>): List<PersonBalance> {
    val withMovements = personBalances(
        transactions.mapNotNull { tx -> tx.personId?.let { PersonItem(it, tx.amountCents, tx.personShareCents) } },
    )
    val seen = withMovements.mapTo(HashSet()) { it.personId }
    return (withMovements + people.filter { it.id !in seen }.map { PersonBalance(it.id, 0, 0) })
        .sortedWith(compareByDescending<PersonBalance> { it.balanceCents }.thenBy { it.personId })
}

internal fun computeAnalysis(month: YearMonth, inputs: AnalysisInputs): MonthAnalysis {
    val categories = inputs.categories.associateBy { it.id }
    // Every movement: the balances, and the coverage (whether a month has data is not about whose
    // spending it is). The spending only sees the user's own share ([ms]).
    val all = inputs.transactions.map { it.toMovement(categories) }
    val ms = inputs.transactions.toMovements(categories)
    val inMonth = ms.filter { YearMonth.from(it.date) == month }
    // Any movement makes the month one with data (Início shows it), the card's too.
    val lastDay = all.filter { YearMonth.from(it.date) == month }.maxOfOrNull { it.date }
    // How far the history is up to date is the checking account's (see [lastCoveredDate]), like
    // the pace and the tips: a later card import does not close a month.
    val latest = lastCoveredDate(all)

    val summary = summarizeMonth(inMonth.map { SummaryItem(it.amountCents, it.categoryId, it.categoryType) })
    val spentByCategory = summary.expenses.mapNotNull { t -> t.categoryId?.let { it to t.totalCents } }.toMap()

    // Budgets limit spending: one stored for a category that is not an expense is left out.
    val budgets = inputs.budgets.filterKeys { categories[it]?.type == CategoryType.EXPENSE }

    val previous = month.minusMonths(1)
    val previousComparable = isComparable(all, previous)

    // A person's payment is not in [ms], so it is never waiting for a link.
    val credits = inMonth.filter { it.amountCents > 0 }
    val refunds = RefundsSummary(
        receivedCents = credits.filter { it.id in inputs.links }.sumOf { it.amountCents },
        toLinkCount = credits.count {
            it.kind != TransactionKind.SALARY && it.kind != TransactionKind.MEAL_CARD_LOAD &&
                it.categoryId == null && it.id !in inputs.links
        },
    )

    return MonthAnalysis(
        month = month,
        lastDay = lastDay,
        summary = summary,
        pace = pace(ms, month, all),
        dailyCumulative = dailyCumulativeSpend(ms, month),
        previousDailyCumulative = if (previousComparable) dailyCumulativeSpend(ms, previous) else null,
        previousComparable = previousComparable,
        averages = categoryAverages(ms, month, all),
        history = monthlyHistory(ms, month, HISTORY_MONTHS),
        balances = accountBalances(all, month),
        cardBalanceValid = cardBalanceValid(all),
        merchants = topMerchants(ms, month),
        small = smallSpends(ms, month, inputs.thresholds.smallSpendCents, all),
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
                coverage = all,
            ),
        ),
        recap = monthRecap(ms, month, latest, all),
        categories = categories,
        people = peopleBalances(inputs.transactions, inputs.people),
        personNames = inputs.people.associate { it.id to it.name },
    )
}
