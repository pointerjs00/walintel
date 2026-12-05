package pt.walintel.core.analysis

import pt.walintel.core.rules.CategoryType
import pt.walintel.core.statement.Account
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.summary.summarizeMonth
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SeriesTest {
    private var nextId = 1L

    private fun mv(
        date: LocalDate,
        amount: Long,
        cat: Long? = null,
        type: CategoryType? = null,
        order: Int = 0,
        balance: Long = 0,
        kind: TransactionKind = TransactionKind.PURCHASE,
        merchant: String = "SHOP",
        counterparty: String? = null,
    ) = Movement(nextId++, date, order, amount, balance, cat, type, false, kind, merchant, counterparty)

    private fun exp(date: LocalDate, amount: Long, cat: Long = 1) = mv(date, amount, cat, CategoryType.EXPENSE)
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)

    @Test
    fun `spendCents follows the summary semantics`() {
        val day = d(2026, 11, 1)
        assertEquals(1000, exp(day, -1000).spendCents())
        assertEquals(-200, exp(day, 200).spendCents())
        assertEquals(500, mv(day, -500).spendCents())
        assertEquals(0, mv(day, 300).spendCents())
        assertEquals(0, mv(day, -300, 2, CategoryType.INCOME).spendCents())
        assertEquals(0, mv(day, -300, 3, CategoryType.NEUTRAL).spendCents())
    }

    @Test
    fun `ownAmountCents is the part of the movement that is the user's`() {
        // No person: the whole amount.
        assertEquals(-50_00, ownAmountCents(-50_00, null, null))
        assertEquals(30_00, ownAmountCents(30_00, null, 10_00))
        // A purchase partly someone else's: only the rest is the user's.
        assertEquals(-20_00, ownAmountCents(-50_00, 7, 30_00))
        // Their share defaults to the whole purchase.
        assertEquals(0, ownAmountCents(-50_00, 7, null))
        // Their share is limited to [0, the purchase].
        assertEquals(0, ownAmountCents(-50_00, 7, 80_00))
        assertEquals(-50_00, ownAmountCents(-50_00, 7, -10_00))
        assertEquals(-50_00, ownAmountCents(-50_00, 7, 0))
        // A payment from someone is never the user's income.
        assertEquals(0, ownAmountCents(45_00, 7, null))
        assertEquals(0, ownAmountCents(45_00, 7, 10_00))
    }

    @Test
    fun `spendCents counts only the own share`() {
        val day = d(2026, 11, 1)
        val shared = exp(day, ownAmountCents(-50_00, 7, 30_00)).copy(fullAmountCents = -50_00)
        assertEquals(20_00, shared.spendCents())
        assertEquals(-50_00, shared.fullAmountCents)
        // The bank amount is the default.
        assertEquals(-1000, exp(day, -1000).fullAmountCents)
    }

    @Test
    fun `comparableUsesCheckingOnly`() {
        val oct = YearMonth.of(2026, 10)
        val nov = YearMonth.of(2026, 11)
        val card = { date: LocalDate -> exp(date, -500).copy(account = Account.MEAL_CARD) }
        // The checking history starts on 15 November; the card goes back to 1 October.
        val ms = listOf(
            card(d(2026, 10, 1)),
            card(d(2026, 10, 30)),
            card(d(2026, 11, 1)),
            exp(d(2026, 11, 15), -1000),
            exp(d(2026, 11, 28), -1000),
            exp(d(2026, 12, 1), -1000),
        )
        assertEquals(false, isComparable(ms, oct))
        assertEquals(false, isComparable(ms, nov))
        assertEquals(emptyMap(), categoryAverages(ms, YearMonth.of(2026, 12)))
        // Only card movements: they are all there is, so they count.
        val cardOnly = ms.filter { it.account == Account.MEAL_CARD }
        assertEquals(true, isComparable(cardOnly, oct))
    }

    @Test
    fun `the last covered date prefers the checking account`() {
        val nov = YearMonth.of(2026, 11)
        val card = { date: LocalDate -> exp(date, -500).copy(account = Account.MEAL_CARD) }
        // Checking stops on 15 November; the card was imported later, up to 2 December.
        val ms = listOf(
            exp(d(2026, 10, 1), -1000),
            exp(d(2026, 10, 31), -1000),
            exp(d(2026, 11, 2), -1000),
            exp(d(2026, 11, 15), -1000),
            card(d(2026, 11, 28)),
            card(d(2026, 12, 2)),
        )
        assertEquals(d(2026, 11, 15), lastCoveredDate(ms))
        assertEquals(d(2026, 11, 15), lastCoveredDate(ms, nov))
        // A month with card movements only is not covered while the checking account has data.
        assertNull(lastCoveredDate(ms, YearMonth.of(2026, 12)))
        // Only card movements: they are all there is.
        assertEquals(d(2026, 12, 2), lastCoveredDate(ms.filter { it.account == Account.MEAL_CARD }))
        assertNull(lastCoveredDate(emptyList()))
        // The pace measures November up to the checking account's last day, not the card's.
        assertEquals(15, pace(ms, nov)!!.day)
        assertNull(pace(ms, YearMonth.of(2026, 12)))
    }

    @Test
    fun `coverage counts movements left out of the spending`() {
        val oct = YearMonth.of(2026, 10)
        val nov = YearMonth.of(2026, 11)
        // October starts with a purchase wholly someone else's: not spending, but it is data.
        val theirs = exp(d(2026, 10, 1), 0)
        val ms = listOf(exp(d(2026, 10, 20), -1000), exp(d(2026, 11, 3), -500))
        val coverage = ms + theirs
        assertEquals(false, isComparable(ms, oct))
        assertEquals(true, isComparable(coverage, oct))
        assertEquals(mapOf(1L to 1000L), categoryAverages(ms, nov, coverage))
        assertEquals(0L, pace(ms, nov, coverage)!!.previousCents)
        assertNull(pace(ms, nov)!!.previousCents)
        assertEquals(emptyMap(), categoryAverages(ms, nov))
    }

    @Test
    fun `counterpartKey uses the counterparty for transfers only`() {
        val day = d(2026, 11, 1)
        assertEquals(
            "C:FULANO DE TAL",
            mv(day, -1, kind = TransactionKind.TRANSFER_OUT, counterparty = " Fulano  de Tál ").counterpartKey(),
        )
        assertEquals("M:SHOP", mv(day, -1, kind = TransactionKind.TRANSFER_IN, counterparty = " ").counterpartKey())
        assertEquals("M:SHOP", mv(day, -1, kind = TransactionKind.TRANSFER_IN).counterpartKey())
        assertEquals("M:SHOP", mv(day, -1, counterparty = "X").counterpartKey())
    }

    @Test
    fun `counterpartyKey is the transfer form of counterpartKey`() {
        val transfer = mv(d(2026, 11, 1), 1, kind = TransactionKind.TRANSFER_IN, counterparty = " Fulano  de Tál ")
        assertEquals("C:FULANO DE TAL", counterpartyKey(" Fulano  de Tál "))
        assertEquals(transfer.counterpartKey(), counterpartyKey(transfer.counterparty!!))
    }

    private val nov = YearMonth.of(2026, 11)
    private fun octMoves() = listOf(exp(d(2026, 10, 2), -2000), exp(d(2026, 10, 3), -1000), exp(d(2026, 10, 20), -5000))
    private fun novToDay3() = listOf(
        exp(d(2026, 11, 1), -1000),
        mv(d(2026, 11, 3), -500),
        exp(d(2026, 11, 3), 200),
    )

    @Test
    fun `cumulative spend has one entry per day`() {
        val s = dailyCumulativeSpend(novToDay3(), nov)
        assertEquals(30, s.size)
        assertEquals(listOf(1000L, 1000L, 1300L), s.take(3))
        assertEquals(1300L, s.last())
    }

    @Test
    fun `dailySpend sums per day`() {
        assertEquals(
            mapOf(d(2026, 11, 1) to 1000L, d(2026, 11, 3) to 300L),
            dailySpend(novToDay3(), nov),
        )
    }

    @Test
    fun `pace compares with the previous month up to the same day`() {
        assertEquals(Pace(3, 1300, 3000, -57), pace(novToDay3() + octMoves(), nov))
        assertEquals(Pace(10, 4300, 3000, 43), pace(novToDay3() + exp(d(2026, 11, 10), -3000) + octMoves(), nov))
    }

    @Test
    fun `pace without previous month or movements`() {
        assertEquals(Pace(3, 1300, null, null), pace(novToDay3(), nov))
        assertNull(pace(octMoves(), nov))
    }

    @Test
    fun `pace has no percentage when the previous spend is not positive`() {
        val ms = novToDay3() + exp(d(2026, 10, 1), 0)
        assertEquals(Pace(3, 1300, 0, null), pace(ms, nov))
    }

    @Test
    fun `category averages skip empty months`() {
        val dec = YearMonth.of(2026, 12)
        val ms = listOf(
            exp(d(2026, 11, 5), -30000),
            exp(d(2026, 10, 5), -10000),
            exp(d(2026, 8, 5), -20000),
        )
        assertEquals(mapOf(1L to 20000L), categoryAverages(ms, dec))
        assertEquals(mapOf(1L to 30000L), categoryAverages(ms.take(1), dec))
        assertEquals(emptyMap(), categoryAverages(ms, YearMonth.of(2026, 8)))
        assertEquals(emptyMap(), categoryAverages(emptyList(), dec))
    }

    @Test
    fun `category averages use at most 3 months and round half up`() {
        val dec = YearMonth.of(2026, 12)
        val ms = listOf(
            exp(d(2026, 11, 5), -1),
            exp(d(2026, 10, 5), -1),
            exp(d(2026, 9, 5), 0, 2),
            exp(d(2026, 7, 5), -999),
        )
        // Nov, Oct, Sep: category 1 totals 1+1+0 over 3 months = 0.67 -> 1; July is ignored.
        assertEquals(1L, categoryAverages(ms, dec)[1])
    }

    @Test
    fun `category daily cumulative ignores other categories`() {
        val ms = listOf(exp(d(2026, 11, 1), -1000, 1), exp(d(2026, 11, 1), -500, 2), exp(d(2026, 11, 3), -200, 1))
        val c = categoryDailyCumulative(ms, 1, nov)
        assertEquals(30, c.size)
        assertEquals(listOf(1000L, 1000L, 1200L, 1200L), c.take(4))
        assertEquals(1200L, c.last())
    }

    @Test
    fun `merchant monthly fills empty months and groups by key`() {
        val ms = listOf(
            mv(d(2026, 9, 5), -700, 1, CategoryType.EXPENSE, merchant = "LOJA EXEMPLO"),
            mv(d(2026, 11, 2), -300, 1, CategoryType.EXPENSE, merchant = "LOJA EXEMPLO"),
            mv(d(2026, 11, 9), -450, 1, CategoryType.EXPENSE, merchant = "LOJA EXEMPLO"),
            mv(d(2026, 11, 9), -999, 1, CategoryType.EXPENSE, merchant = "OUTRA"),
        )
        val h = merchantMonthly(ms, "M:LOJA EXEMPLO", nov)
        assertEquals(6, h.size)
        assertEquals(YearMonth.of(2026, 6), h.first().month)
        assertEquals(nov, h.last().month)
        assertEquals(listOf(0L, 0L, 0L, 700L, 0L, 750L), h.map { it.cents })
    }

    @Test
    fun `monthly history fills empty months`() {
        val ms = listOf(exp(d(2026, 9, 5), -700), mv(d(2026, 11, 5), 9000, 9, CategoryType.INCOME))
        val h = monthlyHistory(ms, nov)
        assertEquals(6, h.size)
        assertEquals(YearMonth.of(2026, 6), h.first().month)
        assertEquals(nov, h.last().month)
        assertEquals(MonthFlow(YearMonth.of(2026, 9), 0, 700), h[3])
        assertEquals(MonthFlow(nov, 9000, 0), h[5])
        for (i in listOf(0, 1, 2, 4)) assertEquals(MonthFlow(h[i].month, 0, 0), h[i])
    }

    @Test
    fun `end of day balances carry over quiet days`() {
        val ms = listOf(
            mv(d(2026, 11, 2), -50, order = 1, balance = 950),
            mv(d(2026, 11, 2), -100, order = 0, balance = 1000),
        )
        val r = endOfDayBalances(ms, d(2026, 11, 1), d(2026, 11, 3))
        assertEquals(listOf(d(2026, 11, 2) to 950L, d(2026, 11, 3) to 950L), r)
    }

    @Test
    fun `end of day balances start from the balance before the window`() {
        val ms = listOf(mv(d(2026, 10, 30), -50, balance = 800))
        assertEquals(
            listOf(d(2026, 11, 1) to 800L, d(2026, 11, 2) to 800L),
            endOfDayBalances(ms, d(2026, 11, 1), d(2026, 11, 2)),
        )
    }

    private val last = d(2026, 11, 30)

    private fun daily(amountFor: (LocalDate) -> Long) =
        (0L..90L).map { mv(last.minusDays(it), amountFor(last.minusDays(it))) }

    @Test
    fun `weekday pattern finds a saturday peak`() {
        val p = weekdayPattern(daily { if (it.dayOfWeek == DayOfWeek.SATURDAY) -4000 else -1000 }, last)!!
        assertEquals(DayOfWeek.SATURDAY, p.peak)
        assertEquals(4.0, p.ratio)
        assertEquals(4000L, p.averages[DayOfWeek.SATURDAY])
        assertEquals(1000L, p.averages[DayOfWeek.MONDAY])
    }

    @Test
    fun `weekday pattern with less than 91 days averages over the days there are`() {
        // 28 days, from Tuesday 3 November to Monday 30: four of each weekday, 40 EUR every Saturday.
        val ms = (0L..27L).map { last.minusDays(it) }
            .map { mv(it, if (it.dayOfWeek == DayOfWeek.SATURDAY) -4000 else -500) }
        val p = weekdayPattern(ms, last)!!
        assertEquals(4000L, p.averages[DayOfWeek.SATURDAY])
        assertEquals(500L, p.averages[DayOfWeek.MONDAY])
        assertEquals(d(2026, 11, 3), p.from)
        assertEquals(DayOfWeek.SATURDAY, p.peak)
        assertEquals(last.minusDays(90), weekdayPattern(daily { -1000 }, last)!!.from)
    }

    @Test
    fun `weekday pattern without a peak or with little data`() {
        assertNull(weekdayPattern(daily { -1000 }, last)!!.peak)
        assertNull(weekdayPattern((0L..19L).map { mv(last.minusDays(it), -1000) }, last))
        assertNull(weekdayPattern(emptyList(), last))
    }

    @Test
    fun `weekday pattern ignores a single outlier`() {
        val ms = daily { -100 } + mv(d(2026, 11, 14), -40000) // a 400 EUR Saturday outlier
        assertNull(weekdayPattern(ms, last)!!.peak)
    }

    @Test
    fun `weekday pattern needs four spending dates for the peak`() {
        val ms = (0L..90L).map { last.minusDays(it) }.filter { it.dayOfWeek != DayOfWeek.SATURDAY }
            .map { mv(it, -100) } +
            listOf(d(2026, 11, 14), d(2026, 11, 7), d(2026, 10, 31)).map { mv(it, -9000) }
        assertNull(weekdayPattern(ms, last)!!.peak)
    }

    @Test
    fun `isComparable leaves out a partial first month`() {
        assertEquals(false, isComparable(emptyList(), nov))
        val oct = YearMonth.of(2026, 10)
        assertEquals(false, isComparable(listOf(exp(d(2026, 10, 20), -100), exp(d(2026, 11, 2), -100)), oct))
        assertEquals(true, isComparable(listOf(exp(d(2026, 10, 5), -100), exp(d(2026, 11, 2), -100)), oct))
        // A month without movements is never comparable.
        assertEquals(false, isComparable(listOf(exp(d(2026, 11, 2), -100)), oct))
    }

    @Test
    fun `isComparable leaves out a month a gap cut short at the end`() {
        val sep = YearMonth.of(2026, 9)
        // September stops on the 10th and October has nothing: the imports left a hole.
        val cut = listOf(exp(d(2026, 9, 1), -100), exp(d(2026, 9, 10), -100), exp(d(2026, 11, 2), -100))
        assertEquals(false, isComparable(cut, sep))
        // Up to 5 days before the end still counts as whole.
        val nearEnd = listOf(exp(d(2026, 9, 1), -100), exp(d(2026, 9, 25), -100), exp(d(2026, 11, 2), -100))
        assertEquals(true, isComparable(nearEnd, sep))
    }

    @Test
    fun `isComparable leaves out a month a gap cut short at the start`() {
        val sep = YearMonth.of(2026, 9)
        // July has data, August none, September starts on the 20th.
        val ms = listOf(exp(d(2026, 7, 2), -100), exp(d(2026, 7, 30), -100), exp(d(2026, 9, 20), -100), exp(d(2026, 9, 30), -100), exp(d(2026, 10, 2), -100))
        assertEquals(false, isComparable(ms, sep))
        assertEquals(true, isComparable(ms, YearMonth.of(2026, 7)))
    }

    @Test
    fun `isComparable does not penalise the latest month`() {
        val ms = listOf(exp(d(2026, 10, 1), -100), exp(d(2026, 10, 30), -100), exp(d(2026, 11, 3), -100))
        assertEquals(true, isComparable(ms, nov))
        // A cut month with a gap after it is left out of averages, pace and the projection.
        val cut = listOf(
            exp(d(2026, 9, 1), -9000),
            exp(d(2026, 9, 10), -9000),
            exp(d(2026, 11, 3), -1000),
        )
        assertEquals(emptyMap(), categoryAverages(cut, nov))
        assertEquals(Pace(3, 1000, null, null), pace(cut, nov))
    }

    @Test
    fun `a partial first month is not history`() {
        val partial = listOf(exp(d(2026, 10, 20), -30000), exp(d(2026, 11, 3), -1000))
        assertEquals(Pace(3, 1000, null, null), pace(partial, nov))
        assertEquals(emptyMap(), categoryAverages(partial, nov))
        val full = listOf(exp(d(2026, 10, 3), -30000), exp(d(2026, 11, 3), -1000))
        assertEquals(Pace(3, 1000, 30000, -97), pace(full, nov))
        assertEquals(mapOf(1L to 30000L), categoryAverages(full, nov))
    }

    @Test
    fun `categoryHistory gives one category's months with the summary's meaning`() {
        val ms = listOf(
            exp(d(2026, 9, 10), -3000),
            exp(d(2026, 11, 2), -5000),
            // A refund in the category offsets it, as in the month summary.
            exp(d(2026, 11, 9), 1000),
            exp(d(2026, 11, 4), -7000, cat = 2),
            mv(d(2026, 11, 5), -900),
            mv(d(2026, 11, 6), 250000, 9, CategoryType.INCOME),
        )
        val history = categoryHistory(ms, 1, nov, count = 3)
        assertEquals(
            listOf(MonthTotal(YearMonth.of(2026, 9), 3000), MonthTotal(YearMonth.of(2026, 10), 0), MonthTotal(nov, 4000)),
            history,
        )
        assertEquals(4000, summarizeMonth(ms.inMonth(nov).map { it.toItem() }).expenses.first { it.categoryId == 1L }.totalCents)
        assertEquals(6, categoryHistory(ms, 1, nov).size)
        // Income categories count in their own direction.
        assertEquals(250000, categoryHistory(ms, 9, nov, count = 1).single().cents)
        assertEquals(listOf(MonthTotal(nov, 0)), categoryHistory(ms, 42, nov, count = 1))
    }

    @Test
    fun `categoryHistory gives a neutral category its signed net amount`() {
        val ms = listOf(
            mv(d(2026, 11, 2), -50000, 7, CategoryType.NEUTRAL),
            mv(d(2026, 11, 20), 20000, 7, CategoryType.NEUTRAL),
            mv(d(2026, 10, 2), 30000, 7, CategoryType.NEUTRAL),
        )
        assertEquals(
            listOf(MonthTotal(YearMonth.of(2026, 10), 30000), MonthTotal(nov, -30000)),
            categoryHistory(ms, 7, nov, count = 2),
        )
    }
}
