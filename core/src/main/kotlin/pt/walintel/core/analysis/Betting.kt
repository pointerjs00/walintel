package pt.walintel.core.analysis

import java.time.YearMonth

data class BettingBalance(val depositedCents: Long, val withdrawnCents: Long) {
    val netCents: Long get() = withdrawnCents - depositedCents
}

/** Betting movements of [month], or of all time when [month] is null. */
fun bettingBalance(ms: List<Movement>, month: YearMonth?): BettingBalance {
    val betting = ms.filter { it.isBetting && (month == null || YearMonth.from(it.date) == month) }
    return BettingBalance(
        depositedCents = betting.filter { it.amountCents < 0 }.sumOf { -it.amountCents },
        withdrawnCents = betting.filter { it.amountCents > 0 }.sumOf { it.amountCents },
    )
}
