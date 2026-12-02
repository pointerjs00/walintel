package pt.walintel.core.statement

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StatementTest {
    private val accentedHeader = listOf(
        "Data Movimento", "Data Valor", "Descrição", "Valor", "Saldo após Movimento", "Tipo",
        "Nome do Ordenante", "NIB/IBAN/Conta do Ordenante", "Nome do Beneficiário",
        "Descritivo1", "Descritivo2", "Referência",
    )
    private val plainHeader = listOf(
        "DATA MOVIMENTO", "DATA VALOR", "DESCRICAO", "VALOR", "SALDO APOS MOVIMENTO", "TIPO",
        "NOME DO ORDENANTE", "NIB/IBAN/CONTA DO ORDENANTE", "NOME DO BENEFICIARIO",
        "DESCRITIVO1", "DESCRITIVO2", "REFERENCIA",
    )
    private val dataRow: List<String?> = listOf(
        "29/11/2026", "29/11/2026", "COMPRA CONTINENTE BAIXA 123456/01", "-32,00 €", "1.168,00 €",
        "Débito", null, null, null, null, null, null,
    )

    private fun withCell(i: Int, v: String): List<String?> = dataRow.toMutableList().apply { this[i] = v }

    @Test
    fun amounts() {
        assertEquals(-900L, parseAmountCents("-9,00 €"))
        assertEquals(1234567L, parseAmountCents("12.345,67 €"))
        assertEquals(215000L, parseAmountCents("2.150,00 €"))
        assertEquals(-25L, parseAmountCents("-0,25 €"))
        assertEquals(100000L, parseAmountCents("1.000 €"))
        assertEquals(-123450L, parseAmountCents("-1234.5"))
        assertEquals(-900L, parseAmountCents("-9,00\u00A0€"))
        assertEquals(1L, parseAmountCents("0.005"))
        assertEquals(-1L, parseAmountCents("-0.005"))
        assertEquals(123456L, parseAmountCents("1 234,56 €"))
        assertEquals(123456L, parseAmountCents("1 234,56 €"))
        assertNull(parseAmountCents("1,234.56"))
        assertNull(parseAmountCents("12.5 €"))
        assertNull(parseAmountCents("1.23,45 €"))
        assertNull(parseAmountCents("1E999999999"))
        assertNull(parseAmountCents("1E5"))
        assertNull(parseAmountCents("9".repeat(40)))
        assertNull(parseAmountCents("abc"))
        assertNull(parseAmountCents(null))
        assertNull(parseAmountCents("  "))
    }

    @Test
    fun dates() {
        assertEquals(LocalDate.of(2026, 11, 29), parseDate("29/11/2026"))
        assertEquals(LocalDate.of(2026, 11, 29), parseDate("2026-11-29"))
        assertEquals(LocalDate.of(2026, 11, 29), parseDate("46355"))
        assertEquals(LocalDate.of(2026, 11, 29), parseDate(" 29/11/2026\u00A0"))
        assertNull(parseDate("20261129"))
        assertNull(parseDate("5"))
        assertNull(parseDate("9".repeat(40)))
        assertNull(parseDate("31/02/2026"))
        assertNull(parseDate("abc"))
        assertNull(parseDate(null))
    }

    @Test
    fun parsesTwelveColumnFormatWithAccentedHeader() {
        val parsed = parseStatement(listOf(accentedHeader, dataRow))
        assertEquals(0, parsed.invalid.size)
        val row = parsed.rows.single()
        assertEquals(-3200L, row.amountCents)
        assertEquals(116800L, row.balanceAfterCents)
        assertEquals(2, row.sheetRow)
        assertEquals(LocalDate.of(2026, 11, 29), row.bookingDate)
        assertEquals("COMPRA CONTINENTE BAIXA 123456/01", row.description)
        assertNull(row.ordererName)
    }

    @Test
    fun parsesPlainHeaderAndOptionalColumns() {
        val full = dataRow.toMutableList().apply {
            this[6] = " FULANO DE TAL "; this[7] = "PT50000"; this[8] = "BELTRANO"
            this[9] = "D1"; this[10] = "D2"; this[11] = "REF1"
        }
        val row = parseStatement(listOf(plainHeader, full)).rows.single()
        assertEquals("FULANO DE TAL", row.ordererName)
        assertEquals("PT50000", row.ordererAccount)
        assertEquals("BELTRANO", row.beneficiaryName)
        assertEquals("D1", row.descriptor1)
        assertEquals("D2", row.descriptor2)
        assertEquals("REF1", row.reference)
    }

    @Test
    fun parsesOldSixColumnFormatWithoutHeader() {
        val old = listOf("29/11/2026", "29/11/2026", "COMPRA X", "-9,00 €", "100,00 €", "Débito")
        val row = parseStatement(listOf(old)).rows.single()
        assertEquals(1, row.sheetRow)
        assertEquals(-900L, row.amountCents)
        assertNull(row.reference)
    }

    @Test
    fun missingValueDateFallsBackToBookingDate() {
        val header = listOf("Data Movimento", "Descrição", "Valor", "Saldo após Movimento")
        val row = parseStatement(listOf(header, listOf("29/11/2026", "X", "1,00 €", "2,00 €"))).rows.single()
        assertEquals(row.bookingDate, row.valueDate)
    }

    @Test
    fun unreadableCellsGoToInvalid() {
        val parsed = parseStatement(
            listOf(accentedHeader, withCell(3, "abc"), dataRow, withCell(0, "xx"), withCell(4, "?")),
        )
        assertEquals(1, parsed.rows.size)
        assertEquals(
            listOf(
                InvalidRow(2, InvalidReason.AMOUNT, "abc"),
                InvalidRow(4, InvalidReason.DATE, "xx"),
                InvalidRow(5, InvalidReason.BALANCE, "?"),
            ),
            parsed.invalid,
        )
    }

    @Test
    fun blankRowsAreIgnoredAndHeaderOnlyIsEmpty() {
        val parsed = parseStatement(listOf(accentedHeader, listOf(null, " ", "\u00A0")))
        assertTrue(parsed.rows.isEmpty())
        assertTrue(parsed.invalid.isEmpty())
        val headerOnly = parseStatement(listOf(accentedHeader))
        assertTrue(headerOnly.rows.isEmpty() && headerOnly.invalid.isEmpty())
    }

    @Test
    fun unknownFormatThrows() {
        assertFailsWith<UnknownFormatException> {
            parseStatement(listOf(listOf("Nome", "Idade"), listOf("Ana", "30")))
        }
        assertFailsWith<UnknownFormatException> { parseStatement(emptyList()) }
    }

    @Test
    fun rawNumericCellsAndSerialDatesInsideParseStatement() {
        val row = parseStatement(
            listOf(accentedHeader, listOf("46355", "46355", "X", "-9", "100", "Débito")),
        ).rows.single()
        assertEquals(LocalDate.of(2026, 11, 29), row.bookingDate)
        assertEquals(-900L, row.amountCents)
        assertEquals(10000L, row.balanceAfterCents)
    }

    @Test
    fun invalidValueDateIsReported() {
        val parsed = parseStatement(listOf(accentedHeader, withCell(1, "zz")))
        assertEquals(listOf(InvalidRow(2, InvalidReason.DATE, "zz")), parsed.invalid)
        assertTrue(parsed.rows.isEmpty())
    }

    @Test
    fun headersInDifferentOrderMapByName() {
        val header = listOf("Valor", "Descrição", "Saldo após Movimento", "Data Valor", "Data Movimento")
        val row = parseStatement(
            listOf(header, listOf("-1,00 €", "DESC", "5,00 €", "02/01/2026", "01/01/2026")),
        ).rows.single()
        assertEquals(-100L, row.amountCents)
        assertEquals("DESC", row.description)
        assertEquals(500L, row.balanceAfterCents)
        assertEquals(LocalDate.of(2026, 1, 1), row.bookingDate)
        assertEquals(LocalDate.of(2026, 1, 2), row.valueDate)
    }

    @Test
    fun sameMovementInOldAndNewFormatHasSameKey() {
        val old = listOf("29/11/2026", "29/11/2026", "IPS/R1-IN?S EXEMPLO", "-32,00 €", "1.168,00 €", "Débito")
        val oldRow = parseStatement(listOf(old)).rows.single()
        val newRow = parseStatement(listOf(accentedHeader, withCell(2, "IPS/R1-INÊS EXEMPLO"))).rows.single()
        assertEquals(oldRow.key(), newRow.key())
    }

    @Test
    fun keyChangesWithBalanceButNotWithAccentLoss() {
        fun row(r: List<String?>) = parseStatement(listOf(accentedHeader, r)).rows.single()
        val a = row(withCell(2, "IPS/R1-INÊS EXEMPLO"))
        val b = row(withCell(2, "IPS/R1-IN?S EXEMPLO"))
        val c = row(withCell(2, "IPS/R1-INÊS EXEMPLO").toMutableList().apply { this[4] = "1.000,00 €" })
        assertEquals(a.key(), b.key())
        assertNotEquals(a.key(), c.key())
    }
}
