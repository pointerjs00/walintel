package pt.walintel.ui.tips

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.core.tips.BudgetLevel
import pt.walintel.core.tips.PaceBasis
import pt.walintel.core.tips.Tip
import pt.walintel.ui.transactions.Groceries
import pt.walintel.ui.transactions.Restaurants
import pt.walintel.ui.transactions.SampleCategories
import java.time.DayOfWeek
import java.time.YearMonth
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class TipTextTest {
    @get:Rule
    val compose = createComposeRule()

    private val nov = YearMonth.of(2026, 11)
    private val categories = SampleCategories.associateBy { it.id }

    private fun textsOf(vararg tips: Tip): List<String> {
        val out = ArrayList<String>()
        // Amounts inside sentences keep «€» on their line with a no-break space.
        compose.setContent { tips.forEach { out += tipText(it, categories).replace(' ', ' ') } }
        compose.waitForIdle()
        return out
    }

    @Test
    fun paceTips() {
        assertEquals(
            listOf(
                "Em Restaurantes já gastaste 285,00 €, mais do que em todo o mês de outubro (240,00 €), e ainda faltam 13 dias.",
                "Em Restaurantes já gastaste 285,00 €, mais do que em todo o mês de outubro (240,00 €), e ainda falta 1 dia.",
                "Em Restaurantes já gastaste 285,00 €, mais do que em todo o mês de outubro (240,00 €).",
                "Em Supermercado já gastaste 120,00 €, acima da tua média de 90,00 €, e ainda faltam 5 dias.",
                "Em Supermercado já gastaste 120,00 €, acima da tua média de 90,00 €.",
            ),
            textsOf(
                Tip.Pace(Restaurants.id, 28_500, 24_000, PaceBasis.PREVIOUS_MONTH, 13, nov),
                Tip.Pace(Restaurants.id, 28_500, 24_000, PaceBasis.PREVIOUS_MONTH, 1, nov),
                Tip.Pace(Restaurants.id, 28_500, 24_000, PaceBasis.PREVIOUS_MONTH, 0, nov),
                Tip.Pace(Groceries.id, 12_000, 9_000, PaceBasis.AVERAGE, 5, nov),
                Tip.Pace(Groceries.id, 12_000, 9_000, PaceBasis.AVERAGE, 0, nov),
            ),
        )
    }

    @Test
    fun budgetFixedCostsAndTheOthers() {
        assertEquals(
            listOf(
                "Já usaste 84% do orçamento de Supermercado (32,00 € de 38,00 €).",
                "Passaste o orçamento de Supermercado: 40,00 € de 38,00 €.",
                "Chegaste ao orçamento de Supermercado: 38,00 €.",
                "Ginasio Lisboa subiu de 30,00 € para 35,00 € por mês (+16%).",
                "Tens 1 pagamento fixo: 120,00 € por ano.",
                "Tens 3 pagamentos fixos: 1.200,00 € por ano.",
                "Ao sábado gastas 2,1 vezes mais do que nos outros dias.",
                "À segunda-feira gastas 2 vezes mais do que nos outros dias.",
                "Os pequenos gastos deste mês somam 23,40 €. A este ritmo, 280,80 € por ano.",
                "Apostas este mês: -10,00 €. Desde sempre: +25,00 €.",
            ),
            textsOf(
                Tip.BudgetWarning(Groceries.id, 3_200, 3_800, BudgetLevel.WARN_80, nov),
                Tip.BudgetWarning(Groceries.id, 4_000, 3_800, BudgetLevel.OVER_100, nov),
                Tip.BudgetWarning(Groceries.id, 3_800, 3_800, BudgetLevel.AT_LIMIT, nov),
                Tip.RecurringRise("M:GINASIO LISBOA", 3_000, 3_500, 16, nov),
                Tip.RecurringSummary(1, 12_000),
                Tip.RecurringSummary(3, 120_000),
                Tip.Weekday(DayOfWeek.SATURDAY, 2.13, nov),
                Tip.Weekday(DayOfWeek.MONDAY, 2.0, nov),
                Tip.SmallSpendsTip(2_340, 28_080, nov),
                Tip.Betting(-1_000, 2_500, nov),
            ),
        )
    }

    @Test
    fun onlyPaceAndBudgetTipsOpenACategory() {
        assertEquals(Restaurants.id to nov, Tip.Pace(Restaurants.id, 1, 1, PaceBasis.AVERAGE, 1, nov).categoryTarget())
        assertEquals(Groceries.id to nov, Tip.BudgetWarning(Groceries.id, 1, 1, BudgetLevel.WARN_80, nov).categoryTarget())
        assertEquals(null, Tip.SmallSpendsTip(1, 1, nov).categoryTarget())
        assertEquals(null, Tip.RecurringSummary(1, 1).categoryTarget())
    }
}
