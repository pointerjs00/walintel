package pt.walintel.core.statement

import kotlin.test.Test
import kotlin.test.assertEquals

class DescriptionTest {
    private data class Case(
        val description: String,
        val amountCents: Long,
        val kind: TransactionKind,
        val merchant: String? = null,
        val counterparty: String? = null,
        val code: String? = null,
        val checkRest: Boolean = true,
    )

    private val cases = listOf(
        Case("COMPRA PADARIA AURORA  123456/01", -900, TransactionKind.PURCHASE, "PADARIA AURORA", null, "123456/01"),
        Case("COMPRA UBER    TRIP 123456/01", -720, TransactionKind.PURCHASE, "UBER TRIP", null, "123456/01"),
        Case("COMPRA BAR   DO CAIS 123456/01", -500, TransactionKind.PURCHASE, "BAR DO CAIS", null, "123456/01"),
        Case("COMPRA MBWAY   TEATRO 654321/02", -700, TransactionKind.PURCHASE, "MBWAY TEATRO", null, "654321/02"),
        Case("IPS/R1000000001-FULANO DE TAL", 5000, TransactionKind.TRANSFER_IN, "FULANO DE TAL", "FULANO DE TAL"),
        Case("IPS/R1000000002-Betclic", 1200, TransactionKind.TRANSFER_IN, "BETCLIC", "Betclic"),
        Case("Trf imediata FULANA SILVA", -1000, TransactionKind.TRANSFER_OUT, "FULANA SILVA", "FULANA SILVA"),
        Case("ORDENADOS   -EMPRESA - SERV", 215000, TransactionKind.SALARY, "EMPRESA - SERV", "EMPRESA - SERV"),
        Case("DD-00012345678-Clube Vila", -1500, TransactionKind.DIRECT_DEBIT, "CLUBE VILA", "Clube Vila"),
        Case("DD-1234567-00-CA", -2450, TransactionKind.DIRECT_DEBIT, "CA", "CA"),
        Case("LEVANT ATM 123", -2000, TransactionKind.WITHDRAWAL, checkRest = false),
        Case("DEV ZARA 123456/01", 3450, TransactionKind.REFUND, "ZARA", null, "123456/01"),
        Case("Comissão manutenção", -500, TransactionKind.FEE, checkRest = false),
        Case("MB PAGAMENTO SERV", -3000, TransactionKind.OTHER, "MB PAGAMENTO SERV"),
        // extras
        Case("Transferência   para  Fulano Silva", 2000, TransactionKind.TRANSFER_IN, "PARA FULANO SILVA", "para  Fulano Silva"),
        Case("TRF", -100, TransactionKind.TRANSFER_OUT, "TRF", null),
        Case("COMPRA LOJA SEM CODIGO", -100, TransactionKind.PURCHASE, "LOJA SEM CODIGO", null, null),
    )

    @Test
    fun table() {
        for (c in cases) {
            val r = parseDescription(c.description, c.amountCents)
            assertEquals(c.kind, r.kind, c.description)
            if (c.checkRest) {
                assertEquals(c.merchant, r.merchant, c.description)
                assertEquals(c.counterparty, r.counterparty, c.description)
                assertEquals(c.code, r.code, c.description)
            }
        }
    }
}
