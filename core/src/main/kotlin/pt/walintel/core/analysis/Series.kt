package pt.walintel.core.analysis

import pt.walintel.core.rules.CategoryType
import pt.walintel.core.statement.Account
import pt.walintel.core.summary.SummaryItem
import pt.walintel.core.summary.summarizeMonth
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

internal fun List<Movement>.inMonth(month: YearMonth) = filter { YearMonth.from(it.date) == month }

internal fun Movement.toItem() = SummaryItem(amountCents, categoryId, categoryType)

/** [n] / [d] rounded HALF_UP to a whole number. */
internal fun divideHalfUp(n: Long, d: Long): Long =
    BigDecimal(n).divide(BigDecimal(d), 0, RoundingMode.HALF_UP).toLong()

private const val PARTIAL_MONTH_DAYS = 5

/**
 * The movements that say which days the history covers: those of the checking account when there
 * are any (the card alone does not make a month whole), otherwise all of them.
 *
 * Coverage is about whether a month has data, not whose spending it is: the functions that judge
 * it take a `coverage` list, every stored movement (also those wholly someone else's, which the
 * spending list leaves out). It defaults to the spending list.
 */
private fun checkingFirst(ms: List<Movement>): List<Movement> =
    ms.filter { it.account == Account.CHECKING }.ifEmpty { ms }

/**
 * The last day the history covers: the date of the latest movement of [checkingFirst] (the
 * checking account's when there are any; the card alone does not say the account is up to date).
 * With [month], the last such day in that month; null when it has none. Pass the coverage list.
 * Every "data up to" date (the pace's day, the tips' month, whether the recap waits for an import)
 * comes from here, so they all agree with [isComparable].
 */
fun lastCoveredDate(coverage: List<Movement>, month: YearMonth? = null): LocalDate? {
    val covered = checkingFirst(coverage)
    return (if (month == null) covered else covered.inMonth(month)).maxOfOrNull { it.date }
}

/**
 * Whether [month] holds a whole month of data, so comparisons with it make sense. Only the
 * checking account's movements count when there are any (see [checkingFirst]). Pass the coverage
 * list: every movement, also those wholly someone else's. False when the month
 * has no movements; when the month before has none and this month's first movement is after day 5
 * (the history starts partway through it); or when the month after has none, this is not the
 * latest month with data, and its last movement is more than 5 days before the month's end (a gap
 * in the imports cut it short). The latest month is never penalised for being in progress.
 */
fun isComparable(coverage: List<Movement>, month: YearMonth): Boolean = coveredWhole(checkingFirst(coverage), month)

private fun coveredWhole(ms: List<Movement>, month: YearMonth): Boolean {
    val dates = ms.inMonth(month).map { it.date }
    if (dates.isEmpty()) return false
    val months = ms.mapTo(HashSet()) { YearMonth.from(it.date) }
    if (month.minusMonths(1) !in months && dates.min().dayOfMonth > PARTIAL_MONTH_DAYS) return false
    val latest = months.max()
    val cutAtEnd = month.lengthOfMonth() - dates.max().dayOfMonth > PARTIAL_MONTH_DAYS
    if (month.plusMonths(1) !in months && month != latest && cutAtEnd) return false
    return true
}

/**
 * Up to 3 months before [month] that are comparable (see [isComparable], over [coverage]), most
 * recent first; months without movements or cut short are skipped.
 */
internal fun comparableMonthsBefore(coverage: List<Movement>, month: YearMonth, count: Int = 3): List<YearMonth> {
    val covered = checkingFirst(coverage)
    val earliest = covered.minOfOrNull { YearMonth.from(it.date) } ?: return emptyList()
    val out = ArrayList<YearMonth>()
    var cursor = month.minusMonths(1)
    while (out.size < count && cursor >= earliest) {
        if (coveredWhole(covered, cursor)) out += cursor
        cursor = cursor.minusMonths(1)
    }
    return out
}

/** Cumulative spend per day of [month]; index 0 is day 1, size is the month length. */
fun dailyCumulativeSpend(ms: List<Movement>, month: YearMonth): List<Long> {
    val perDay = LongArray(month.lengthOfMonth())
    for (m in ms.inMonth(month)) perDay[m.date.dayOfMonth - 1] += m.spendCents()
    val out = ArrayList<Long>(perDay.size)
    var acc = 0L
    for (v in perDay) {
        acc += v
        out += acc
    }
    return out
}

/** [dailyCumulativeSpend] of the movements of category [categoryId] only. */
fun categoryDailyCumulative(ms: List<Movement>, categoryId: Long, month: YearMonth): List<Long> =
    dailyCumulativeSpend(ms.filter { it.categoryId == categoryId }, month)

