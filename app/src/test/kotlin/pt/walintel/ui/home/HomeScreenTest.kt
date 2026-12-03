package pt.walintel.ui.home

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import pt.walintel.core.statement.Account
import pt.walintel.data.BudgetRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.TipRepository
import pt.walintel.data.TransactionFilter
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.testImporter
import pt.walintel.data.testSeeder
import pt.walintel.data.testTransaction
import pt.walintel.ui.theme.WalIntelTheme
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w400dp-h860dp")
class HomeScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: WalIntelDatabase
    private val opened = mutableListOf<TransactionFilter>()
    private val openedCategories = mutableListOf<Pair<Long, YearMonth>>()

    @Before
    fun setUp() {
        db = TestDatabase.create()
        runBlocking { testSeeder(db).seedIfEmpty() }
    }

    private lateinit var viewModel: HomeViewModel
    private val store = ViewModelStore()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After
    fun tearDown() {
        // Stops the view model's queries and the shared analysis before the database goes.
        closeAfterViewModels(db, store, appScope)
    }

    private fun import(vararg rows: List<String?>) = runBlocking {
        val clock = Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC)
        testImporter(db, clock).import(statementOf(*rows), "extrato.xlsx")
    }

    private val shownMonths = mutableListOf<YearMonth?>()

    private fun start(sharedMonth: YearMonth? = null) {
        viewModel = homeViewModel(store, db, appScope)
        compose.setContent {
            WalIntelTheme {
                HomeDestination(
                    contentPadding = PaddingValues(),
                    onOpenSettings = {},
                    onOpenTransactions = { opened += it },
                    onOpenCategory = { id, month -> openedCategories += id to month },
                    sharedMonth = sharedMonth,
                    onMonthShown = { shownMonths += it },
                    viewModel = viewModel,
                )
            }
        }
    }

    /** [text] as a sentence shows it: a no-break space before «€». */
    private fun inline(text: String) = text.replace(" €", " €")

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), timeoutMillis = 5_000)

    @Test
    fun noMovementsAtAllInvitesToImport() {
        start()
        waitFor("Importa o primeiro extrato")
        compose.onNodeWithText("Escolher ficheiro").assertIsDisplayed()
    }

    @Test
    fun showsTheLatestMonthWithBalanceAndUncategorizedChip() {
        import(R1, R2, R3)
        start()
        waitFor("Novembro 2026")
        compose.waitForIdle()

        compose.onNodeWithText("1.168,00 €").assertIsDisplayed()
        compose.onNodeWithText("Saldo da conta · a 29 nov").assertIsDisplayed()
        compose.onNodeWithText("1 por classificar").assertIsDisplayed()
        compose.onNodeWithContentDescription("Mês anterior").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Mês seguinte").assertIsNotEnabled()
    }

    @Test
    fun opensOnTheMonthChosenInAnalysisAndReportsTheMonthOnScreen() {
        import(OctoberLine, R1, R2, R3)
        start(sharedMonth = YearMonth.of(2026, 10))

        waitFor("Outubro 2026")
        compose.waitForIdle()
        compose.onNodeWithText("Novembro 2026").assertDoesNotExist()
        compose.waitUntil(5_000) { shownMonths.lastOrNull() == YearMonth.of(2026, 10) }
    }

    @Test
    fun onTheLatestMonthItSharesNoMonthAndFollowsANewImport() {
        import(OctoberLine, R1, R2, R3)
        start()
        waitFor("Novembro 2026")
        compose.waitUntil(5_000) { shownMonths.isNotEmpty() }
        assertEquals(null, shownMonths.last())

        import(statementLine("01/12/2026", "COMPRA CONTINENTE BAIXA 123456/01", "-10,00 €", "1.158,00 €"))

        waitFor("Dezembro 2026")
        compose.waitForIdle()
        assertEquals(null, shownMonths.last())
    }

    @Test
    fun aMonthWhoseAnalysisFailedSaysSo() {
        val state = sampleHomeState()
        compose.setContent {
            WalIntelTheme {
                HomeScreen(
                    state = state.copy(pages = emptyMap(), failedMonths = setOf(November)),
                    contentPadding = PaddingValues(),
                    onShowMonth = {},
                    onOpenSettings = {},
                    onOpenTransactions = {},
                    onImport = {},
                )
            }
        }
        compose.onNodeWithText("Não consegui calcular a análise. Tenta outra vez daqui a pouco.").assertIsDisplayed()
    }

    private fun groceriesId() =
        runBlocking { db.categoryDao().observeAll(false).first() }.single { it.name == "Supermercado" }.id

    @Test
    fun theChipOpensTheMovementsAndACategoryBarOpensTheCategory() {
        import(R1, R2, R3)
        start()
        waitFor("1 por classificar")

        compose.onNodeWithText("1 por classificar").performClick()
        compose.onNodeWithContentDescription("Supermercado, 32,00 €, 52%").performScrollTo().performClick()

        assertEquals(listOf(TransactionFilter(uncategorizedOnly = true)), opened)
        assertEquals(listOf(groceriesId() to November), openedCategories)
    }

    @Test
    fun withThePreviousMonthThePaceComparesAndTheBarShowsTheAverage() {
        import(OctoberLine, R1, R2, R3)
        start()

        waitFor(inline("Dia 29: gastaste 62,00 €, 55% mais do que em outubro até ao mesmo dia."))
        compose.onNodeWithText("Ritmo do mês").assertExists()
        compose.onNodeWithContentDescription("Supermercado, 32,00 €, 52%, média 40,00 €").assertExists()
    }

    @Test
    fun withOneMonthOnlyThePaceHasNoComparisonAndNoBarHasAnAverage() {
        import(R1, R2, R3)
        start()

        waitFor(inline("Dia 29: gastaste 62,00 €."))
        compose.onNodeWithContentDescription("Supermercado, 32,00 €, 52%").assertExists()
        compose.onNode(hasContentDescription("média", substring = true)).assertDoesNotExist()
    }

    @Test
    fun dismissingTheTipHidesItAndSavesItsKey() {
        import(R1, R2, R3)
        runBlocking { BudgetRepository(db.budgetDao()).set(groceriesId(), 3_500) }
        start()
        val text = inline("Já usaste 91% do orçamento de Supermercado (32,00 € de 35,00 €).")
        waitFor(text)

        compose.onNodeWithContentDescription("Dispensar a dica").performScrollTo().performClick()

        compose.waitUntilDoesNotExist(hasText(text), timeoutMillis = 5_000)
        val dismissed = runBlocking { db.dismissedTipDao().observeAll().first() }.map { it.key }
        assertEquals(listOf("budget:${groceriesId()}:2026-11:80"), dismissed)
    }

    @Test
    fun aDismissedTipComesBackWhenTheTipsAreReset() {
        import(R1, R2, R3)
        runBlocking { BudgetRepository(db.budgetDao()).set(groceriesId(), 3_500) }
        start()
        val text = inline("Já usaste 91% do orçamento de Supermercado (32,00 € de 35,00 €).")
        waitFor(text)
        compose.onNodeWithContentDescription("Dispensar a dica").performScrollTo().performClick()
        compose.waitUntilDoesNotExist(hasText(text), timeoutMillis = 5_000)
        // Until the analysis itself has left it out. Its new state arrives through the main looper,
        // which compose.waitUntil does not run by itself: idle it on every check.
        compose.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            viewModel.state.value.pages.values.none { it.tip?.key?.startsWith("budget:") == true }
        }
        compose.waitForIdle()

        runBlocking { TipRepository(db.dismissedTipDao(), TestClock).resetAll() }

        waitFor(text)
    }

    @Test
    fun aBudgetAt84PercentShowsTheWarningBar() {
        import(R1, R2, R3)
        runBlocking { BudgetRepository(db.budgetDao()).set(groceriesId(), 3_800) }
        start()
        waitFor("Orçamentos")

        compose.onNodeWithContentDescription("Supermercado, 32,00 € de 38,00 €")
            .performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Perto do limite"))
    }

    @Test
    fun previousMonthWithoutMovementsSaysSo() {
        import(SeptemberLine, R1, R2, R3)
        start()
        waitFor("Novembro 2026")
        compose.onNodeWithContentDescription("Mês anterior").assertIsEnabled()

        compose.onNodeWithContentDescription("Mês anterior").performClick()

        waitFor("Sem movimentos em Outubro 2026.")
        compose.onNodeWithText("Outubro 2026").assertIsDisplayed()
    }

    /** The screen alone over [state], recording where it navigates. */
    private fun show(state: HomeUiState) {
        compose.setContent {
            WalIntelTheme {
                HomeScreen(
                    state = state,
                    contentPadding = PaddingValues(),
                    onShowMonth = {},
                    onOpenSettings = {},
                    onOpenTransactions = { opened += it },
                    onImport = {},
                )
            }
        }
    }

    private fun bar(name: String) = compose.onNode(hasContentDescription("$name, ", substring = true))

    @Test
    fun uncategorizedAndOthersBarsOpenTheirFilters() {
        show(manyCategoriesState())

        bar("Por classificar").performScrollTo().performClick()
        bar("Outras").performScrollTo().performClick()

        assertEquals(
            listOf(TransactionFilter(uncategorizedOnly = true, month = November), TransactionFilter(month = November)),
            opened,
        )
    }

    @Test
    fun spendingMoreThanCameInSaysSoInsteadOfANegativePercentage() {
        show(manyCategoriesState())
        compose.onNodeWithText("Gastaste mais do que entrou").assertIsDisplayed()
        compose.onNodeWithText("poupado", substring = true).assertDoesNotExist()
    }

    @Test
    fun anEmptyMonthStillShowsTheBalanceWithItsYearAndTheChip() {
        val october = YearMonth.of(2026, 10)
        val state = sampleHomeState()
        show(
            state.copy(
                month = october,
                summary = emptyPage.summary,
                pages = mapOf(october to emptyPage),
                balanceDate = LocalDate.of(2025, 8, 14),
            ),
        )

        compose.onNodeWithText("Sem movimentos em Outubro 2026.").assertIsDisplayed()
        compose.onNodeWithText("Saldo da conta · a 14 ago 2025").assertIsDisplayed()
        compose.onNodeWithText("2 por classificar").assertIsDisplayed()
    }

    @Test
    fun homeShowsCardBalance() {
        show(sampleHomeState().copy(cardBalanceCents = 12_000, cardBalanceDate = LocalDate.of(2026, 11, 28)))

        compose.onNodeWithText("Conta à ordem · a 29 nov").assertIsDisplayed()
        compose.onNodeWithText("Cartão refeição · a 28 nov").assertIsDisplayed()
        compose.onNodeWithText("120,00 €").assertIsDisplayed()
    }

    @Test
    fun withoutTheCardTheBalanceStaysAsBefore() {
        show(sampleHomeState())

        compose.onNodeWithText("Saldo da conta · a 29 nov").assertIsDisplayed()
        compose.onNodeWithText("Cartão refeição", substring = true).assertDoesNotExist()
    }

    @Test
    fun anInvalidCardBalanceHidesTheCardLine() {
        import(R1, R2, R3)
        runBlocking {
            // A purchase before any load: the stored card movements do not start at the card's start.
            db.transactionDao().insertAll(
                listOf(
                    testTransaction("CARTAO 1", -1_000, LocalDate.of(2026, 11, 30), merchant = "RESTAURANTE FICTICIO", key = "MC|1")
                        .copy(account = Account.MEAL_CARD, balanceAfterCents = -1_000),
                ),
            )
        }
        start()

        // The analysis has answered: the month's summary is there.
        waitFor("Saldo da conta · a 29 nov")
        compose.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            viewModel.state.value.summary != null
        }
        compose.waitForIdle()
        compose.onNodeWithText("Saldo da conta · a 29 nov").assertIsDisplayed()
        compose.onNodeWithText("Cartão refeição", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Conta à ordem", substring = true).assertDoesNotExist()
    }
}
