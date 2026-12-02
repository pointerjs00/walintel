package pt.walintel.ui.transactions

import org.junit.Test
import pt.walintel.core.statement.TransactionKind
import kotlin.test.assertEquals

class GroupingTest {
    @Test
    fun groupsByDayKeepingOrderAndSummingEachDay() {
        val items = sampleItems().filter { it.transaction.bookingDate >= Today.minusDays(1) }

        val groups = groupByDay(items)

        assertEquals(listOf(Today, Today.minusDays(1)), groups.map { it.day })
        assertEquals(listOf(1L, 2L), groups[0].items.map { it.transaction.id })
        assertEquals(listOf(3L, 4L), groups[1].items.map { it.transaction.id })
        assertEquals(-2_530L, groups[0].totalCents)
        assertEquals(3_760L, groups[1].totalCents)
    }

    @Test
    fun aDayThatComesBackLaterIsMergedIntoItsFirstGroup() {
        val items = sampleItems().filter { it.transaction.bookingDate >= Today.minusDays(1) }
        // Today, yesterday, today again: not sorted.
        val unsorted = listOf(items[0], items[2], items[3], items[1])

        val groups = groupByDay(unsorted)

        assertEquals(listOf(Today, Today.minusDays(1)), groups.map { it.day })
        assertEquals(listOf(1L, 2L), groups[0].items.map { it.transaction.id })
        assertEquals(-2_530L, groups[0].totalCents)
        assertEquals(groups.size, groups.map { it.day }.toSet().size)
    }

    @Test
    fun emptyListHasNoGroups() {
        assertEquals(emptyList(), groupByDay(emptyList()))
    }

    @Test
    fun purchaseShowsTheMerchant() {
        assertEquals("Pingo Doce M", displayName(tx(1, Today, "PINGO DOCE M", -2_350)))
    }

    @Test
    fun transferShowsTheCounterparty() {
        val ips = tx(
            2, Today, "IPS/RXX-FULANO DE TAL", 5_000,
            kind = TransactionKind.TRANSFER_IN,
            counterparty = "Fulano  de Tal",
        )
        assertEquals("Fulano de Tal", displayName(ips))
    }

    @Test
    fun salaryShowsTheCounterparty() {
        val salary = tx(
            3, Today, "ORDENADO EMPRESA", 100_000,
            kind = TransactionKind.SALARY,
            counterparty = "Empresa Fictícia Lda",
        )
        assertEquals("Empresa Ficticia Lda", displayName(salary))
    }

    @Test
    fun transferWithoutCounterpartyFallsBackToTheMerchant() {
        val trf = tx(4, Today, "TRF SEM NOME", -1_000, kind = TransactionKind.TRANSFER_OUT)
        assertEquals("TRF Sem Nome", displayName(trf))
    }

    @Test
    fun directDebitShowsTheMerchant() {
        val dd = tx(5, Today, "CLUBE VILA", -3_500, kind = TransactionKind.DIRECT_DEBIT, counterparty = "CLUBE VILA")
        assertEquals("Clube Vila", displayName(dd))
    }
}
