package pt.walintel.core.analysis

import pt.walintel.core.statement.TransactionKind
import java.time.YearMonth
import kotlin.math.abs

enum class RecurringState { CANDIDATE, CONFIRMED, IGNORED }

data class Recurring(
    val key: String,
    val monthlyCents: Long,
    val annualCents: Long,
    val lastCents: Long,
    val previousCents: Long?,
    val risePercent: Int?,
    val months: Int,
    val lastMonth: YearMonth,
)

private const val WINDOW_MONTHS = 6L
private const val TOLERANCE_PERCENT = 15
private const val MIN_RISE_PERCENT = 3

private fun median(sorted: List<Long>): Long {
    val mid = sorted.size / 2
    return if (sorted.size % 2 == 1) sorted[mid] else divideHalfUp(sorted[mid - 1] + sorted[mid], 2L)
}

/**
 * Fixed costs among the debits of the 6 months ending at [asOf]: at most one debit per month, all
 * amounts within 15% of the median, a last debit no older than the month before [asOf], and at
 * least 3 distinct months (a direct debit only needs 2
 * consecutive months). Sorted by yearly cost, largest first.
 */
fun detectRecurring(ms: List<Movement>, asOf: YearMonth): List<Recurring> {
    val start = asOf.minusMonths(WINDOW_MONTHS - 1)
    val debits = ms.filter {
        it.amountCents < 0 && it.spendCents() > 0 && YearMonth.from(it.date) in start..asOf
    }
    val out = ArrayList<Recurring>()
    for ((key, group) in debits.groupBy { it.counterpartKey() }) {
        val sorted = group.sortedWith(compareBy({ it.date }, { it.orderInDay }, { it.id }))
        val distinct = sorted.map { YearMonth.from(it.date) }.distinct()
        if (distinct.size != sorted.size) continue
        val amounts = sorted.map { -it.amountCents }
        val monthly = median(amounts.sorted())
        if (amounts.any { abs(it - monthly) * 100 > monthly * TOLERANCE_PERCENT }) continue
        val consecutive = distinct.zipWithNext().any { (a, b) -> a.plusMonths(1) == b }
        val enough = distinct.size >= 3 ||
            (group.all { it.kind == TransactionKind.DIRECT_DEBIT } && consecutive)
        if (!enough) continue
        if (distinct.last() < asOf.minusMonths(1)) continue
        val last = amounts.last()
        val previous = amounts.getOrNull(amounts.size - 2)
        val rise = previous?.let { divideHalfUp((last - it) * 100, it) }?.toInt()
            ?.takeIf { it >= MIN_RISE_PERCENT }
        out += Recurring(key, monthly, monthly * 12, last, previous, rise, distinct.size, distinct.last())
    }
    return out.sortedWith(compareByDescending<Recurring> { it.annualCents }.thenBy { it.key })
}
