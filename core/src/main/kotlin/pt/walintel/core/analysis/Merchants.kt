package pt.walintel.core.analysis

import pt.walintel.core.statement.TransactionKind
import java.time.YearMonth

data class MerchantTotal(val key: String, val totalCents: Long, val visits: Int, val averageCents: Long)

/**
 * Spending of [month] grouped by [counterpartKey], largest total first, at most [n] groups. Groups
 * whose net spend is not positive are left out; visits are the movements with a positive spend.
 */
fun topMerchants(ms: List<Movement>, month: YearMonth, n: Int = 5): List<MerchantTotal> =
    ms.inMonth(month).groupBy { it.counterpartKey() }
        .mapNotNull { (key, group) ->
            val total = group.sumOf { it.spendCents() }
            val visits = group.count { it.spendCents() > 0 }
            if (total <= 0 || visits == 0) null else MerchantTotal(key, total, visits, divideHalfUp(total, visits.toLong()))
        }
        .sortedWith(compareByDescending<MerchantTotal> { it.totalCents }.thenBy { it.key })
        .take(n)

/** [topMerchants] over the movements of category [categoryId] only. */
fun topMerchantsIn(ms: List<Movement>, categoryId: Long, month: YearMonth, n: Int = 3): List<MerchantTotal> =
    topMerchants(ms.filter { it.categoryId == categoryId }, month, n)

data class SmallSpends(val count: Int, val totalCents: Long, val annualProjectionCents: Long?)

private fun smallTotal(ms: List<Movement>, limitCents: Long): Pair<Int, Long> {
    val small = ms.filter {
        it.kind == TransactionKind.PURCHASE && it.spendCents() > 0 && it.spendCents() <= limitCents
    }
    return small.size to small.sumOf { it.spendCents() }
}

/**
 * Small purchases (up to [limitCents]) of [month]. The projection is the mean small total of up to
 * 3 comparable earlier months (see [comparableMonthsBefore]) times 12, rounded HALF_UP once at the
 * end; null when there is no such month (judged on [coverage], see [isComparable]).
 */
fun smallSpends(ms: List<Movement>, month: YearMonth, limitCents: Long = 500, coverage: List<Movement> = ms): SmallSpends {
    val (count, total) = smallTotal(ms.inMonth(month), limitCents)
    val totals = comparableMonthsBefore(coverage, month).map { smallTotal(ms.inMonth(it), limitCents).second }
    val projection = if (totals.isEmpty()) null else divideHalfUp(totals.sum() * 12, totals.size.toLong())
    return SmallSpends(count, total, projection)
}
