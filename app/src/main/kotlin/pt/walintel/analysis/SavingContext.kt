package pt.walintel.analysis

import pt.walintel.core.analysis.Movement
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.summary.SummaryItem
import pt.walintel.core.summary.summarizeMonth
import pt.walintel.data.db.CategoryEntity
import java.time.YearMonth

/** How many months before the latest movement's month the saving tip averages. */
private const val SAVING_MONTHS = 3L

/**
 * What the wishlist's saving tip needs of the bank data: [avgSavedPerMonthCents] is the average
 * «Sobrou» of the months (up to 3) before the month of the latest movement that have movements
 * (negative or zero when nothing was saved); [topCategoryName] is the expense category with the
 * most debits in those months and [avgVisitCents] their average amount (both null without any).
 */
data class SavingContext(
    val avgSavedPerMonthCents: Long,
    val topCategoryName: String?,
    val avgVisitCents: Long?,
)

/**
 * [SavingContext] from the user's own movements [ms] (as the month summary sees them) and
 * [all] movements (whose latest date is «today» here); null when there are none.
 */
internal fun savingContext(ms: List<Movement>, all: List<Movement>, categories: Map<Long, CategoryEntity>): SavingContext? {
    val latest = all.maxOfOrNull { it.date } ?: return null
    val end = YearMonth.from(latest)
    val withData = all.mapTo(HashSet()) { YearMonth.from(it.date) }
    val months = (1L..SAVING_MONTHS).map { end.minusMonths(it) }.filter { it in withData }
    if (months.isEmpty()) return null
    val inMonths = ms.filter { YearMonth.from(it.date) in months }
    val saved = months.map { month ->
        summarizeMonth(
            inMonths.filter { YearMonth.from(it.date) == month }.map { SummaryItem(it.amountCents, it.categoryId, it.categoryType) },
        ).savedCents
    }
    val debits = inMonths.filter { it.amountCents < 0 && it.categoryType == CategoryType.EXPENSE && it.categoryId != null }
    val top = debits.groupBy { it.categoryId!! }.entries
        .maxWithOrNull(compareBy({ it.value.size }, { it.value.sumOf { m -> -m.amountCents } }, { -it.key }))
    return SavingContext(
        avgSavedPerMonthCents = saved.sum() / saved.size,
        topCategoryName = top?.let { categories[it.key]?.name },
        avgVisitCents = top?.let { it.value.sumOf { m -> -m.amountCents } / it.value.size },
    )
}
