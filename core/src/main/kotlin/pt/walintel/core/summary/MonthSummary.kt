package pt.walintel.core.summary

import pt.walintel.core.rules.CategoryType

/** One transaction as the summary sees it. `amountCents < 0` is a debit, `> 0` a credit. */
data class SummaryItem(val amountCents: Long, val categoryId: Long?, val categoryType: CategoryType?)

/**
 * Total of one category, as a magnitude in the category's own direction (expenses: debits minus
 * credits; income: credits minus debits). It can be negative, e.g. refunds above spending.
 * `categoryId == null` means uncategorized.
 */
data class CategoryTotal(val categoryId: Long?, val totalCents: Long, val count: Int)

data class MonthSummary(
    val inCents: Long,
    val outCents: Long,
    val expenses: List<CategoryTotal>,
    val income: List<CategoryTotal>,
    val uncategorized: Int,
) {
    val savedCents: Long get() = inCents - outCents

    /** saved / in; null when nothing came in (`inCents <= 0`, where the ratio is meaningless). */
    val savingsRate: Double? get() = if (inCents > 0) savedCents.toDouble() / inCents else null
}

private class Acc {
    var total = 0L
    var count = 0
}

/**
 * Summarizes a month. EXPENSE and INCOME categories count towards out and in respectively;
 * NEUTRAL is left out; uncategorized debits count as out and credits as in. Zero-amount items
 * are counted (in their category, or in [MonthSummary.uncategorized]) but move no money, and
 * an uncategorized one creates no total entry.
 */
fun summarizeMonth(items: List<SummaryItem>): MonthSummary {
    val expenses = LinkedHashMap<Long?, Acc>()
    val income = LinkedHashMap<Long?, Acc>()
    var uncategorized = 0

    fun add(into: MutableMap<Long?, Acc>, id: Long?, cents: Long) {
        val acc = into.getOrPut(id) { Acc() }
        acc.total += cents
        acc.count++
    }

    for (item in items) {
        when (item.categoryType) {
            CategoryType.EXPENSE -> add(expenses, item.categoryId, -item.amountCents)
            CategoryType.INCOME -> add(income, item.categoryId, item.amountCents)
            CategoryType.NEUTRAL -> Unit
            null -> {
                uncategorized++
                when {
                    item.amountCents < 0 -> add(expenses, null, -item.amountCents)
                    item.amountCents > 0 -> add(income, null, item.amountCents)
                }
            }
        }
    }

    val order = compareByDescending<CategoryTotal> { it.totalCents }
        .thenBy(nullsLast()) { it.categoryId }
    fun List<Map.Entry<Long?, Acc>>.toTotals() =
        map { CategoryTotal(it.key, it.value.total, it.value.count) }.sortedWith(order)

    val expenseTotals = expenses.entries.toList().toTotals()
    val incomeTotals = income.entries.toList().toTotals()
    return MonthSummary(
        inCents = incomeTotals.sumOf { it.totalCents },
        outCents = expenseTotals.sumOf { it.totalCents },
        expenses = expenseTotals,
        income = incomeTotals,
        uncategorized = uncategorized,
    )
}
