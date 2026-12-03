package pt.walintel.analysis

import pt.walintel.core.analysis.BettingBalance
import pt.walintel.core.analysis.MerchantTotal
import pt.walintel.core.analysis.MonthFlow
import pt.walintel.core.analysis.Pace
import pt.walintel.core.analysis.PersonBalance
import pt.walintel.core.analysis.Recap
import pt.walintel.core.analysis.Recurring
import pt.walintel.core.analysis.RecurringState
import pt.walintel.core.analysis.SmallSpends
import pt.walintel.core.analysis.WeekdayPattern
import pt.walintel.core.statement.Account
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.summary.MonthSummary
import pt.walintel.core.tips.Tip
import pt.walintel.data.Direction
import pt.walintel.data.TransactionFilter
import pt.walintel.data.db.CategoryEntity
import java.time.LocalDate
import java.time.YearMonth

/** Money received from people in a month, and the credits still waiting for a link. */
data class RefundsSummary(
    /** Sum of the linked credits dated in the month. */
    val receivedCents: Long,
    /**
     * Credits of the month waiting for a link: uncategorized, unlinked, nobody's payment and not a
     * salary or a load of the meal card.
     */
    val toLinkCount: Int,
)

/** The movements list of [month]'s «por ligar»: the same credits [RefundsSummary.toLinkCount] counts. */
fun toLinkFilter(month: YearMonth) = TransactionFilter(
    uncategorizedOnly = true,
    month = month,
    direction = Direction.IN,
    excludeKinds = setOf(TransactionKind.SALARY, TransactionKind.MEAL_CARD_LOAD),
    unlinkedOnly = true,
    noPerson = true,
)

/** A category's monthly limit and what the month spent in it (same meaning as the summary). */
data class BudgetProgress(val categoryId: Long, val spentCents: Long, val limitCents: Long)

/** Everything the statistics screens show for one month, computed from the whole history. */
data class MonthAnalysis(
    val month: YearMonth,
    /** Date of the last movement in [month]; null when the month has none. */
    val lastDay: LocalDate?,
    val summary: MonthSummary,
    val pace: Pace?,
    /** Cumulative spend per day of [month] (index 0 is day 1). */
    val dailyCumulative: List<Long>,
    /** The same for the previous month; null when it has no movements or is not comparable. */
    val previousDailyCumulative: List<Long>?,
    /**
     * Whether the previous month holds a whole month of data (see
     * [pt.walintel.core.analysis.isComparable]); false when it has no movements or is cut short.
     */
    val previousComparable: Boolean,
    /** Expense category id → average of up to 3 earlier comparable months. */
    val averages: Map<Long, Long>,
    /** The 6 months ending at [month], oldest first. */
    val history: List<MonthFlow>,
    /**
     * Per account with movements, its end-of-day balances over the 6 months ending at [month], up
     * to the account's last movement in it. Never a sum of both accounts.
     */
    val balances: Map<Account, List<Pair<LocalDate, Long>>>,
    /**
     * Whether the stored meal card movements start at the card's start, so their running sum (the
     * card's balance) never goes negative; true without card movements.
     */
    val cardBalanceValid: Boolean,
    val merchants: List<MerchantTotal>,
    val small: SmallSpends,
    /** The largest purchase [small] counts (the tip thresholds' setting). */
    val smallLimitCents: Long,
    val weekday: WeekdayPattern?,
    val dailySpend: Map<LocalDate, Long>,
    /** Fixed costs detected as of [month] with their state (ignored ones included). */
    val recurring: List<Pair<Recurring, RecurringState>>,
    val refunds: RefundsSummary,
    /** Null when no betting category has movements in [month]. */
    val betting: BettingBalance?,
    /** Null when no betting category has ever had movements. */
    val bettingAllTime: BettingBalance?,
    val budgets: List<BudgetProgress>,
    /** Empty unless [month] is the month of the latest movement. */
    val tips: List<Tip>,
    /** The month recap (dica G): the numbers the notification and its screen show. */
    val recap: Recap,
    /** Every category, archived included, by id. */
    val categories: Map<Long, CategoryEntity>,
    /** Everyone's balance over the whole history (see [pt.walintel.core.analysis.personBalances]). */
    val people: List<PersonBalance>,
    /** The name of everyone in [people], by id. */
    val personNames: Map<Long, String> = emptyMap(),
)