/** Spend per day of [month], only for days that have movements. */
fun dailySpend(ms: List<Movement>, month: YearMonth): Map<LocalDate, Long> {
    val out = LinkedHashMap<LocalDate, Long>()
    for (m in ms.inMonth(month)) out[m.date] = (out[m.date] ?: 0L) + m.spendCents()
    return out
}

data class Pace(val day: Int, val spentCents: Long, val previousCents: Long?, val changePercent: Int?)

/**
 * Spend so far in [month] (up to its last covered day, see [lastCoveredDate]) against the previous
 * month up to the same day. Null when the month has no covered day (no movements, or only the
 * card's while the checking account has some); the previous values are null when the
 * previous month is not comparable (see [isComparable]: no movements or cut short), and the
 * percentage is null when the previous spend is <= 0. The month's movements and comparability come
 * from [coverage]; the spend from [ms].
 */
fun pace(ms: List<Movement>, month: YearMonth, coverage: List<Movement> = ms): Pace? {
    val day = lastCoveredDate(coverage, month)?.dayOfMonth ?: return null
    val spent = dailyCumulativeSpend(ms, month)[day - 1]
    val prevMonth = month.minusMonths(1)
    if (!isComparable(coverage, prevMonth)) {
        return Pace(day, spent, null, null)
    }
    val previous = dailyCumulativeSpend(ms, prevMonth)[minOf(day, prevMonth.lengthOfMonth()) - 1]
    val change = if (previous > 0) {
        BigDecimal(spent - previous).multiply(BigDecimal(100))
            .divide(BigDecimal(previous), 0, RoundingMode.HALF_UP).toInt()
    } else {
        null
    }
    return Pace(day, spent, previous, change)
}

/**
 * Average per expense category over up to 3 comparable months before [month] (see
 * [comparableMonthsBefore]). A category absent from one of those months counts as 0. Rounded
 * HALF_UP to the cent; empty when no earlier month is comparable (judged on [coverage]).
 */
fun categoryAverages(ms: List<Movement>, month: YearMonth, coverage: List<Movement> = ms): Map<Long, Long> {
    val byMonth = ms.groupBy { YearMonth.from(it.date) }
    val totals = comparableMonthsBefore(coverage, month).map { m ->
        summarizeMonth(byMonth[m].orEmpty().map { it.toItem() }).expenses
            .filter { it.categoryId != null }
            .associate { it.categoryId!! to it.totalCents }
    }
    if (totals.isEmpty()) return emptyMap()
    val ids = totals.flatMap { it.keys }.toSet()
    return ids.associateWith { id -> divideHalfUp(totals.sumOf { it[id] ?: 0L }, totals.size.toLong()) }
}

data class MonthFlow(val month: YearMonth, val inCents: Long, val outCents: Long)

/** [count] months ending at [endMonth], oldest first; empty months are zero. */
fun monthlyHistory(ms: List<Movement>, endMonth: YearMonth, count: Int = 6): List<MonthFlow> =
    (count - 1 downTo 0).map { back ->
        val month = endMonth.minusMonths(back.toLong())
        val s = summarizeMonth(ms.inMonth(month).map { it.toItem() })
        MonthFlow(month, s.inCents, s.outCents)
    }

/** One month's total of a single category. */
data class MonthTotal(val month: YearMonth, val cents: Long)

/**
 * [count] months of category [categoryId] ending at [endMonth], oldest first; empty months are
 * zero. An expense category totals its spending ([spendCents], refunds offset) and an income
 * category its credits minus its debits, as in the month summary. A neutral category, which the
 * summary leaves out, totals its signed net amount (credits positive, debits negative).
 */
fun categoryHistory(ms: List<Movement>, categoryId: Long, endMonth: YearMonth, count: Int = 6): List<MonthTotal> {
    val start = endMonth.minusMonths(count - 1L)
    val totals = HashMap<YearMonth, Long>()
    for (m in ms) {
        if (m.categoryId != categoryId) continue
        val month = YearMonth.from(m.date)
        if (month < start || month > endMonth) continue
        val cents = when (m.categoryType) {
            CategoryType.EXPENSE, null -> m.spendCents()
            CategoryType.INCOME, CategoryType.NEUTRAL -> m.amountCents
        }
        totals[month] = (totals[month] ?: 0L) + cents
    }
    return (count - 1 downTo 0).map { back ->
        val month = endMonth.minusMonths(back.toLong())
        MonthTotal(month, totals[month] ?: 0L)
    }
}

/**
 * [count] months of spending ([spendCents]) of the movements whose [counterpartKey] is [key],
 * ending at [endMonth], oldest first; months without spending are zero.
 */
