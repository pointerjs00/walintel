package pt.walintel.core.analysis

import kotlin.test.Test
import kotlin.test.assertEquals

class SettleTest {
    @Test
    fun `purchases add the share and payments what was paid`() {
        // Purchases of 30 (the whole amount) and 20 (a share of 35), then a payment of 45.
        val balances = personBalances(
            listOf(
                PersonItem(1, -30_00, null),
                PersonItem(1, -35_00, 20_00),
                PersonItem(1, 45_00, null),
            ),
        )
        assertEquals(listOf(PersonBalance(1, owedCents = 50_00, paidCents = 45_00)), balances)
        assertEquals(5_00, balances.single().balanceCents)
    }

    @Test
    fun `paying too much gives a negative balance`() {
        val balance = personBalances(listOf(PersonItem(2, -10_00, null), PersonItem(2, 15_00, 3_00))).single()
        assertEquals(10_00, balance.owedCents)
        // A payment counts its whole amount, whatever share it carries.
        assertEquals(15_00, balance.paidCents)
        assertEquals(-5_00, balance.balanceCents)
    }

    @Test
    fun `the share is limited to the purchase`() {
        val balance = personBalances(
            listOf(PersonItem(3, -10_00, 25_00), PersonItem(3, -10_00, -5_00), PersonItem(3, -10_00, 0)),
        ).single()
        assertEquals(10_00, balance.owedCents)
    }

    @Test
    fun `ordered by balance, highest first, then by person`() {
        val balances = personBalances(
            listOf(
                PersonItem(5, -10_00, null),
                PersonItem(4, -10_00, null),
                PersonItem(3, 7_00, null),
                PersonItem(6, -40_00, null),
            ),
        )
        assertEquals(listOf(6L, 4L, 5L, 3L), balances.map { it.personId })
        assertEquals(listOf(40_00L, 10_00L, 10_00L, -7_00L), balances.map { it.balanceCents })
    }

    @Test
    fun `nobody without items`() {
        assertEquals(emptyList(), personBalances(emptyList()))
    }
}
