package pt.walintel.ui.home

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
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
import pt.walintel.analysis.toLinkFilter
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
    private val settled = mutableListOf<YearMonth>()
    private val openedTransactions = mutableListOf<Pair<Long, YearMonth>>()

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

        waitFor("55% mais que em outubro")
        compose.onNodeWithText("Gastaste").assertExists()
        compose.onNodeWithText("Ver todas (2)").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Supermercado, 32,00 €, 52%, média 40,00 €").assertExists()
    }

    @Test
    fun withOneMonthOnlyThePaceHasNoComparisonAndNoBarHasAnAverage() {
        import(R1, R2, R3)
        start()

        waitFor("Até ao dia 29")
        compose.onNode(hasText("mais que em", substring = true)).assertDoesNotExist()
        compose.onNodeWithText("Ver todas (2)").performScrollTo().performClick()
        // The ring cell and the bar.
        compose.onAllNodesWithContentDescription("Supermercado, 32,00 €, 52%").assertCountEquals(2)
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
    fun aBudgetAt91PercentShowsTheWarningRing() {
        import(R1, R2, R3)
        runBlocking { BudgetRepository(db.budgetDao()).set(groceriesId(), 3_500) }
        start()
        waitFor("Categorias")

        compose.onNodeWithContentDescription("Supermercado, 32,00 € de 35,00 €, 91%")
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
                    onImport = { imported++ },
                    onOpenSettle = { settled += it },
                    onOpenTransaction = { id, month -> openedTransactions += id to month },
                )
            }
        }
    }

    private var imported = 0

    /** The bar of [name]: its description starts with the name (a recent movement mentions it later). */
    private fun bar(name: String) = compose.onNode(
        SemanticsMatcher("starts with \"$name, \"") { node ->
            SemanticsProperties.ContentDescription in node.config && node.config[SemanticsProperties.ContentDescription].first().startsWith("$name, ")
        },
    )

    private fun withPage(state: HomeUiState, page: MonthPage) = state.copy(pages = mapOf(November to page))

    @Test
    fun withNothingToReviewItSaysSoWithTheLastStatementAndOffersTheImport() {
        val state = fullHomeState()
        show(
            withPage(state, state.pages.getValue(November).copy(toLinkCount = 0))
                .copy(uncategorizedCount = 0),
        )

        compose.onNodeWithText("Tudo revisto · último extrato a 30 nov").assertIsDisplayed()
        compose.onNodeWithText("Importar extrato").performScrollTo().performClick()
        assertEquals(1, imported)
    }

    @Test
    fun theReviewRowsOpenTheirFilters() {
        val state = fullHomeState()
        show(state.copy(uncategorizedCount = 3))

        compose.onNodeWithText("3 por classificar").performScrollTo().performClick()
        compose.onNodeWithText("2 entradas por ligar").performScrollTo().performClick()

        assertEquals(true, opened.first().uncategorizedOnly)
        assertEquals(toLinkFilter(November), opened.last())
    }

    @Test
    fun seeAllExpandsTheListOfBars() {
        val state = manyCategoriesState()
        val count = state.pages.getValue(November).bars.size
        show(state)

        bar("Por classificar").assertDoesNotExist()
        compose.onNodeWithText("Ver todas ($count)").performScrollTo().performClick()
        bar("Por classificar").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aPersonCardOpensTheSettlementAndARecentOneItsDetail() {
        show(fullHomeState())

        compose.onNodeWithText(inline("Mãe deve-te 23,40 €")).performScrollTo().performClick()
        compose.onNodeWithText(inline("Deves 12,00 € a Pai")).assertExists()
        compose.onNodeWithText("Ver todos").performScrollTo().performClick()
        compose.onNode(hasContentDescription("Pingo Doce", substring = true)).performScrollTo().performClick()

        assertEquals(listOf(November), settled)
        assertEquals(listOf(TransactionFilter(month = November)), opened)
        assertEquals(listOf(1L to November), openedTransactions)
    }

    @Test
    fun anEmptyMonthShowsNoReviewCardAndNoRecent() {
        val state = sampleHomeState()
        show(state.copy(pages = mapOf(November to emptyPage)))

        compose.onNodeWithText("Para rever").assertDoesNotExist()
        compose.onNodeWithText("Recentes").assertDoesNotExist()
    }

    @Test
    fun aBudgetRingSaysItsPercentAndWarnsFrom85() {
        val state = fullHomeState()
        show(state)

        // Supermercado 23,50 € of 28,00 € is 83%; Desporto 35,00 € of 30,00 € is over.
        compose.onNode(hasContentDescription("Supermercado, 23,50 € de 28,00 €, 83%")).performScrollTo()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        compose.onNode(hasContentDescription("Desporto, 35,00 € de 30,00 €, 116%")).performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Acima do limite"))
    }

    @Test
    fun uncategorizedAndOthersBarsOpenTheirFilters() {
        val state = manyCategoriesState()
        show(state)
        compose.onNodeWithText("Ver todas (${state.pages.getValue(November).bars.size})").performScrollTo().performClick()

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
        compose.onNode(hasText("Gastaste mais do que entrou", substring = true)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("poupado", substring = true).assertDoesNotExist()
    }

    @Test
    fun anEmptyMonthShowsTheEmptyMessageAndTheBalanceWithItsYearAndNoCards() {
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
        // The empty state replaces the month's cards: nothing left over.
        compose.onNodeWithText("2 por classificar").assertDoesNotExist()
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
        compose.onNode(hasText("Cartão refeição", substring = true) and SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription)).assertDoesNotExist()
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
        compose.onNode(hasText("Cartão refeição", substring = true) and SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription)).assertDoesNotExist()
        compose.onNodeWithText("Conta à ordem", substring = true).assertDoesNotExist()
    }
}
