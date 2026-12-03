package pt.walintel.core.importing

import pt.walintel.core.statement.Account
import pt.walintel.core.statement.InvalidReason
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.statement.key
import pt.walintel.core.statement.parseStatement
import pt.walintel.core.testing.defaultCategoryId
import pt.walintel.core.testing.defaultRuleSpecs
import pt.walintel.core.testing.xlsxOf
import pt.walintel.core.xls.TestXls
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ImportPlanTest {
    private val header = listOf(
        "Data Movimento", "Data Valor", "Descrição", "Valor", "Saldo após Movimento", "Tipo",
        "Nome do Ordenante", "NIB/IBAN/Conta do Ordenante", "Nome do Beneficiário",
        "Descritivo1", "Descritivo2", "Referência",
    )

    private fun line(date: String, desc: String, amount: String, balance: String): List<String?> =
        listOf(date, date, desc, amount, balance, null, null, null, null, null, null, null)

    private val r1 = line("29/11/2026", "COMPRA CONTINENTE BAIXA 123456/01", "-32,00 €", "1.168,00 €")
    private val r2 = line("28/11/2026", "IPS/R123-FULANO DE TAL", "50,00 €", "1.200,00 €")
    private val r3 = line("28/11/2026", "COMPRA UBER    EATS 123456/01", "-30,00 €", "1.150,00 €")

    private fun statement(vararg rows: List<String?>) = parseStatement(listOf(header) + rows)

    @Test
    fun plansAndCategorizes() {
        val plan = planImport(statement(r1, r2, r3), emptySet(), defaultRuleSpecs())
        assertEquals(3, plan.newRows.size)
        assertEquals(2, plan.categorized)
        assertEquals(0, plan.duplicates)
        assertEquals(defaultCategoryId("groceries"), plan.newRows[0].categoryId)
        assertEquals(defaultCategoryId("meals"), plan.newRows[2].categoryId)
    }

    @Test
    fun repeatedRowsInFileCountAsDuplicates() {
        val plan = planImport(statement(r1, r1, r2), emptySet(), defaultRuleSpecs())
        assertEquals(2, plan.newRows.size)
        assertEquals(1, plan.duplicates)
    }

    @Test
    fun existingKeysAreSkipped() {
        val st = statement(r1, r2, r3)
        val plan = planImport(st, setOf(st.rows[0].key()), defaultRuleSpecs())
        assertEquals(2, plan.newRows.size)
        assertEquals(1, plan.duplicates)
    }

    @Test
    fun oldAndNewFormatShareKey() {
        val old = listOf("29/11/2026", "29/11/2026", "IPS/R9-IN?S EXEMPLO", "-32,00 €", "1.168,00 €", "Débito")
        val new = line("29/11/2026", "IPS/R9-INÊS EXEMPLO", "-32,00 €", "1.168,00 €")
        val oldKey = parseStatement(listOf(old)).rows.single().key()
        val newKey = statement(new).rows.single().key()
        assertEquals(oldKey, newKey)
        val plan = planImport(statement(new), setOf(oldKey), defaultRuleSpecs())
        assertEquals(0, plan.newRows.size)
        assertEquals(1, plan.duplicates)
    }

    @Test
    fun invalidRowsAreReportedAndOthersPlanned() {
        val bad = line("29/11/2026", "COMPRA X", "abc", "1,00 €")
        val plan = planImport(statement(r1, bad, r2), emptySet(), defaultRuleSpecs())
        assertEquals(2, plan.newRows.size)
        assertEquals(1, plan.invalid.size)
        assertEquals(InvalidReason.AMOUNT, plan.invalid.single().reason)
    }

    private fun errorOf(bytes: ByteArray) = assertFailsWith<ImportException> { readStatement(bytes) }.error

    @Test
    fun readStatementMapsErrors() {
        assertEquals(ImportError.NOT_SPREADSHEET, errorOf("olá".toByteArray()))
        assertEquals(
            ImportError.UNKNOWN_FORMAT,
            errorOf(xlsxOf(listOf(listOf("Nome", "Idade"), listOf("Ana", "30")))),
        )
        assertEquals(ImportError.EMPTY, errorOf(xlsxOf(listOf(header))))
        val bad = line("29/11/2026", "COMPRA X", "abc", "1,00 €")
        assertEquals(ImportError.NOTHING_READABLE, errorOf(xlsxOf(listOf(header, bad, bad))))
    }

    @Test
    fun readStatementReadsValidFile() {
        val st = readStatement(xlsxOf(listOf(header, r1, r2)))
        assertEquals(2, st.rows.size)
        assertEquals(0, st.invalid.size)
    }

    @Test
    fun checkingKeyUnchanged() {
        val row = statement(r1).rows.single()
        assertEquals(Account.CHECKING, row.account)
        assertEquals("2026-11-29|2026-11-29|COMPRACONTINENTEBAIXA12345601|-3200|116800", row.key())
    }

    private val cardHeader = listOf("Data Operação", "Data Valor", "Descrição", "Montante")

    private fun cardFile(vararg rows: List<String?>): ByteArray =
        TestXls.build(listOf(listOf("Movimentos do cartão"), cardHeader) + rows.toList())

    @Test
    fun cardXlsParsesAsMealCard() {
        val st = readStatement(cardFile(listOf("03-11-2026", "03-11-2026", "PASTELARIA EXEMPLO", "-3,20 EUR")))
        assertEquals(Account.MEAL_CARD, st.account)
        assertEquals(Account.MEAL_CARD, st.rows.single().account)
    }

    @Test
    fun unknownXlsIsUnknownFormat() {
        val bytes = TestXls.build(listOf(listOf("Nome", "Idade"), listOf("Ana", "30")))
        assertEquals(ImportError.UNKNOWN_FORMAT, errorOf(bytes))
    }

    @Test
    fun cardXlsWithoutRowsIsEmpty() {
        assertEquals(ImportError.EMPTY, errorOf(cardFile()))
    }

    @Test
    fun xlsxStillParsesAsChecking() {
        val st = readStatement(xlsxOf(listOf(header, r1, r2)))
        assertEquals(Account.CHECKING, st.account)
        assertEquals(listOf(Account.CHECKING, Account.CHECKING), st.rows.map { it.account })
    }

    @Test
    fun garbageIsNotSpreadsheet() {
        assertEquals(ImportError.NOT_SPREADSHEET, errorOf("olá".toByteArray()))
        assertEquals(ImportError.NOT_SPREADSHEET, errorOf(ByteArray(0)))
        val card = cardFile(listOf("03-11-2026", "03-11-2026", "PASTELARIA EXEMPLO", "-3,20 EUR"))
        assertEquals(ImportError.NOT_SPREADSHEET, errorOf(card.copyOf(600)))
        assertEquals(ImportError.NOT_SPREADSHEET, errorOf(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 1, 2, 3)))
    }

    @Test
    fun cardPlanKinds() {
        val st = readStatement(
            cardFile(
                listOf("03-11-2026", "03-11-2026", "Pastelaria  Exemplo", "-3,20 EUR"),
                listOf("02-11-2026", "02-11-2026", "CARREGAMENTO CARTÃO", "150,00 EUR"),
            ),
        )
        val plan = planImport(st, emptySet(), defaultRuleSpecs())
        assertEquals(2, plan.newRows.size)
        val (purchase, load) = plan.newRows
        assertEquals(TransactionKind.PURCHASE, purchase.parsed.kind)
        assertEquals("PASTELARIA EXEMPLO", purchase.parsed.merchant)
        assertNull(purchase.parsed.counterparty)
        assertNull(purchase.parsed.code)
        assertEquals(TransactionKind.MEAL_CARD_LOAD, load.parsed.kind)
        assertEquals("CARREGAMENTO CARTAO", load.parsed.merchant)
        assertNull(load.parsed.counterparty)
        assertNull(load.parsed.code)
        assertEquals("MC|2026-11-03|2026-11-03|PASTELARIAEXEMPLO|-320|0", purchase.key)
    }
}
