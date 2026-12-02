package pt.walintel.core.summary

import kotlin.math.abs
import kotlin.math.roundToInt

/** How many categories get a bar of their own in «Por categoria»; the rest add up in «Outras». */
const val TOP_CATEGORIES = 8

/**
 * One bar of «Por categoria». [categoryId] null with [isOthers] false is «Por classificar»;
 * [isOthers] is «Outras». [totalCents] is positive when spent, negative when more came back.
 * [share] is the whole percentage of what went out, or null when it means nothing.
 * [averageCents] is the category's average of earlier months (see `categoryAverages`), only when
 * positive and only on a category's own bar: null draws no average mark.
 */
data class CategoryBar(
    val categoryId: Long?,
    val isOthers: Boolean,
    val totalCents: Long,
    val share: Int?,
    val averageCents: Long? = null,
)

/**
 * [part] as a whole percentage of [whole]; null when nothing went out or [part] is not a spending.
 */
fun shareOf(part: Long, whole: Long): Int? =
    if (part > 0 && whole > 0) (part * 100.0 / whole).roundToInt() else null

/**
 * The bars for a month's [expenses], largest absolute total first:
 * - zero totals are left out;
 * - «Por classificar» always has its own bar and does not count towards the [limit];
 * - the [limit] categories with the largest absolute totals (a big refund counts) get a bar each;
 * - the rest add up (net) in one «Outras» bar at the end, left out if they cancel to zero;
 * - a category's bar carries its entry of [averages] when that is positive.
 */
fun categoryBars(
    expenses: List<CategoryTotal>,
    outCents: Long,
    limit: Int = TOP_CATEGORIES,
    averages: Map<Long, Long> = emptyMap(),
): List<CategoryBar> {
    val byMagnitude = compareByDescending<CategoryTotal> { abs(it.totalCents) }.thenBy(nullsLast()) { it.categoryId }
    val nonZero = expenses.filter { it.totalCents != 0L }
    val (uncategorized, categorized) = nonZero.partition { it.categoryId == null }
    val sorted = categorized.sortedWith(byMagnitude)
    val shown = (sorted.take(limit) + uncategorized).sortedWith(byMagnitude)
        .map {
            CategoryBar(
                categoryId = it.categoryId,
                isOthers = false,
                totalCents = it.totalCents,
                share = shareOf(it.totalCents, outCents),
                averageCents = it.categoryId?.let(averages::get)?.takeIf { average -> average > 0 },
            )
        }
    val rest = sorted.drop(limit).sumOf { it.totalCents }
    val others = if (rest != 0L) CategoryBar(null, isOthers = true, totalCents = rest, share = shareOf(rest, outCents)) else null
    return shown + listOfNotNull(others)
}
