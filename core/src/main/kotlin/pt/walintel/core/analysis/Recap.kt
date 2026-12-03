package pt.walintel.core.analysis

import pt.walintel.core.summary.summarizeMonth
import java.time.LocalDate
import java.time.YearMonth

data class Recap(
    val month: YearMonth,
    val inCents: Long,
    val outCents: Long,
    val savedCents: Long,
    val biggestRise: Pair<Long, Int>?,
    val topCategory: Long?,
    val needsImport: Boolean,
)

private const val MIN_PREVIOUS_CENTS = 1000L

/**
 * Month recap. [Recap.biggestRise] is the expense category with the largest positive percentage
 * rise over the previous month (only those with at least 1000 cents then; null when the previous
 * month is not comparable, see [isComparable]); [Recap.topCategory] is
 * the expense category with the largest total. [Recap.needsImport] is true when the last imported
 * movement is more than a day before the end of the month. Comparability is judged on [coverage].
 */
fun monthRecap(ms: List<Movement>, month: YearMonth, lastMovementDate: LocalDate?, coverage: List<Movement> = ms): Recap {
    fun totals(m: YearMonth): Map<Long, Long> = summarizeMonth(ms.inMonth(m).map { it.toItem() }).expenses
        .mapNotNull { t -> t.categoryId?.let { it to t.totalCents } }
        .toMap()

    val summary = summarizeMonth(ms.inMonth(month).map { it.toItem() })
    val current = totals(month)
    val previous = if (isComparable(coverage, month.minusMonths(1))) totals(month.minusMonths(1)) else emptyMap()
    val rise = current.mapNotNull { (id, cents) ->
        val before = previous[id] ?: return@mapNotNull null
        if (before < MIN_PREVIOUS_CENTS) return@mapNotNull null
        val pct = divideHalfUp((cents - before) * 100, before).toInt()
        if (pct > 0) id to pct else null
    }.maxWithOrNull(compareBy<Pair<Long, Int>> { it.second }.thenByDescending { it.first })
    val top = current.entries.filter { it.value > 0 }
        .maxWithOrNull(compareBy<Map.Entry<Long, Long>> { it.value }.thenByDescending { it.key })?.key
    return Recap(
        month = month,
        inCents = summary.inCents,
        outCents = summary.outCents,
        savedCents = summary.savedCents,
        biggestRise = rise,
        topCategory = top,
        needsImport = lastMovementDate == null || lastMovementDate < month.atEndOfMonth().minusDays(1),
    )
}
