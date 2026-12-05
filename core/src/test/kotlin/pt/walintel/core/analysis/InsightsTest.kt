package pt.walintel.core.analysis

import pt.walintel.core.rules.CategoryType
import pt.walintel.core.statement.TransactionKind
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InsightsTest {
    private var nextId = 1L
    private val nov = YearMonth.of(2026, 11)

    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)

    private fun mv(
        date: LocalDate,
        amount: Long,
        cat: Long? = null,
        type: CategoryType? = null,
        kind: TransactionKind = TransactionKind.PURCHASE,
        merchant: String = "SHOP",
        counterparty: String? = null,
        betting: Boolean = false,
    ) = Movement(nextId++, date, 0, amount, 0, cat, type, betting, kind, merchant, counterparty)

    private fun exp(date: LocalDate, amount: Long, merchant: String = "SHOP", cat: Long = 1) =
        mv(date, amount, cat, CategoryType.EXPENSE, merchant = merchant)

    // topMerchants

    @Test
    fun `topMerchants groups by key and orders by total`() {
        val ms = listOf(
            exp(d(2026, 11, 2), -1000, "PINGO DOCE"),
            exp(d(2026, 11, 5), -2000, "PINGO DOCE"),
            exp(d(2026, 11, 9), -300, "PINGO DOCE"),
            exp(d(2026, 11, 10), -720, "UBER TRIP"),
            mv(d(2026, 11, 11), -5000, kind = TransactionKind.TRANSFER_OUT, merchant = "IPS", counterparty = "Fulano"),
            mv(d(2026, 11, 12), 3450, merchant = "DEV ZARA", kind = TransactionKind.REFUND),
            exp(d(2026, 10, 12), -9999, "OUTRO"),
        )
        assertEquals(
            listOf(
                MerchantTotal("C:FULANO", 5000, 1, 5000),
                MerchantTotal("M:PINGO DOCE", 3300, 3, 1100),
                MerchantTotal("M:UBER TRIP", 720, 1, 720),
            ),
            topMerchants(ms, nov),
        )
        assertEquals(2, topMerchants(ms, nov, n = 2).size)
    }

    @Test
    fun `topMerchantsIn ignores merchants of other categories`() {
        val ms = listOf(
            exp(d(2026, 11, 2), -1000, "MERCEARIA DO BAIRRO", cat = 1),
            exp(d(2026, 11, 3), -9000, "LOJA EXEMPLO", cat = 2),
            exp(d(2026, 11, 4), -400, "MERCEARIA DO BAIRRO", cat = 1),
        )
        assertEquals(listOf(MerchantTotal("M:MERCEARIA DO BAIRRO", 1400, 2, 700)), topMerchantsIn(ms, 1, nov))
    }

    @Test
    fun `topMerchants and smallSpends count only the own share`() {
        // 50 € at the shop, 30 € of it someone else's; and 4 € more of the user's own.
        val shared = exp(d(2026, 11, 2), ownAmountCents(-50_00, 7, 30_00), "PINGO DOCE").copy(fullAmountCents = -50_00)
        val ms = listOf(shared, exp(d(2026, 11, 3), -4_00, "PINGO DOCE"))
        assertEquals(listOf(MerchantTotal("M:PINGO DOCE", 24_00, 2, 12_00)), topMerchants(ms, nov))
        assertEquals(24_00, smallSpends(ms, nov, 25_00).totalCents)
    }

    // smallSpends

    @Test
    fun `smallSpends counts purchases up to the limit`() {
        val ms = listOf(-300L, -450, -500, -501, -120).map { mv(d(2026, 11, 3), it) } +
            mv(d(2026, 11, 3), -100, kind = TransactionKind.TRANSFER_OUT) +
            mv(d(2026, 11, 3), 100) +
            // Purchases that are not spending: in an income or neutral category, or a credit.
            mv(d(2026, 11, 3), -200, 7, CategoryType.INCOME) +
            mv(d(2026, 11, 3), -200, 8, CategoryType.NEUTRAL) +
            mv(d(2026, 11, 3), 300, 1, CategoryType.EXPENSE)
        val s = smallSpends(ms, nov)
        assertEquals(4, s.count)
        assertEquals(1370, s.totalCents)
        assertNull(s.annualProjectionCents)
    }

    @Test
    fun `smallSpends projects the average of up to three previous months`() {
        val ms = listOf(
            mv(d(2026, 11, 3), -100),
            mv(d(2026, 10, 3), -1000),
            mv(d(2026, 9, 3), -2000),
            mv(d(2026, 8, 3), -3000),
            mv(d(2026, 7, 3), -9000),
        )
        assertEquals(24000L, smallSpends(ms, nov, limitCents = 5000).annualProjectionCents)
    }

    // detectRecurring

    @Test
    fun `detectRecurring finds fixed costs and rejects the rest`() {
        val ms = mutableListOf<Movement>()
        for (m in 6..11) ms += mv(d(2026, m, 5), -799, merchant = "SPOTIFY")
        ms += mv(d(2026, 9, 6), -3000, merchant = "GINASIO")
        ms += mv(d(2026, 10, 6), -3000, merchant = "GINASIO")
        ms += mv(d(2026, 11, 6), -3090, merchant = "GINASIO")
        ms += mv(d(2026, 10, 7), -2450, kind = TransactionKind.DIRECT_DEBIT, merchant = "CA")
        ms += mv(d(2026, 11, 7), -2450, kind = TransactionKind.DIRECT_DEBIT, merchant = "CA")
        for (m in 9..11) ms += mv(d(2026, m, 8), -1000, merchant = "CONTINENTE")
        ms += mv(d(2026, 10, 9), -1000, merchant = "CONTINENTE")
        ms += mv(d(2026, 9, 10), -5000, merchant = "ZARA")
        ms += mv(d(2026, 10, 10), -2000, merchant = "ZARA")
        ms += mv(d(2026, 11, 10), -5000, merchant = "ZARA")
        ms += mv(d(2026, 10, 11), -1599, merchant = "NETFLIX")
        ms += mv(d(2026, 11, 11), -1599, merchant = "NETFLIX")

        val r = detectRecurring(ms, nov)
        assertEquals(listOf("M:GINASIO", "M:CA", "M:SPOTIFY"), r.map { it.key })
        assertEquals(Recurring("M:SPOTIFY", 799, 9588, 799, 799, null, 6, nov), r.first { it.key == "M:SPOTIFY" })
        val gym = r.first { it.key == "M:GINASIO" }
        assertEquals(3, gym.risePercent)
        assertEquals(3000, gym.monthlyCents)
        assertEquals(3090, gym.lastCents)
        assertEquals(3000L, gym.previousCents)
        assertEquals(2450, r.first { it.key == "M:CA" }.monthlyCents)
    }

    @Test
    fun `detectRecurring ignores months outside the window and needs consecutive debits`() {
        val ms = listOf(
            mv(d(2026, 4, 5), -500, merchant = "OLD"),
            mv(d(2026, 5, 5), -500, merchant = "OLD"),
            mv(d(2026, 6, 5), -500, merchant = "OLD"),
            mv(d(2026, 8, 7), -2450, kind = TransactionKind.DIRECT_DEBIT, merchant = "CA"),
            mv(d(2026, 11, 7), -2450, kind = TransactionKind.DIRECT_DEBIT, merchant = "CA"),
        )
        assertTrue(detectRecurring(ms, nov).isEmpty())
    }

    @Test
    fun `detectRecurring drops fixed costs that stopped`() {
        val stopped = (6..9).map { mv(d(2026, it, 5), -799, merchant = "SPOTIFY") }
        assertTrue(detectRecurring(stopped, nov).isEmpty())
        val running = (6..10).map { mv(d(2026, it, 5), -799, merchant = "SPOTIFY") }
        assertEquals(listOf("M:SPOTIFY"), detectRecurring(running, nov).map { it.key })
    }

    // betting

    @Test
    fun `bettingBalance by month and all time`() {
        val ms = listOf(
            mv(d(2026, 11, 1), -2000, betting = true),
            mv(d(2026, 11, 2), -1000, betting = true),
            mv(d(2026, 11, 3), 1500, betting = true),
            mv(d(2026, 11, 4), -7000),
            mv(d(2026, 10, 4), -500, betting = true),
        )
        val b = bettingBalance(ms, nov)
        assertEquals(BettingBalance(3000, 1500), b)
        assertEquals(-1500, b.netCents)
        assertEquals(-2000, bettingBalance(ms, null).netCents)
    }

    // refunds

    @Test
    fun `refundCandidates are earlier debits ordered by distance`() {
        val credit = mv(d(2026, 11, 20), 6000)
        val a = exp(d(2026, 11, 18), -8000)
        val b = exp(d(2026, 11, 21), -500)
        val c = exp(d(2026, 10, 25), -2000)
        val e = exp(d(2026, 10, 15), -3000)
        val income = mv(d(2026, 11, 19), -100, 9, CategoryType.INCOME)
        val ms = listOf(a, b, c, e, income, credit)
        assertEquals(listOf(a, c), refundCandidates(credit, ms))
        assertEquals(listOf(a), refundCandidates(credit, ms, limit = 1))
    }

    @Test
    fun `yourShareCents subtracts linked credits`() {
        val expense = exp(d(2026, 11, 18), -8000)
        assertEquals(2000, yourShareCents(expense, listOf(mv(d(2026, 11, 20), 6000))))
        assertEquals(8000, yourShareCents(expense, emptyList()))
    }

    // recap

    @Test
    fun `monthRecap finds the biggest rise and the top category`() {
        val ms = listOf(
            mv(d(2026, 10, 3), -20000, 1, CategoryType.EXPENSE),
            mv(d(2026, 11, 3), -27600, 1, CategoryType.EXPENSE),
            mv(d(2026, 10, 4), -500, 2, CategoryType.EXPENSE),
            mv(d(2026, 11, 4), -5000, 2, CategoryType.EXPENSE),
            mv(d(2026, 11, 5), 100000, 3, CategoryType.INCOME),
        )
        val r = monthRecap(ms, nov, d(2026, 11, 28))
        assertEquals(Pair(1L, 38), r.biggestRise)
        assertEquals(1L, r.topCategory)
        assertEquals(100000, r.inCents)
        assertEquals(32600, r.outCents)
        assertEquals(67400, r.savedCents)
        assertTrue(r.needsImport)
        assertEquals(false, monthRecap(ms, nov, d(2026, 11, 29)).needsImport)
        assertTrue(monthRecap(ms, nov, null).needsImport)
    }

    @Test
    fun `monthRecap has no rise when the previous month is not comparable`() {
        // October starts on the 20th: the history begins partway through it.
        val ms = listOf(
            mv(d(2026, 10, 20), -2000, 1, CategoryType.EXPENSE),
            mv(d(2026, 11, 3), -27600, 1, CategoryType.EXPENSE),
        )
        assertNull(monthRecap(ms, nov, d(2026, 11, 30)).biggestRise)
        assertEquals(1L, monthRecap(ms, nov, d(2026, 11, 30)).topCategory)
    }

    @Test
    fun `monthRecap has no rise or top category without data`() {
        val r = monthRecap(emptyList(), nov, null)
        assertNull(r.biggestRise)
        assertNull(r.topCategory)
    }
}
