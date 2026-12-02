package pt.walintel.core.analysis

import pt.walintel.core.rules.CategoryType
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** How far before a credit the expense it refunds is looked for. */
const val REFUND_WINDOW_DAYS = 30L

/**
 * Debits (expense or uncategorized) from the [days] days up to the credit's date, closest in time
 * first, then the larger amount first.
 */
fun refundCandidates(credit: Movement, ms: List<Movement>, days: Long = REFUND_WINDOW_DAYS, limit: Int = 20): List<Movement> {
    val from = credit.date.minusDays(days)
    return ms.filter {
        it.amountCents < 0 &&
            (it.categoryType == CategoryType.EXPENSE || it.categoryType == null) &&
            it.date >= from && it.date <= credit.date
    }
        .sortedWith(
            compareBy<Movement> { abs(ChronoUnit.DAYS.between(it.date, credit.date)) }
                .thenByDescending { abs(it.amountCents) },
        )
        .take(limit)
}

/** What an expense really cost you after the credits linked to it. */
fun yourShareCents(expense: Movement, linkedCredits: List<Movement>): Long =
    -expense.amountCents - linkedCredits.sumOf { it.amountCents }
