package pt.walintel.core.format

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

class FormatTest {
    @Test
    fun formatsEuros() {
        assertEquals("-1.234,56 €", formatEuros(-123456))
        assertEquals("0,00 €", formatEuros(0))
        assertEquals("-0,25 €", formatEuros(-25))
        assertEquals("1.234.567,89 €", formatEuros(123456789))
        assertEquals("+2.150,00 €", formatEuros(215000, signed = true))
        assertEquals("-9,00 €", formatEuros(-900, signed = true))
    }

    @Test
    fun formatsMonthYearAndShortDay() {
        assertEquals("Dezembro 2026", formatMonthYear(YearMonth.of(2026, 12)))
        assertEquals("29 nov", formatShortDay(LocalDate.of(2026, 11, 29)))
        // With a reference day: the year shows only when it is another year.
        assertEquals("29 nov", formatShortDay(LocalDate.of(2026, 11, 29), today = LocalDate.of(2026, 12, 2)))
        assertEquals("14 ago 2025", formatShortDay(LocalDate.of(2025, 8, 14), today = LocalDate.of(2026, 12, 2)))
    }

    @Test
    fun formatsRelativeDay() {
        val today = LocalDate.of(2026, 11, 29)
        assertEquals("Hoje", formatRelativeDay(LocalDate.of(2026, 11, 29), today))
        assertEquals("Ontem", formatRelativeDay(LocalDate.of(2026, 11, 28), today))
        assertEquals("qua, 25 nov", formatRelativeDay(LocalDate.of(2026, 11, 25), today))
        assertEquals("qui, 14 ago 2025", formatRelativeDay(LocalDate.of(2025, 8, 14), today))
    }

    @Test
    fun formatsShortWeekdayAndMonth() {
        assertEquals("seg", formatShortWeekday(DayOfWeek.MONDAY))
        assertEquals("sáb", formatShortWeekday(DayOfWeek.SATURDAY))
        assertEquals("dom", formatShortWeekday(DayOfWeek.SUNDAY))
        assertEquals("jan", formatShortMonth(YearMonth.of(2026, 1)))
        assertEquals("dez", formatShortMonth(YearMonth.of(2026, 12)))
    }

    @Test
    fun titleCasesMerchantNames() {
        assertEquals("Pingo Doce M", titleCase("PINGO DOCE M"))
        assertEquals("CP Comboios", titleCase("CP COMBOIOS"))
        assertEquals("Fulano de Tal", titleCase("FULANO DE TAL"))
        assertEquals("LJ90210 Port", titleCase("LJ90210 PORT"))
    }

    @Test
    fun formatsLowercaseMonthNameAndLongWeekday() {
        assertEquals("outubro", formatMonthName(YearMonth.of(2026, 10)))
        assertEquals("março", formatMonthName(YearMonth.of(2026, 3)))
        assertEquals("segunda-feira", formatWeekday(DayOfWeek.MONDAY))
        assertEquals("sexta-feira", formatWeekday(DayOfWeek.FRIDAY))
        assertEquals("sábado", formatWeekday(DayOfWeek.SATURDAY))
        assertEquals("domingo", formatWeekday(DayOfWeek.SUNDAY))
    }

    @Test
    fun formatsFactorsWithOneDecimalAtMost() {
        assertEquals("2,1", formatFactor(2.13))
        assertEquals("1,9", formatFactor(1.85))
        assertEquals("2", formatFactor(2.0))
        assertEquals("3", formatFactor(2.96))
    }

    @Test
    fun parsesWhatTheUserTypesAsEuros() {
        assertEquals(25000L, parseEuroInput("250"))
        assertEquals(25050L, parseEuroInput("250,5"))
        assertEquals(125000L, parseEuroInput("1.250,00"))
        assertEquals(125000L, parseEuroInput("1.250"))
        assertEquals(1250L, parseEuroInput("12.5"))
        assertEquals(25000L, parseEuroInput(" 250 € "))
        assertEquals(null, parseEuroInput(""))
        assertEquals(null, parseEuroInput("abc"))
        assertEquals(null, parseEuroInput("1,2,3"))
        // More than cents is refused, not rounded.
        assertEquals(null, parseEuroInput("12,345"))
        assertEquals(null, parseEuroInput("12.345.6"))
        assertEquals(null, parseEuroInput("2.555,555"))
        assertEquals(1234L, parseEuroInput("12,34"))
    }

    @Test
    fun formatsAnAmountForEditing() {
        assertEquals("250", formatEuroInput(25000))
        assertEquals("250,50", formatEuroInput(25050))
        assertEquals("1250,05", formatEuroInput(125005))
    }
}
