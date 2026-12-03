package pt.walintel.ui.analysis

import android.app.Application
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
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
import org.robolectric.annotation.Config
import pt.walintel.core.format.formatEuros
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.CategoryRepository
import pt.walintel.data.Direction
import pt.walintel.data.RecurringRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.TipRepository
import pt.walintel.data.TransactionFilter
import pt.walintel.data.TransactionRepository
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.TransactionEntity
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.own
import pt.walintel.data.testSeeder
import pt.walintel.data.testTransaction
import pt.walintel.ui.home.analysisRepository
import pt.walintel.ui.theme.WalIntelTheme
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w400dp-h860dp")
class AnalysisScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: WalIntelDatabase
    private val store = ViewModelStore()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val september = YearMonth.of(2026, 9)
    private val october = YearMonth.of(2026, 10)
    private val november = YearMonth.of(2026, 11)

    private val opened = mutableListOf<Pair<TransactionFilter, LocalDate?>>()
    private val shownMonths = mutableListOf<YearMonth?>()
    private val recaps = mutableListOf<YearMonth>()

    private var groceries = 0L
    private var subscriptions = 0L
    private var leisure = 0L
    private var salary = 0L

    @Before
    fun setUp() {
        db = TestDatabase.create()
        runBlocking {
            testSeeder(db).seedIfEmpty()
            val byName = CategoryRepository(db).observeAll(includeArchived = true).first().associateBy { it.name }
            groceries = byName.getValue("Supermercado").id
            subscriptions = byName.getValue("Subscrições").id
            leisure = byName.getValue("Lazer e saídas").id
            salary = byName.getValue("Ordenado").id
        }
    }

    @After
    fun tearDown() {
        closeAfterViewModels(db, store, appScope)
    }

    /**
     * A month of synthetic movements: the salary, groceries, a streaming direct debit, the gym and
     * two coffees. Groceries and coffees come more than once a month (twice before November), so
     * only the streaming and the gym look fixed. November also has a transfer from FULANO DE TAL
     * that is not linked yet.
     */
    private fun monthOf(month: YearMonth): List<TransactionEntity> = buildList {
        fun day(d: Int) = month.atDay(d)
        add(testTransaction("ORDENADO", 100_000, day(1), merchant = "EMPRESA", categoryId = salary).copy(kind = TransactionKind.SALARY))
        add(testTransaction("COMPRA MERCADO", -5_000, day(3), merchant = "MERCADO", categoryId = groceries))
        add(
            testTransaction("DD STREAMING", -1_299, day(4), merchant = "STREAMING", categoryId = subscriptions)
                .copy(kind = TransactionKind.DIRECT_DEBIT),
        )
        add(testTransaction("COMPRA GINASIO", -3_000, day(6), merchant = "GINASIO", categoryId = leisure))
        if (month != november) add(testTransaction("COMPRA MERCADO 2", -2_500, day(5), merchant = "MERCADO", categoryId = groceries))
        add(testTransaction("COMPRA CAFE", -120, day(8), merchant = "CAFE"))
        add(testTransaction("COMPRA CAFE 2", -150, day(9), merchant = "CAFE"))
        if (month == november) {
            add(
                testTransaction("TRF IPS/R1-FULANO DE TAL", 2_000, day(10), merchant = "FULANO DE TAL", counterparty = "FULANO DE TAL")
                    .copy(kind = TransactionKind.TRANSFER_IN),
            )
        }
    }

    private fun insert(vararg months: YearMonth) = runBlocking {
        db.transactionDao().insertAll(months.flatMap(::monthOf))
    }

    private fun start(month: YearMonth? = null) {
        val viewModel = store.own(
            AnalysisViewModel(
                initialMonth = month,
                transactions = TransactionRepository(db),
                analysis = analysisRepository(db, appScope),
                recurring = RecurringRepository(db.recurringStateDao()),
                tips = TipRepository(db.dismissedTipDao(), TestClock),
            ),
        )
        val navigation = AnalysisNavigation(
            openSettings = {},
            openTransactions = { filter, day -> opened += filter to day },
            openCategory = { _, _ -> },
            month = { month },
            onMonthChange = { shownMonths += it },
            openRecap = { recaps += it },
        )
        compose.setContent {
            WalIntelTheme { AnalysisDestination(PaddingValues(), navigation, onImport = {}, viewModel = viewModel, recapCard = {}) }
        }
    }

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), timeoutMillis = 5_000)

    private fun waitForCount(text: String, count: Int) =
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().size == count }

    @Test
    fun threeMonthsShowTheSectionsWithData() {
        insert(september, october, november)
        start()
        waitFor("Onde gastas mais")

        compose.onNodeWithText("Novembro 2026").assertExists()
        for (title in listOf(
            "Últimos 6 meses", "Pequenos gastos", "Pagamentos fixos", "Reembolsos e devoluções",
            "Por dia da semana", "Saldo ao longo do tempo",
        )) {
            compose.onNodeWithText(title).assertExists()
        }
        compose.onNodeWithText("Mercado").assertExists()
        compose.onNodeWithText("1 visita · média 50,00\u00A0€").assertExists()
        compose.onNodeWithText("Compras até 5,00\u00A0€").assertExists()
        compose.onNodeWithText("1 por ligar").assertExists()
        // No betting category has movements.
        compose.onNodeWithText("Apostas").assertDoesNotExist()
    }

    @Test
    fun withOneMonthTheSectionsThatNeedHistoryStayHidden() {
        insert(november)
        start()
        waitFor("Onde gastas mais")

        compose.onNodeWithText("Pequenos gastos").assertExists()
        compose.onNodeWithText("Últimos 6 meses").assertDoesNotExist()
        compose.onNodeWithText("Saldo ao longo do tempo").assertDoesNotExist()
        compose.onNodeWithText("Pagamentos fixos").assertDoesNotExist()
        compose.onNodeWithText("A este ritmo dá", substring = true).assertDoesNotExist()
    }

    @Test
    fun confirmingAFixedCostMovesItToTheConfirmedAndIgnoringTakesItOut() {
        insert(september, october, november)
        start()
        waitFor("Pagamentos fixos")
        // The gym (the largest) and the streaming are both candidates.
        waitForCount("Confirmar", 2)

        compose.onAllNodes(hasText("Confirmar") and hasClickAction()).onFirst().performScrollTo().performClick()

        waitFor("30,00\u00A0€ por mês, ou seja 360,00\u00A0€ por ano")
        // The buttons say which fixed cost they act on.
        compose.onNodeWithContentDescription("Confirmar Streaming").assertExists()
        compose.onNodeWithContentDescription("Ignorar Streaming").assertExists()
        waitForCount("Confirmar", 1)
        // Streaming shows as a merchant and as a fixed cost.
        compose.onAllNodesWithText("Streaming").fetchSemanticsNodes().let { assertEquals(2, it.size) }

        compose.onNodeWithText("Ignorar").performScrollTo().performClick()

        waitForCount("Streaming", 1)
        compose.onNodeWithText("Confirmar").assertDoesNotExist()

        compose.onNodeWithText("Ver ignorados").performScrollTo().performClick()
        waitForCount("Streaming", 2)
        compose.onNodeWithContentDescription("Reativar Streaming").assertExists()
        compose.onNodeWithText("Reativar").performScrollTo().performClick()
        waitForCount("Confirmar", 1)
    }

    @Test
    fun tappingAMonthOfTheChartChangesTheTitle() {
        insert(september, october, november)
        start()
        waitFor("Últimos 6 meses")
        compose.onNodeWithText("Novembro 2026").assertExists()

        compose.onNodeWithContentDescription("Outubro 2026:", substring = true).performScrollTo().performClick()

        waitFor("Outubro 2026")
        compose.onNodeWithText("Novembro 2026").assertDoesNotExist()
        assertEquals(listOf(october), shownMonths)
    }

    @Test
    fun choosingTheLatestMonthFollowsItIntoANewImport() {
        insert(september, october, november)
        start()
        waitFor("Últimos 6 meses")

        compose.onNodeWithContentDescription("Outubro 2026:", substring = true).performScrollTo().performClick()
        waitFor("Outubro 2026")
        // October's chart ends in October: the arrow goes on to November.
        compose.onNodeWithContentDescription("Mês seguinte").performClick()
        waitFor("Novembro 2026")
        // The latest month is shared as «follow the latest».
        assertEquals(listOf(october, null), shownMonths)

        insert(YearMonth.of(2026, 12))

        waitFor("Dezembro 2026")
    }

    @Test
    fun aFailedAnalysisSaysSoInsteadOfStayingBlank() {
        compose.setContent {
            WalIntelTheme {
                AnalysisScreen(
                    state = sampleAnalysisState().copy(analysis = null, failed = true),
                    contentPadding = PaddingValues(),
                    onShowMonth = {},
                    onOpenSettings = {},
                    onImport = {},
                )
            }
        }
        compose.onNodeWithText("Novembro 2026").assertExists()
        compose.onNodeWithText("Não consegui calcular a análise. Tenta outra vez daqui a pouco.").assertIsDisplayed()
    }

    @Test
    fun showsThreeTipsAndTheRestBehindSeeAll() {
        val state = sampleAnalysisState()
        val tips = state.analysis!!.tips
        compose.setContent {
            WalIntelTheme {
                AnalysisScreen(state = state, contentPadding = PaddingValues(), onShowMonth = {}, onOpenSettings = {}, onImport = {})
            }
        }
        assertEquals(6, tips.size)
        compose.waitForIdle()
        assertEquals(3, compose.onAllNodes(hasContentDescription("Dispensar a dica")).fetchSemanticsNodes().size)
        // The section title says «Dicas»: the cards do not repeat «Dica».
        compose.onNodeWithText("Dica").assertDoesNotExist()

        compose.onNodeWithText("Ver todas (6)").performScrollTo().performClick()
        compose.waitForIdle()

        assertEquals(6, compose.onAllNodes(hasContentDescription("Dispensar a dica")).fetchSemanticsNodes().size)
        compose.onNodeWithText("Ver todas (6)").assertDoesNotExist()
    }

    @Test
    fun anEarlierMonthOffersItsRecap() {
        insert(september, october, november)
        start(month = october)
        waitFor("Ver o resumo de outubro")
        compose.onNodeWithText("Ver o resumo de outubro").performScrollTo().performClick()
        assertEquals(listOf(october), recaps)
    }

    @Test
    fun theLatestMonthHasNoRecapLink() {
        insert(september, october, november)
        start()
        waitFor("Onde gastas mais")
        compose.onNodeWithText("Ver o resumo", substring = true).assertDoesNotExist()
    }

    @Test
    fun weekdayAveragesSayWhereTheyStartWithLessThanThreeMonths() {
        // From 1 September to 10 November: 71 days, so not «the last 3 months».
        insert(september, october, november)
        start()
        waitFor("Onde gastas mais")
        compose.onNodeWithText("Média desde 1 set").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Média dos últimos 3 meses").assertDoesNotExist()
    }

    @Test
    fun opensWithTheSharedMonth() {
        insert(september, october, november)
        start(month = october)
        waitFor("Outubro 2026")
        // October has no transfer to link.
        waitFor("Onde gastas mais")
        compose.onNodeWithText("1 por ligar").assertDoesNotExist()
    }

    @Test
    fun merchantsRefundsAndDaysOpenTheMovements() {
        insert(september, october, november)
        start()
        waitFor("Onde gastas mais")

        compose.onNodeWithText("Mercado").performScrollTo().performClick()
        compose.onNodeWithText("1 por ligar").performScrollTo().performClick()
        compose.onNode(hasContentDescription("10 nov:", substring = true) and hasClickAction())
            .performScrollTo().performClick()

        assertEquals(
            listOf(
                TransactionFilter(text = "Mercado", month = november) to null,
                TransactionFilter(
                    uncategorizedOnly = true,
                    month = november,
                    direction = Direction.IN,
                    excludeKinds = setOf(TransactionKind.SALARY, TransactionKind.MEAL_CARD_LOAD),
                    unlinkedOnly = true,
                    noPerson = true,
                ) to null,
                TransactionFilter(month = november) to LocalDate.of(2026, 11, 10),
            ),
            opened,
        )
    }

    /** The screen alone over [state]. */
    private fun show(state: AnalysisUiState) {
        compose.setContent {
            WalIntelTheme {
                AnalysisScreen(state = state, contentPadding = PaddingValues(), onShowMonth = {}, onOpenSettings = {}, onImport = {})
            }
        }
    }

    private val cardChart = hasContentDescription("no fim ${formatEuros(cardBalances().last().second)}", substring = true)

    @Test
    fun balanceChartSwitchesAccount() {
        show(twoAccountsAnalysisState())

        compose.onNodeWithText("Saldo ao longo do tempo").performScrollTo()
        compose.onNodeWithText("Conta à ordem").assertExists()
        compose.onNode(cardChart).assertDoesNotExist()

        compose.onNodeWithText("Cartão refeição").performScrollTo().performClick()

        compose.waitUntil(5_000) { compose.onAllNodes(cardChart).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Conta à ordem").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(cardChart).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun invalidCardBalanceShowsNote() {
        show(twoAccountsAnalysisState(valid = false))

        compose.onNodeWithText("Cartão refeição").performScrollTo().performClick()

        waitFor("O saldo do cartão precisa do extrato completo, desde a criação do cartão")
        compose.onNode(cardChart).assertDoesNotExist()
    }

    @Test
    fun withOneAccountTheBalanceHasNoChoice() {
        show(sampleAnalysisState())

        compose.onNodeWithText("Saldo ao longo do tempo").assertExists()
        compose.onNodeWithText("Cartão refeição").assertDoesNotExist()
        compose.onNodeWithText("Conta à ordem").assertDoesNotExist()
    }

    @Test
    fun settleSectionTexts() {
        compose.setContent {
            WalIntelTheme {
                AnalysisScreen(
                    state = peopleAnalysisState(),
                    contentPadding = PaddingValues(),
                    onShowMonth = {},
                    onOpenSettings = {},
                    onImport = {},
                    onOpenTransactions = { filter, day -> opened += filter to day },
                )
            }
        }

        compose.onNodeWithText("Acertos").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("A Mãe deve-te 23,40 €").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Contas certas com a Avó").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Deves 5,00 € ao Pai").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("A Mãe deve-te 23,40 €").performClick()
        assertEquals(listOf<Pair<TransactionFilter, LocalDate?>>(TransactionFilter(personId = 1) to null), opened)
    }

    @Test
    fun withoutPeopleThereIsNoSettleSection() {
        show(sampleAnalysisState())
        compose.onNodeWithText("Reembolsos e devoluções").performScrollTo()
        compose.onNodeWithText("Acertos").assertDoesNotExist()
    }
}
