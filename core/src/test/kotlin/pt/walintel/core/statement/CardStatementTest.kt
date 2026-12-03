package pt.walintel.core.statement

import pt.walintel.core.xls.TestXls
import pt.walintel.core.xls.XlsReader
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CardStatementTest {
    private val titles: List<List<String?>> = listOf(
        listOf("Extrato de movimentos"),
        listOf("Cartão refeição"),
    )
    private val header: List<String?> = listOf("Data Operação", "Data Valor", "Descrição", "Montante")

    private fun row(date: String, desc: String, amount: String): List<String?> = listOf(date, date, desc, amount)

    private val pastelaria = row("03-11-2026", "PASTELARIA EXEMPLO", "-3,20 EUR")
    private val load = row("02-11-2026", "CARREGAMENTO", "150,00 EUR")
    private val cantina = row("01-11-2026", "CANTINA EXEMPLO", "-6,50 EUR")

    private fun sheetOf(vararg rows: List<String?>): List<List<String?>> =
        XlsReader.readFirstSheet(TestXls.build(titles + listOf(header) + rows.toList()))

    @Test
    fun parsesCardSheet() {
        val st = parseCardStatement(sheetOf(pastelaria, load, cantina, cantina))
        assertEquals(Account.MEAL_CARD, st.account)
        assertEquals(0, st.invalid.size)
        assertEquals(4, st.rows.size)
        assertTrue(st.rows.all { it.account == Account.MEAL_CARD && it.balanceAfterCents == 0L })
        val first = st.rows[0]
        assertEquals(LocalDate.of(2026, 11, 3), first.bookingDate)
        assertEquals(LocalDate.of(2026, 11, 3), first.valueDate)
        assertEquals("PASTELARIA EXEMPLO", first.description)
        assertEquals(-320L, first.amountCents)
        assertEquals(15_000L, st.rows[1].amountCents)
        assertEquals(listOf(0, 0, 1, 0), st.rows.map { it.occurrence })
        assertEquals(4, st.rows.map { it.key() }.toSet().size)
        assertEquals("MC|2026-11-01|2026-11-01|CANTINAEXEMPLO|-650|1", st.rows[2].key())
    }

    @Test
    fun amountsWithThousandsAndWithoutSuffix() {
        val st = parseCardStatement(
            sheetOf(row("05-11-2026", "CARREGAMENTO", "1.234,56 EUR"), row("04-11-2026", "CANTINA EXEMPLO", "-7,00")),
        )
        assertEquals(listOf(123_456L, -700L), st.rows.map { it.amountCents })
    }

    @Test
    fun occurrenceIsStableWhenNewerRowsAreAdded() {
        val older = parseCardStatement(sheetOf(cantina, cantina))
        val newerCantina = row("01-11-2026", "CANTINA EXEMPLO", "-6,50 EUR")
        val newer = parseCardStatement(sheetOf(pastelaria, newerCantina, cantina, cantina))
        val olderKeys = older.rows.map { it.key() }.toSet()
        val newerKeys = newer.rows.map { it.key() }
        assertTrue(newerKeys.containsAll(olderKeys))
        assertEquals(listOf(0, 2, 1, 0), newer.rows.map { it.occurrence })
    }

    @Test
    fun cardRowsWithBadDateOrAmountAreInvalid() {
        val st = parseCardStatement(
            sheetOf(
                pastelaria,
                row("31-02-2026", "CANTINA EXEMPLO", "-6,50 EUR"),
                row("01-11-2026", "CANTINA EXEMPLO", "seis euros"),
                listOf(null, null, null, null),
                cantina,
            ),
        )
        assertEquals(2, st.rows.size)
        assertEquals(listOf(InvalidReason.DATE, InvalidReason.AMOUNT), st.invalid.map { it.reason })
    }

    @Test
    fun emptyRowsInSheetAreIgnored() {
        val st = parseCardStatement(titles + listOf(header, pastelaria, listOf("", " ", null, ""), load))
        assertEquals(2, st.rows.size)
        assertEquals(0, st.invalid.size)
    }

    @Test
    fun withoutHeaderIsUnknownFormat() {
        assertFailsWith<UnknownFormatException> { parseCardStatement(titles + listOf(pastelaria)) }
        assertFailsWith<UnknownFormatException> { parseCardStatement(emptyList()) }
        val late = List(30) { listOf<String?>("título") } + listOf(header, pastelaria)
        assertFailsWith<UnknownFormatException> { parseCardStatement(late) }
    }
}
