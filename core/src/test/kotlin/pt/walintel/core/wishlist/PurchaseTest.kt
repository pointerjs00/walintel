package pt.walintel.core.wishlist

import pt.walintel.core.analysis.Movement
import pt.walintel.core.statement.TransactionKind
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PurchaseTest {
    private val day = LocalDate.of(2026, 3, 10)
    private val pcdiga = "https://www.pcdiga.com/teclado-exemplo-k1"
    private var next = 1L
    private fun debit(daysLater: Long, cents: Long, merchant: String) =
        Movement(next++, day.plusDays(daysLater), 0, -cents, 0, null, null, false, TransactionKind.PURCHASE, merchant, null)

    @Test
    fun findsWithinRange() {
        val m = debit(3, 9800, "PCDIGA LISBOA")
        assertEquals(m, findPurchase(listOf(m), "PCDiga", pcdiga, 9999, day))
    }

    @Test
    fun rejects() {
        assertNull(findPurchase(listOf(debit(3, 12000, "PCDIGA LISBOA")), "PCDiga", pcdiga, 9999, day))
        assertNull(findPurchase(listOf(debit(15, 9800, "PCDIGA LISBOA")), "PCDiga", pcdiga, 9999, day))
        assertNull(findPurchase(listOf(debit(3, 9800, "OUTRA LOJA")), "PCDiga", pcdiga, 9999, day))
    }

    @Test
    fun windowIsSevenDaysBeforeToFourteenAfter() {
        for ((days, found) in listOf(-7L to true, -8L to false, 14L to true, 15L to false, 0L to true)) {
            val m = debit(days, 9800, "PCDIGA LISBOA")
            assertEquals(if (found) m else null, findPurchase(listOf(m), "PCDiga", pcdiga, 9999, day), "dia $days")
        }
    }

    @Test
    fun sameAmountTakesTheEarliestDay() {
        val before = debit(-3, 9800, "PCDIGA")
        val after = debit(2, 9800, "PCDIGA")
        assertEquals(before, findPurchase(listOf(after, before), "PCDiga", pcdiga, 9999, day))
    }

    @Test
    fun closestValueWins() {
        val a = debit(1, 9200, "PCDIGA")
        val b = debit(2, 9900, "PCDIGA")
        assertEquals(b, findPurchase(listOf(a, b), "PCDiga", pcdiga, 9999, day))
    }

    @Test
    fun accentedStoreAndDomainStem() {
        val m = debit(2, 5000, "RADIO POPULAR LISBOA")
        assertEquals(m, findPurchase(listOf(m), "Rádio Popular", "https://www.radiopopular.pt/p/1", 5000, day))
        val amazon = debit(2, 5000, "AMAZON EU")
        assertEquals(amazon, findPurchase(listOf(amazon), "Amazon.es", "https://www.amazon.es/dp/X", 5000, day))
    }

    @Test
    fun firstWordDoesNotMatch() {
        val other = debit(2, 5000, "OUTRA LOJA")
        assertNull(findPurchase(listOf(other), "Loja Exemplo", "https://loja-exemplo.pt/k1", 5000, day))
    }

    @Test
    fun nullUrlUsesStoreKeyOnly() {
        val m = debit(2, 5000, "RADIO POPULAR LISBOA")
        assertEquals(m, findPurchase(listOf(m), "Rádio Popular", null, 5000, day))
        assertNull(findPurchase(listOf(debit(2, 5000, "AMAZON EU")), "Amazon.es", null, 5000, day))
    }

    @Test
    fun creditsAreIgnored() {
        val credit = Movement(next++, day.plusDays(3), 0, 9800, 0, null, null, false, TransactionKind.REFUND, "PCDIGA LISBOA", null)
        assertNull(findPurchase(listOf(credit), "PCDiga", pcdiga, 9999, day))
    }
}
