package pt.walintel.ui.charts

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.walintel.core.analysis.MonthFlow
import pt.walintel.core.analysis.MonthTotal
import pt.walintel.ui.theme.WalIntelTheme
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class ChartsTest {
    @get:Rule
    val compose = createComposeRule()

    private val december = YearMonth.of(2026, 12)

    @Test
    fun paceDescriptionHasDayAndBothAmounts() {
        val current = List(31) { (it + 1) * 1234L }
        val previous = List(30) { (it + 1) * 1000L }
        compose.setContent { WalIntelTheme { PaceChart(current = current, previous = previous, day = 10) } }
        compose.onNodeWithContentDescription(
            "Ritmo do mês: dia 10, gastaste 123,40 €; no mês anterior, 100,00 € até ao mesmo dia.",
        ).assertExists()
    }

    @Test
    fun paceWithoutPreviousLeavesTheComparisonOut() {
        compose.setContent { WalIntelTheme { PaceChart(current = List(31) { 500L }, previous = null, day = 3) } }
        compose.onNodeWithContentDescription("Ritmo do mês: dia 3, gastaste 5,00 €.").assertExists()
    }

    @Test
    fun tappingAMonthBarSelectsIt() {
        val history = listOf(
            MonthFlow(YearMonth.of(2026, 10), inCents = 150000, outCents = 98000),
            MonthFlow(YearMonth.of(2026, 11), inCents = 150000, outCents = 120000),
            MonthFlow(december, inCents = 0, outCents = 45050),
        )
        val selected = mutableListOf<YearMonth>()
        compose.setContent {
            WalIntelTheme { MonthsChart(history = history, selected = december, onSelect = { selected += it }) }
        }
        compose.onNodeWithContentDescription("Últimos 3 meses").assertExists()
        compose.onNodeWithContentDescription("Dezembro 2026: saíram 450,50 €, entraram 0,00 €").assertIsSelected()
        compose.onNodeWithContentDescription("Novembro 2026: saíram 1.200,00 €, entraram 1.500,00 €")
            .assertHasClickAction()
            .performClick()
        assertEquals(listOf(YearMonth.of(2026, 11)), selected)
    }

    @Test
    fun aSingleSeriesReadsEachMonthsTotalAndCanBeLeftUntappable() {
        val totals = listOf(MonthTotal(YearMonth.of(2026, 11), 3_200), MonthTotal(december, 0))
        compose.setContent { WalIntelTheme { MonthsChart(totals = totals, selected = december, color = Color.Red) } }
        compose.onNodeWithContentDescription("Últimos 2 meses").assertExists()
        compose.onNodeWithContentDescription("Novembro 2026: 32,00 €").assertHasNoClickAction()
        compose.onNodeWithContentDescription("Dezembro 2026: 0,00 €").assertIsSelected()
    }

    @Test
    fun balanceDescriptionHasMinimumMaximumAndEnd() {
        val points = listOf(
            LocalDate.of(2026, 11, 1) to 120000L,
            LocalDate.of(2026, 11, 2) to 250000L,
            LocalDate.of(2026, 11, 3) to -5000L,
            LocalDate.of(2026, 11, 4) to 80000L,
        )
        compose.setContent { WalIntelTheme { BalanceChart(points = points) } }
        compose.onNodeWithContentDescription(
            "Saldo de 1 nov a 4 nov: mínimo -50,00 € a 3 nov, máximo 2.500,00 € a 2 nov, no fim 800,00 €.",
        ).assertExists()
    }

    @Test
    fun weekdayDescriptionHasEveryAverageAndThePeak() {
        val averages = DayOfWeek.entries.associateWith { 1000L }.toMutableMap()
        averages[DayOfWeek.FRIDAY] = 4550L
        compose.setContent { WalIntelTheme { WeekdayChart(averages = averages, peak = DayOfWeek.FRIDAY) } }
        compose.onNodeWithContentDescription(
            "Média por dia da semana: seg 10,00 €, ter 10,00 €, qua 10,00 €, qui 10,00 €, sex 45,50 €, " +
                "sáb 10,00 €, dom 10,00 €. O dia mais caro é sex.",
        ).assertExists()
    }

    @Test
    fun tappingADayCallsOnDay() {
        val days = mutableListOf<LocalDate>()
        val spend = mapOf(LocalDate.of(2026, 12, 3) to 1250L, LocalDate.of(2026, 12, 4) to -300L)
        compose.setContent {
            WalIntelTheme { CalendarHeat(month = december, spend = spend, onDay = { days += it }) }
        }
        compose.onNodeWithContentDescription("Gasto por dia em Dezembro 2026").assertExists()
        compose.onNodeWithContentDescription("3 dez: 12,50 €").performClick()
        compose.onNodeWithContentDescription("20 dez: 0,00 €").performClick()
        assertEquals(listOf(LocalDate.of(2026, 12, 3), LocalDate.of(2026, 12, 20)), days)
    }

    @Test
    fun emptyAndDegenerateInputsDrawWithoutCrashing() {
        compose.setContent {
            WalIntelTheme {
                Column {
                    PaceChart(current = emptyList(), previous = emptyList(), day = 0)
                    PaceChart(current = List(30) { 0L }, previous = List(31) { 0L }, day = 30)
                    // More came back than went out: the line goes below zero.
                    PaceChart(current = listOf(-2000L, -1500L, 500L), previous = null, day = 2)
                    MonthsChart(history = emptyList(), selected = december, onSelect = {})
                    MonthsChart(history = listOf(MonthFlow(december, 0, 0)), selected = december, onSelect = {})
                    BalanceChart(points = emptyList())
                    BalanceChart(points = listOf(LocalDate.of(2026, 12, 1) to 0L))
                    WeekdayChart(averages = emptyMap(), peak = null)
                    CalendarHeat(month = YearMonth.of(2026, 2), spend = emptyMap(), onDay = {})
                }
            }
        }
        compose.onNodeWithContentDescription("Ritmo do mês: ainda sem gastos.").assertExists()
        compose.onNodeWithContentDescription("Ritmo do mês: dia 30, gastaste 0,00 €; no mês anterior, 0,00 € até ao mesmo dia.")
            .assertExists()
        compose.onNodeWithContentDescription("Ritmo do mês: dia 2, gastaste -15,00 €.").assertExists()
        compose.onNodeWithContentDescription("Dezembro 2026: saíram 0,00 €, entraram 0,00 €").assertExists()
        compose.onNodeWithContentDescription("Último mês").assertExists()
        compose.onNodeWithContentDescription("Saldo: ainda sem dados.").assertExists()
        compose.onNodeWithContentDescription("Saldo de 1 dez a 1 dez: mínimo 0,00 € a 1 dez, máximo 0,00 € a 1 dez, no fim 0,00 €.")
            .assertExists()
        compose.onNodeWithContentDescription("Média por dia da semana: ainda sem gastos.").assertExists()
        compose.onNodeWithContentDescription("28 fev: 0,00 €").assertExists()
    }
}
