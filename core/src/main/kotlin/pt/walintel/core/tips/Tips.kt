package pt.walintel.core.tips

import pt.walintel.core.analysis.Movement
import pt.walintel.core.analysis.RecurringState
import pt.walintel.core.analysis.bettingBalance
import pt.walintel.core.analysis.categoryAverages
import pt.walintel.core.analysis.detectRecurring
import pt.walintel.core.analysis.inMonth
import pt.walintel.core.analysis.isComparable
import pt.walintel.core.analysis.lastCoveredDate
import pt.walintel.core.analysis.smallSpends
import pt.walintel.core.analysis.toItem
import pt.walintel.core.analysis.weekdayPattern
import pt.walintel.core.summary.summarizeMonth
import java.time.DayOfWeek
import java.time.YearMonth

data class TipThresholds(
    val smallSpendCents: Long = 500,
    val paceMinAverageCents: Long = 2000,
    val weekdayFactor: Double = 1.8,
)

enum class PaceBasis { PREVIOUS_MONTH, AVERAGE }

/** [AT_LIMIT] is exactly the limit; [OVER_100] is above it. */
enum class BudgetLevel { WARN_80, AT_LIMIT, OVER_100 }

/** A tip. [key] is stable between calculations and identifies the tip for dismissal. */
sealed interface Tip {
    val key: String
    val priority: Int

    data class BudgetWarning(
        val categoryId: Long,
        val spentCents: Long,
        val limitCents: Long,
        val level: BudgetLevel,
        val month: YearMonth,
    ) : Tip {
        override val key: String
            get() = "budget:$categoryId:$month:" + when (level) {
                BudgetLevel.WARN_80 -> "80"
                BudgetLevel.AT_LIMIT -> "limit"
                BudgetLevel.OVER_100 -> "100"
            }
        override val priority: Int get() = if (level == BudgetLevel.WARN_80) 70 else 100
    }

    data class Pace(
        val categoryId: Long,
        val spentCents: Long,
        val compareCents: Long,
        val basis: PaceBasis,
        val daysLeft: Int,
        val month: YearMonth,
    ) : Tip {
        override val key: String get() = "pace:$categoryId:$month"
        override val priority: Int get() = 90
    }

    data class RecurringRise(
        val recurringKey: String,
        val previousCents: Long,
        val lastCents: Long,
        val percent: Int,
        val month: YearMonth,
    ) : Tip {
        override val key: String get() = "rise:$recurringKey:$month"
        override val priority: Int get() = 60
    }

    data class Weekday(val day: DayOfWeek, val ratio: Double, val month: YearMonth) : Tip {
        override val key: String get() = "weekday:${day.name}:$month"
        override val priority: Int get() = 50
    }

    data class SmallSpendsTip(val totalCents: Long, val annualProjectionCents: Long, val month: YearMonth) : Tip {
        override val key: String get() = "small:$month"
        override val priority: Int get() = 40
    }

    data class Betting(val monthNetCents: Long, val allTimeNetCents: Long, val month: YearMonth) : Tip {
        override val key: String get() = "betting:$month"
        override val priority: Int get() = 30
    }

    data class RecurringSummary(val count: Int, val annualCents: Long) : Tip {
        override val key: String get() = "recurring:$count"
        override val priority: Int get() = 20
    }
}

data class TipInput(
    val month: YearMonth,
    val movements: List<Movement>,
    val budgets: Map<Long, Long>,
    val recurringStates: Map<String, RecurringState>,
    val thresholds: TipThresholds,
    val dismissed: Set<String>,
    /** Every movement, for the dates and comparability (see [isComparable]); [movements] by default. */
    val coverage: List<Movement> = movements,
)

private const val SMALL_SPENDS_MIN_COUNT = 5
private const val WARN_PERCENT = 80

/**
 * How close [spentCents] is to a monthly [limitCents]: [BudgetLevel.WARN_80] from 80% (whole
 * percent, rounded down), [BudgetLevel.AT_LIMIT] at exactly the limit and [BudgetLevel.OVER_100]
 * above it; null below 80% or without a limit.
 */
fun budgetLevel(spentCents: Long, limitCents: Long): BudgetLevel? {
    val percent = budgetPercent(spentCents, limitCents) ?: return null
    return when {
        spentCents > limitCents -> BudgetLevel.OVER_100
        spentCents == limitCents -> BudgetLevel.AT_LIMIT
        percent >= WARN_PERCENT -> BudgetLevel.WARN_80
        else -> null
    }
}

/**
 * The whole percent of [limitCents] that [spentCents] is, rounded down; null without a positive
 * limit.
 */
fun budgetPercent(spentCents: Long, limitCents: Long): Int? =
    if (limitCents <= 0) null else (spentCents * 100 / limitCents).toInt()

