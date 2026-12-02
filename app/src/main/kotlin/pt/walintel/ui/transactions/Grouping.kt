package pt.walintel.ui.transactions

import pt.walintel.data.db.TransactionWithCategory
import java.time.LocalDate

/** One day of the list: its movements in the order given and their net total. */
data class DayGroup(val day: LocalDate, val items: List<TransactionWithCategory>, val totalCents: Long)

/**
 * Groups [items] by booking day, one group per day.
 *
 * [items] are expected newest first (as [pt.walintel.data.TransactionRepository.observe] returns
 * them); groups come out in the order their day first appears and each keeps its items' order. A
 * day that shows up again further down (input not sorted) is merged into its first group, so a
 * day never gets two groups — the list keys its sticky headers by day.
 */
fun groupByDay(items: List<TransactionWithCategory>): List<DayGroup> {
    val byDay = LinkedHashMap<LocalDate, MutableList<TransactionWithCategory>>()
    for (item in items) byDay.getOrPut(item.transaction.bookingDate) { ArrayList() } += item
    return byDay.map { (day, dayItems) -> DayGroup(day, dayItems, dayItems.sumOf { it.transaction.amountCents }) }
}