fun merchantMonthly(ms: List<Movement>, key: String, endMonth: YearMonth, count: Int = 6): List<MonthTotal> {
    val totals = HashMap<YearMonth, Long>()
    for (m in ms) {
        if (m.counterpartKey() != key) continue
        val month = YearMonth.from(m.date)
        totals[month] = (totals[month] ?: 0L) + m.spendCents()
    }
    return (count - 1 downTo 0).map { back ->
        val month = endMonth.minusMonths(back.toLong())
        MonthTotal(month, totals[month] ?: 0L)
    }
}

/**
 * Balance after the last movement of each day (ordered by date, orderInDay, id) from [from] to
 * [to]. Pass the movements of one account only: balances of different accounts never mix. Days without movements repeat the previous balance; days before the first movement are
 * left out.
 */
fun endOfDayBalances(ms: List<Movement>, from: LocalDate, to: LocalDate): List<Pair<LocalDate, Long>> {
    val sorted = ms.sortedWith(compareBy({ it.date }, { it.orderInDay }, { it.id }))
    val lastByDay = HashMap<LocalDate, Long>()
    var carried: Long? = null
    for (m in sorted) {
        if (m.date > to) break
        if (m.date < from) carried = m.balanceAfterCents else lastByDay[m.date] = m.balanceAfterCents
    }
    val out = ArrayList<Pair<LocalDate, Long>>()
    var day = from
    while (!day.isAfter(to)) {
        lastByDay[day]?.let { carried = it }
        carried?.let { out += day to it }
        day = day.plusDays(1)
    }
    return out
}

private const val MIN_PEAK_DATES = 4

/**
 * Average spend per weekday from [from] to the last day. [from] is 90 days before the last day,
 * or the first movement when the history is shorter.
 */
data class WeekdayPattern(
    val averages: Map<DayOfWeek, Long>,
    val peak: DayOfWeek?,
    val ratio: Double?,
    val from: LocalDate,
)

/**
 * Average spend per weekday over the 91 days ending at [lastDay], or from the first movement when
 * the history is shorter (each weekday divided by how often it occurs in that window). Null when
 * there is less than four weeks of history. A peak also needs spend on at least 4 distinct dates
 * and must survive removing its single largest movement, so one outlier is not a pattern.
 * [WeekdayPattern.peak] is the weekday whose average is at least [factor] times the mean of the
 * other six; [WeekdayPattern.ratio] is that ratio rounded to one decimal (null when there is no
 * peak, or when the others average zero, where the ratio is meaningless).
 */
fun weekdayPattern(ms: List<Movement>, lastDay: LocalDate, factor: Double = 1.8): WeekdayPattern? {
    val first = ms.minOfOrNull { it.date } ?: return null
    if (first.isAfter(lastDay.minusDays(27))) return null
    val start = maxOf(lastDay.minusDays(90), first)
    val sums = DayOfWeek.entries.associateWith { 0L }.toMutableMap()
    val occurrences = DayOfWeek.entries.associateWith { 0 }.toMutableMap()
    var d = start
    while (!d.isAfter(lastDay)) {
        occurrences[d.dayOfWeek] = occurrences.getValue(d.dayOfWeek) + 1
        d = d.plusDays(1)
    }
    for (m in ms) {
        if (m.date in start..lastDay) sums[m.date.dayOfWeek] = sums.getValue(m.date.dayOfWeek) + m.spendCents()
    }
    val exact = DayOfWeek.entries.associateWith { sums.getValue(it).toDouble() / occurrences.getValue(it) }
    val averages = DayOfWeek.entries.associateWith { divideHalfUp(sums.getValue(it), occurrences.getValue(it).toLong()) }
    val top = DayOfWeek.entries.maxBy { exact.getValue(it) }
    val others = DayOfWeek.entries.filter { it != top }.sumOf { exact.getValue(it) } / 6
    val topAvg = exact.getValue(top)
    if (topAvg <= 0 || topAvg < factor * others) return WeekdayPattern(averages, null, null, start)
    val topSpends = ms.filter { it.date in start..lastDay && it.date.dayOfWeek == top && it.spendCents() > 0 }
    val withoutBiggest = sums.getValue(top) - (topSpends.maxOfOrNull { it.spendCents() } ?: 0L)
    val steady = topSpends.map { it.date }.distinct().size >= MIN_PEAK_DATES &&
        withoutBiggest.toDouble() / occurrences.getValue(top) >= factor * others
    if (!steady) return WeekdayPattern(averages, null, null, start)
    val ratio = if (others > 0) BigDecimal(topAvg / others).setScale(1, RoundingMode.HALF_UP).toDouble() else null
    return WeekdayPattern(averages, top, ratio, start)
}