/** A budget at [percent] of its limit (see [budgetPercent]). */
data class BudgetAlert(val categoryId: Long, val percent: Int)

/**
 * The [budgets] (category id → monthly limit in cents) that [month] has spent 80% or more of
 * (the level of [budgetLevel]), highest first; ties by category id.
 */
fun budgetAlerts(ms: List<Movement>, budgets: Map<Long, Long>, month: YearMonth): List<BudgetAlert> {
    if (budgets.isEmpty()) return emptyList()
    val spent = categoryTotals(ms, month)
    return budgets.mapNotNull { (id, limit) ->
        val total = spent[id] ?: 0L
        budgetPercent(total, limit)?.takeIf { budgetLevel(total, limit) != null }?.let { BudgetAlert(id, it) }
    }.sortedWith(compareByDescending<BudgetAlert> { it.percent }.thenBy { it.categoryId })
}

/**
 * Expense totals per category with the same meaning as the month summary; uncategorized left out.
 */
private fun categoryTotals(ms: List<Movement>, month: YearMonth): Map<Long, Long> =
    summarizeMonth(ms.inMonth(month).map { it.toItem() }).expenses
        .filter { it.categoryId != null }
        .associate { it.categoryId!! to it.totalCents }

/**
 * Tips for [TipInput.month], only when it is the month of the last covered day (see
 * [lastCoveredDate]: a later card import does not move them); empty otherwise.
 * Sorted by priority (highest first) then key; dismissed keys and ignored fixed costs are left out.
 */
fun computeTips(input: TipInput): List<Tip> {
    val ms = input.movements
    val coverage = input.coverage
    val last = lastCoveredDate(coverage) ?: return emptyList()
    val month = input.month
    if (YearMonth.from(last) != month) return emptyList()
    val tips = ArrayList<Tip>()
    val totals = categoryTotals(ms, month)

    // Pace
    val previousMonth = month.minusMonths(1)
    val previousTotals = if (isComparable(coverage, previousMonth)) categoryTotals(ms, previousMonth) else emptyMap()
    val daysLeft = month.lengthOfMonth() - last.dayOfMonth
    for ((cat, average) in categoryAverages(ms, month, coverage)) {
        if (average < input.thresholds.paceMinAverageCents) continue
        val spent = totals[cat] ?: 0L
        val previous = previousTotals[cat] ?: 0L
        val pace = when {
            previous > 0 && spent > previous -> Tip.Pace(cat, spent, previous, PaceBasis.PREVIOUS_MONTH, daysLeft, month)
            spent > average -> Tip.Pace(cat, spent, average, PaceBasis.AVERAGE, daysLeft, month)
            else -> null
        }
        if (pace != null) tips += pace
    }

    // Budgets
    for ((cat, limit) in input.budgets) {
        val spent = totals[cat] ?: 0L
        val level = budgetLevel(spent, limit) ?: continue
        tips += Tip.BudgetWarning(cat, spent, limit, level, month)
    }

    // Fixed costs
    val active = detectRecurring(ms, month)
        .filter { (input.recurringStates[it.key] ?: RecurringState.CANDIDATE) != RecurringState.IGNORED }
    for (r in active) {
        val previous = r.previousCents
        val percent = r.risePercent
        if (previous != null && percent != null && r.lastMonth == month) {
            tips += Tip.RecurringRise(r.key, previous, r.lastCents, percent, r.lastMonth)
        }
    }
    val confirmed = active.filter { input.recurringStates[it.key] == RecurringState.CONFIRMED }
    if (confirmed.isNotEmpty()) {
        tips += Tip.RecurringSummary(confirmed.size, confirmed.sumOf { it.annualCents })
    }

    // Small spends
    val small = smallSpends(ms, month, input.thresholds.smallSpendCents, coverage)
    val projection = small.annualProjectionCents
    if (small.count >= SMALL_SPENDS_MIN_COUNT && projection != null) {
        tips += Tip.SmallSpendsTip(small.totalCents, projection, month)
    }

    // Expensive weekday
    val pattern = weekdayPattern(ms, last, input.thresholds.weekdayFactor)
    val peak = pattern?.peak
    val ratio = pattern?.ratio
    if (peak != null && ratio != null) tips += Tip.Weekday(peak, ratio, month)

    // Betting
    if (ms.any { it.isBetting && YearMonth.from(it.date) == month }) {
        tips += Tip.Betting(bettingBalance(ms, month).netCents, bettingBalance(ms, null).netCents, month)
    }

    return tips.filter { it.key !in input.dismissed }
        .sortedWith(compareByDescending<Tip> { it.priority }.thenBy { it.key })
}
