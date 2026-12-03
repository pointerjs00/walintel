package pt.walintel.ui.transactions

import org.junit.Test
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.db.PersonEntity
import pt.walintel.data.testTransaction
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What the detail offers about people, by movement. Invented data. */
class PersonInfoTest {
    private val mae = PersonEntity(id = 1, name = "Mãe")
    private val people = listOf(mae)

    private fun credit(kind: TransactionKind) = testTransaction(amountCents = 2_000).copy(kind = kind)

    @Test
    fun aPurchaseIsOfferedAndThenShowsTheShare() {
        val purchase = testTransaction(amountCents = -5_000)
        assertEquals(PersonInfo.OfferPurchase, personInfo(purchase, null, people))
        assertEquals(
            PersonInfo.Purchase(mae, shareCents = 5_000, amountCents = 5_000),
            personInfo(purchase.copy(personId = 1), null, people),
        )
        // With refunds linked it is not offered: making it someone's would unlink them.
        assertNull(personInfo(purchase, RefundInfo.Split(paidCents = 5_000, receivedCents = 1_000, shareCents = 4_000), people))
        // A share above the purchase counts as the whole purchase.
        assertEquals(
            PersonInfo.Purchase(mae, shareCents = 5_000, amountCents = 5_000),
            personInfo(purchase.copy(personId = 1, personShareCents = 9_000), null, people),
        )
    }

    @Test
    fun onlyOrdinaryUnlinkedCreditsMayBePayments() {
        assertEquals(PersonInfo.OfferPayment, personInfo(credit(TransactionKind.TRANSFER_IN), null, people))
        assertEquals(PersonInfo.OfferPayment, personInfo(credit(TransactionKind.OTHER), RefundInfo.Link, people))
        assertNull(personInfo(credit(TransactionKind.SALARY), null, people))
        assertNull(personInfo(credit(TransactionKind.MEAL_CARD_LOAD), null, people))
        assertNull(personInfo(credit(TransactionKind.TRANSFER_IN), RefundInfo.RefundOf(testTransaction()), people))
        assertEquals(PersonInfo.Payment(mae), personInfo(credit(TransactionKind.TRANSFER_IN).copy(personId = 1), null, people))
    }
}
