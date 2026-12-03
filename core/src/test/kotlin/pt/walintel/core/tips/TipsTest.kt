package pt.walintel.core.tips

import pt.walintel.core.analysis.Movement
import pt.walintel.core.analysis.RecurringState
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.statement.Account
import pt.walintel.core.statement.TransactionKind
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TipsTest {
    private var nextId = 1L
    private val nov = YearMonth.of(2026, 11)
    private val meals = 1L

    private fun d(m: Int, day: Int) = LocalDate.of(2026, m, day)

    private fun mv(
        date: LocalDate,
        amount: Long,
        cat: Long? = meals,
        kind: TransactionKind = TransactionKind.PURCHASE,
        merchant: String = "SHOP",
        betting: Boolean = false,
    ) = Movement(
        nextId++, date, 0, amount, 0, cat,
        if (cat == null) null else CategoryType.EXPENSE, betting, kind, merchant, null,
    )

    private fun input(
        ms: List<Movement>,
        budgets: Map<Long, Long> = emptyMap(),
        states: Map<String, RecurringState> = emptyMap(),
        dismissed: Set<String> = emptySet(),
        month: YearMonth = nov,
    ) = TipInput(month, ms, budgets, states, TipThresholds(), dismissed)

    /** Without the weekday tip, which sparse test data would trigger by accident. */
    private fun tips(input: TipInput) = computeTips(input.copy(thresholds = TipThresholds(weekdayFactor = 1e9)))

    /** Meals: Aug 20000, Sep 22000, Oct 24000, Nov 28500 up to day 17. */
    private fun mealsHistory() = listOf(
        mv(d(8, 10), -20000), mv(d(9, 10), -22000), mv(d(10, 10), -24000),
        mv(d(11, 5), -10000), mv(d(11, 17), -18500),
    )

    private fun mealsWithLast(lastCents: Long) = mealsHistory().dropLast(1) + mv(d(11, 17), -lastCents)

    @Test
    fun `pace compares with the previous month`() {
        val tips = tips(input(mealsHistory()))
        assertEquals(Tip.Pace(meals, 28500, 24000, PaceBasis.PREVIOUS_MONTH, 13, nov), tips.single())
        assertEquals("pace:1:2026-11", tips.single().key)
    }

    @Test
    fun `pace falls back to the average when the previous month is empty`() {
        // September runs to the 28th, so the gap after it does not make it partial.
        val ms = listOf(mv(d(8, 3), -20000), mv(d(9, 10), -12000), mv(d(9, 28), -10000), mv(d(11, 17), -30000))
        val pace = tips(input(ms)).single() as Tip.Pace
        assertEquals(PaceBasis.AVERAGE, pace.basis)
        assertEquals(21000, pace.compareCents)
    }

    @Test
    fun `a month cut short by a gap in the imports is not part of the average`() {
        // September stops on the 10th and October has nothing: only August counts.
        val ms = listOf(mv(d(8, 3), -20000), mv(d(9, 10), -22000), mv(d(11, 17), -30000))
        val pace = tips(input(ms)).single() as Tip.Pace
        assertEquals(PaceBasis.AVERAGE, pace.basis)
        assertEquals(20000, pace.compareCents)
    }

    @Test
    fun `no pace tip without history`() {
        assertTrue(tips(input(listOf(mv(d(11, 17), -90000)))).isEmpty())
    }

    @Test
    fun `the card alone does not move the tips to its month`() {
        // Checking stops on 17 November; the meal card was imported up to 2 December.
        val card = listOf(mv(d(11, 28), -500), mv(d(12, 2), -500)).map { it.copy(account = Account.MEAL_CARD) }
        val ms = mealsHistory() + card
        assertTrue(tips(input(ms, month = YearMonth.of(2026, 12))).isEmpty())
        val pace = tips(input(ms)).single() as Tip.Pace
        // Measured up to the checking account's last day.
        assertEquals(13, pace.daysLeft)
    }

    @Test
    fun `no tips for a month other than the last one`() {
        assertTrue(tips(input(mealsHistory(), month = YearMonth.of(2026, 10))).isEmpty())
    }

    @Test
    fun `budget warns at 80 and is over at 100 ahead of pace`() {
        val warn = tips(input(mealsWithLast(11000), mapOf(meals to 25000)))
        val warning = warn.single { it is Tip.BudgetWarning }
        assertEquals(Tip.BudgetWarning(meals, 21000, 25000, BudgetLevel.WARN_80, nov), warning)
        assertEquals("budget:1:2026-11:80", warning.key)
        assertEquals(70, warning.priority)

        val over = tips(input(mealsWithLast(16000), mapOf(meals to 25000)))
        assertEquals(listOf(Tip.BudgetWarning::class, Tip.Pace::class), over.map { it::class })
        assertEquals(BudgetLevel.OVER_100, (over.first() as Tip.BudgetWarning).level)
        assertEquals("budget:1:2026-11:100", over.first().key)

        val atLimit = tips(input(mealsWithLast(15000), mapOf(meals to 25000))).first { it is Tip.BudgetWarning }
        assertEquals(BudgetLevel.AT_LIMIT, (atLimit as Tip.BudgetWarning).level)
        assertEquals("budget:1:2026-11:limit", atLimit.key)
        assertEquals(100, atLimit.priority)
    }

    @Test
    fun `budget below 80 percent or with a non positive limit is ignored`() {
        val ms = listOf(mv(d(11, 17), -7900))
        assertTrue(tips(input(ms, mapOf(meals to 10000))).isEmpty())
        assertTrue(tips(input(ms, mapOf(meals to 0))).isEmpty())
    }

    @Test
    fun `dismissed tips disappear and the others stay`() {
        val ms = mealsWithLast(16000)
        val budgets = mapOf(meals to 25000L)
        assertEquals(2, tips(input(ms, budgets)).size)
        val kept = tips(input(ms, budgets, dismissed = setOf("pace:1:2026-11")))
        assertEquals(listOf("budget:1:2026-11:100"), kept.map { it.key })
    }

    private fun recurringMs(): List<Movement> {
        val ms = mutableListOf<Movement>()
        for (m in 8..11) ms += mv(d(m, 5), -799, null, merchant = "SPOTIFY")
        for (m in 9..11) ms += mv(d(m, 6), if (m == 11) -3090 else -3000, null, merchant = "GINASIO")
        return ms
    }

    @Test
    fun `recurring rise and summary`() {
        val states = mapOf("M:SPOTIFY" to RecurringState.CONFIRMED, "M:GINASIO" to RecurringState.CONFIRMED)
        val tips = tips(input(recurringMs(), states = states))
        assertEquals(
            listOf(
                Tip.RecurringRise("M:GINASIO", 3000, 3090, 3, nov),
                Tip.RecurringSummary(2, 799 * 12 + 3000 * 12),
            ),
            tips,
        )
        assertEquals(listOf("rise:M:GINASIO:2026-11", "recurring:2"), tips.map { it.key })
    }

    @Test
    fun `ignored recurring appears nowhere`() {
        val states = mapOf("M:SPOTIFY" to RecurringState.CONFIRMED, "M:GINASIO" to RecurringState.IGNORED)
        val tips = tips(input(recurringMs(), states = states))
        assertEquals(listOf(Tip.RecurringSummary(1, 799 * 12)), tips)
    }

    @Test
    fun `candidates give a rise but no summary`() {
        val tips = tips(input(recurringMs()))
        assertEquals(listOf("rise:M:GINASIO:2026-11"), tips.map { it.key })
    }

    @Test
    fun `small spends need five purchases and a projection`() {
        val prev = listOf(mv(d(10, 3), -300))
        val five = (1..5).map { mv(d(11, it), -300) }
        val tip = tips(input(prev + five)).single()
        assertEquals(Tip.SmallSpendsTip(1500, 3600, nov), tip)
        assertEquals("small:2026-11", tip.key)
        assertTrue(tips(input(prev + five.take(4))).isEmpty())
        assertTrue(tips(input(five)).isEmpty())
    }

    @Test
    fun `betting tip needs betting movements in the month`() {
        val ms = listOf(
            mv(d(10, 3), -1000, null, betting = true),
            mv(d(11, 3), -2000, null, betting = true),
            mv(d(11, 4), 500, null, betting = true),
        )
        val tip = tips(input(ms)).single()
        assertEquals(Tip.Betting(-1500, -2500, nov), tip)
        assertEquals("betting:2026-11", tip.key)
        val none = listOf(mv(d(10, 3), -1000, null, betting = true), mv(d(11, 3), -5, null))
        assertTrue(tips(input(none)).isEmpty())
    }

    private fun fridays() =
        generateSequence(d(11, 27)) { it.minusDays(7) }.take(13).map { mv(it, -5000, null) }.toList()

    @Test
    fun `weekday tip when one day stands out`() {
        val weekday = computeTips(input(fridays() + mv(d(8, 29), -1, null))).filterIsInstance<Tip.Weekday>()
        assertEquals(1, weekday.size)
        assertEquals("weekday:FRIDAY:2026-11", weekday.single().key)
    }

    @Test
    fun `no weekday tip when the others average zero`() {
        assertTrue(computeTips(input(fridays())).filterIsInstance<Tip.Weekday>().isEmpty())
    }

    @Test
    fun `order is by priority then key and stable between calls`() {
        val ms = mealsWithLast(16000) + recurringMs() + mv(d(11, 9), -2000, null, betting = true)
        val states = mapOf("M:SPOTIFY" to RecurringState.CONFIRMED)
        val a = computeTips(input(ms, mapOf(meals to 25000), states))
        val b = computeTips(input(ms.reversed(), mapOf(meals to 25000), states))
        assertEquals(a.map { it.key }, b.map { it.key })
        assertEquals(a.sortedWith(compareByDescending<Tip> { it.priority }.thenBy { it.key }), a)
        assertTrue(a.size >= 5)
    }

    @Test
    fun `a dismissed rise does not come back next month`() {
        val dec = YearMonth.of(2026, 12)
        val states = mapOf("M:GINASIO" to RecurringState.CONFIRMED)
        val ms = recurringMs()
        val novRise = tips(input(ms, states = states)).single { it is Tip.RecurringRise }
        assertEquals(listOf(novRise.key), listOf("rise:M:GINASIO:2026-11"))
        // December, before the December debit: some other movement makes December the current month
        val withDec = ms + mv(d(12, 2), -500, null, merchant = "CAFE")
        val decTips = tips(input(withDec, states = states, month = dec, dismissed = setOf(novRise.key)))
        assertTrue(decTips.none { it is Tip.RecurringRise })
        assertTrue(tips(input(withDec, states = states, month = dec)).none { it is Tip.RecurringRise })
    }

    @Test
    fun `copy keeps the key and the month is part of equality`() {
        val a = Tip.Pace(meals, 1, 2, PaceBasis.AVERAGE, 3, nov)
        assertEquals("pace:1:2026-11", a.copy(spentCents = 5).key)
        assertTrue(a != a.copy(month = YearMonth.of(2026, 12)))
    }

    @Test
    fun `a partial first month gives no pace tip`() {
        val ms = listOf(mv(d(10, 20), -24000), mv(d(11, 17), -30000))
        assertTrue(tips(input(ms)).isEmpty())
    }

    @Test
    fun budgetLevelWarnsFrom80IsAtTheLimitAndOverAboveIt() {
        assertEquals(null, budgetLevel(spentCents = 3_000, limitCents = 3_800))
        assertEquals(BudgetLevel.WARN_80, budgetLevel(spentCents = 3_200, limitCents = 3_800))
        assertEquals(BudgetLevel.WARN_80, budgetLevel(spentCents = 8_000, limitCents = 10_000))
        assertEquals(BudgetLevel.AT_LIMIT, budgetLevel(spentCents = 10_000, limitCents = 10_000))
        assertEquals(BudgetLevel.OVER_100, budgetLevel(spentCents = 10_001, limitCents = 10_000))
        assertEquals(BudgetLevel.OVER_100, budgetLevel(spentCents = 10_050, limitCents = 10_000))
        assertEquals(null, budgetLevel(spentCents = 10_000, limitCents = 0))
        assertEquals(null, budgetLevel(spentCents = -500, limitCents = 1_000))
    }

    @Test
    fun `budgetAlerts lists the categories at 80 percent or more, highest first`() {
        val groceries = 2L
        val transport = 3L
        val ms = listOf(
            mv(d(11, 3), -21000),
            mv(d(10, 3), -99000),
            mv(d(11, 4), -30000, cat = groceries),
            mv(d(11, 5), -7900, cat = transport),
        )
        val budgets = mapOf(meals to 25000L, groceries to 20000L, transport to 10000L, 4L to 5000L, 5L to 0L)
        assertEquals(
            listOf(BudgetAlert(groceries, 150), BudgetAlert(meals, 84)),
            budgetAlerts(ms, budgets, nov),
        )
        assertEquals(emptyList(), budgetAlerts(ms, emptyMap(), nov))
    }

    @Test
    fun `budgetPercent rounds down and needs a positive limit`() {
        assertEquals(84, budgetPercent(21000, 25000))
        assertEquals(79, budgetPercent(7999, 10000))
        assertEquals(-5, budgetPercent(-500, 10000))
        assertEquals(null, budgetPercent(100, 0))
    }
}
