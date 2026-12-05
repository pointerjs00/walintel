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
import pt.walintel.core.analysis.RecurringState
import pt.walintel.core.statement.Account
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
import pt.walintel.ui.navigation.AnalysisPage
import pt.walintel.ui.navigation.AnalysisPageRoute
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

    /** A page of Análise over the real view model, for [month] (as its route says). */
    private fun startPage(page: AnalysisPage, month: YearMonth = november) {
        val viewModel = store.own(
            AnalysisViewModel(
                initialMonth = month,
                transactions = TransactionRepository(db),
                analysis = analysisRepository(db, appScope),
                recurring = RecurringRepository(db.recurringStateDao()),
                tips = TipRepository(db.dismissedTipDao(), TestClock),
            ),
        )
        val navigation = AnalysisPageNavigation(
            onBack = { backs++ },
            openTransactions = { filter, day -> opened += filter to day },
            openCategory = { _, _ -> },
        )
        compose.setContent {
            WalIntelTheme {
                AnalysisPageDestination(AnalysisPageRoute(page, month), PaddingValues(), navigation, viewModel)
            }
        }
    }

    private var backs = 0

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), timeoutMillis = 5_000)

    private fun waitForCount(text: String, count: Int) =
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().size == count }

    @Test
    fun theOverviewShowsTheSummaryTheMonthsAndTheFourEntries() {
        insert(september, october, november)
        start()
        waitFor("Últimos 6 meses")

        compose.onNodeWithText("Novembro 2026").assertExists()
        for (entry in listOf("Gastos", "Fixos", "Acertos", "Saldo")) {
            compose.onNode(hasText(entry) and hasClickAction()).performScrollTo().assertExists()
        }
        // The sections now live on their pages.
        for (title in listOf("Onde mais gastas", "Pequenos gastos", "Pagamentos fixos", "Por dia da semana")) {
            compose.onNodeWithText(title).assertDoesNotExist()
        }
    }

    @Test
    fun spendingPageShowsMerchantsSmallSpendsAndWeekdays() {
        insert(september, october, november)
        startPage(AnalysisPage.SPENDING)
        waitFor("Onde mais gastas")

        compose.onNodeWithText("Gastos").assertExists()
        for (title in listOf("Pequenos gastos", "Por dia da semana")) compose.onNodeWithText(title).assertExists()
        compose.onNodeWithText("Mercado").assertExists()
        compose.onNodeWithText("1 visita · média 50,00 €").assertExists()
        compose.onNodeWithText("Compras até 5,00 €").assertExists()
        compose.onNodeWithText("Pagamentos fixos").assertDoesNotExist()
    }

    @Test
    fun settlePageShowsTheRefunds() {
        insert(september, october, november)
        startPage(AnalysisPage.SETTLE)
        waitFor("Reembolsos e devoluções")
        compose.onNodeWithText("1 por ligar").assertExists()
    }

    @Test
    fun balancePageShowsTheBalanceAndNoBettingWithoutBets() {
        insert(september, october, november)
        startPage(AnalysisPage.BALANCE)
        waitFor("Saldo ao longo do tempo")
        // No betting category has movements.
        compose.onNodeWithText("Apostas").assertDoesNotExist()
    }

    @Test
    fun withOneMonthTheHistoryIsHiddenButTheEntriesStay() {
        insert(november)
        start()
        compose.waitUntilAtLeastOneExists(hasText("Fixos") and hasClickAction(), timeoutMillis = 5_000)
        compose.onNodeWithText("Últimos 6 meses").assertDoesNotExist()
        // The entries stay, saying there is nothing for them.
        compose.onNode(hasText("Fixos") and hasClickAction()).performScrollTo().assertExists()
        compose.onAllNodesWithText("Sem dados neste mês").onFirst().assertExists()
    }

    @Test
    fun withOneMonthTheBalancePageHasNothingToShow() {
        insert(november)
        startPage(AnalysisPage.BALANCE)
        waitFor("Sem dados neste mês")
        compose.onNodeWithText("Saldo ao longo do tempo").assertDoesNotExist()
    }

    @Test
    fun aFixedPageForAMonthWithoutFixedCostsSaysSoAndKeepsTheBackArrow() {
        insert(november)
        startPage(AnalysisPage.FIXED)
        waitFor("Sem dados neste mês")
        compose.onNodeWithText("Pagamentos fixos").assertDoesNotExist()

        compose.onNodeWithContentDescription("Voltar").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun confirmingAFixedCostMovesItToTheConfirmedAndIgnoringTakesItOut() {
        insert(september, october, november)
        startPage(AnalysisPage.FIXED)
        waitFor("Pagamentos fixos")
        // The gym (the largest) and the streaming are both candidates.
        waitForCount("Confirmar", 2)

        compose.onAllNodes(hasText("Confirmar") and hasClickAction()).onFirst().performScrollTo().performClick()

        waitFor("30,00\u00A0€ por mês, ou seja 360,00\u00A0€ por ano")
        // The buttons say which fixed cost they act on.
        compose.onNodeWithContentDescription("Confirmar Streaming").assertExists()
        compose.onNodeWithContentDescription("Ignorar Streaming").assertExists()
        waitForCount("Confirmar", 1)
        // The merchants are on another page: Streaming shows once, as a fixed cost.
        compose.onAllNodesWithText("Streaming").fetchSemanticsNodes().let { assertEquals(1, it.size) }

        compose.onNodeWithText("Ignorar").performScrollTo().performClick()

        waitForCount("Streaming", 0)
        compose.onNodeWithText("Confirmar").assertDoesNotExist()

        compose.onNodeWithText("Ver ignorados").performScrollTo().performClick()
        waitForCount("Streaming", 1)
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
                    onImport = {},
                )
            }
        }
        compose.onNodeWithText("Novembro 2026").assertExists()
        compose.onNodeWithText("Não consegui calcular a análise. Tenta outra vez daqui a pouco.").assertIsDisplayed()
    }

    private val dismissTip = hasContentDescription("Dispensar a dica")

    @Test
    fun theOverviewHighlightsTheFirstTipAndSeeAllOpensThePage() {
        val state = sampleAnalysisState()
        val tips = state.analysis!!.tips
        val pages = mutableListOf<AnalysisPage>()
        compose.setContent {
            WalIntelTheme {
                AnalysisScreen(
                    state = state,
                    contentPadding = PaddingValues(),
                    onShowMonth = {},
                    onImport = {},
                    onOpenPage = { pages += it },
                )
            }
        }
        assertEquals(6, tips.size)
        compose.waitForIdle()
        // One card, not the list.
        assertEquals(1, compose.onAllNodes(dismissTip).fetchSemanticsNodes().size)

        compose.onNodeWithText("Ver todas (6)").performScrollTo().performClick()

        assertEquals(listOf(AnalysisPage.TIPS), pages)
    }

    @Test
    fun theTipsPageShowsEveryTip() {
        val state = sampleAnalysisState()
        compose.setContent {
            WalIntelTheme { AnalysisPageScreen(AnalysisPage.TIPS, state, PaddingValues(), onBack = {}) }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Dicas").assertIsDisplayed()
        assertEquals(6, compose.onAllNodes(dismissTip).fetchSemanticsNodes().size)
        compose.onNodeWithText("Ver todas (6)").assertDoesNotExist()
    }

    @Test
    fun anEntryOpensItsPage() {
        val pages = mutableListOf<AnalysisPage>()
        compose.setContent {
            WalIntelTheme {
                AnalysisScreen(
                    state = sampleAnalysisState(),
                    contentPadding = PaddingValues(),
                    onShowMonth = {},
                    onImport = {},
                    onOpenPage = { pages += it },
                )
            }
        }
        for (entry in listOf("Gastos", "Fixos", "Acertos", "Saldo")) {
            compose.onNode(hasText(entry) and hasClickAction()).performScrollTo().performClick()
        }
        assertEquals(
            listOf(AnalysisPage.SPENDING, AnalysisPage.FIXED, AnalysisPage.SETTLE, AnalysisPage.BALANCE),
            pages,
        )
    }

    @Test
    fun entriesSummarizeTheirArea() {
        show(sampleAnalysisState())

        // Literals from the fixture: the top category, the 3 confirmed fixed costs
        // (550,00 + 30,00 + 10,99; the 2 candidates are not «ativos»), no open balances, the
        // checking balance after the last movement.
        compose.onNodeWithText("Casa e contas · 587,00 €").performScrollTo().assertExists()
        compose.onNodeWithText("590,99 €/mês · 3 ativos").performScrollTo().assertExists()
        // Nobody is owed anything in the sample, but it has refunds to link.
        compose.onNodeWithText("Tudo acertado").performScrollTo().assertExists()
        compose.onNodeWithText("3.666,13 €").performScrollTo().assertExists()
    }

    @Test
    fun aPageSaysWhichMonthItIs() {
        showPage(AnalysisPage.SPENDING, sampleAnalysisState())

        compose.onNodeWithText("Novembro 2026").assertExists()
    }

    @Test
    fun oneActiveFixedCostIsSingular() {
        val state = sampleAnalysisState()
        val analysis = state.analysis!!
        val one = analysis.recurring.filter { it.second == RecurringState.CONFIRMED }.take(1)
        show(state.copy(analysis = analysis.copy(recurring = one)))

        val monthly = formatEuros(one.single().first.monthlyCents).removeSuffix(" €")
        compose.onNodeWithText("$monthly €/mês · 1 ativo").performScrollTo().assertExists()
    }

    @Test
    fun theSummaryDoesNotPrintANegativeSobrouWhenSpendingExceededIncome() {
        val state = sampleAnalysisState()
        val analysis = state.analysis!!
        show(state.copy(analysis = analysis.copy(summary = analysis.summary.copy(inCents = 100_000, outCents = 130_000))))

        compose.onNodeWithText("Gastaste mais do que entrou").assertExists()
        compose.onNodeWithText("Sobrou").assertDoesNotExist()
    }

    @Test
    fun inTheFirstImportedMonthTheBalanceEntryHasNoDataLikeItsPage() {
        val state = sampleAnalysisState()
        val analysis = state.analysis!!
        // The balances start in the month itself: no history, so the page shows nothing.
        val firstMonth = analysis.copy(
            balances = mapOf(Account.CHECKING to listOf(analysis.month.atDay(2) to 100_000L)),
            bettingAllTime = null,
        )
        show(state.copy(analysis = firstMonth))

        compose.onNodeWithText("1.000,00 €").assertDoesNotExist()
        compose.onNode(hasText("Saldo") and hasText("Sem dados neste mês") and hasClickAction()).performScrollTo().assertExists()
        assertEquals(false, pageHasContent(AnalysisPage.BALANCE, firstMonth))
    }

    @Test
    fun theSettleEntrySaysWhoOwesTheMost() {
        show(peopleAnalysisState())
        compose.onNodeWithText("Mãe deve-te 23,40 €").performScrollTo().assertExists()
    }

    @Test
    fun anEntryWithNothingSaysSo() {
        val state = sampleAnalysisState()
        show(state.copy(analysis = state.analysis!!.copy(recurring = emptyList())))
        compose.onNode(hasText("Fixos") and hasClickAction()).performScrollTo().assertExists()
        compose.onAllNodesWithText("Sem dados neste mês").onFirst().assertExists()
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
        waitFor("Últimos 6 meses")
        compose.onNodeWithText("Ver o resumo", substring = true).assertDoesNotExist()
    }

    @Test
    fun weekdayAveragesSayWhereTheyStartWithLessThanThreeMonths() {
        // From 1 September to 10 November: 71 days, so not «the last 3 months».
        insert(september, october, november)
        startPage(AnalysisPage.SPENDING)
        waitFor("Onde mais gastas")
        compose.onNodeWithText("Média desde 1 set").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Média dos últimos 3 meses").assertDoesNotExist()
    }

    @Test
    fun opensWithTheSharedMonth() {
        insert(september, october, november)
        start(month = october)
        waitFor("Outubro 2026")
        waitFor("Ver o resumo de outubro")
    }

    @Test
    fun aPageLoadsTheMonthOfItsRoute() {
        insert(september, october, november)
        startPage(AnalysisPage.SETTLE, october)
        // October has no transfer to link and nobody owes anything: its page has nothing
        // (November's has).
        waitFor("Sem dados neste mês")
        compose.onNodeWithText("Reembolsos e devoluções").assertDoesNotExist()
    }

    @Test
    fun merchantsAndDaysOpenTheMovements() {
        insert(september, october, november)
        startPage(AnalysisPage.SPENDING)
        waitFor("Onde mais gastas")

        compose.onNodeWithText("Mercado").performScrollTo().performClick()
        compose.onNode(hasContentDescription("10 nov:", substring = true) and hasClickAction())
            .performScrollTo().performClick()

        assertEquals(
            listOf(
                TransactionFilter(text = "Mercado", month = november) to null,
                TransactionFilter(month = november) to LocalDate.of(2026, 11, 10),
            ),
            opened,
        )
    }

    @Test
    fun theRefundsToLinkOpenTheMovements() {
        insert(september, october, november)
        startPage(AnalysisPage.SETTLE)
        waitFor("1 por ligar")

        compose.onNodeWithText("1 por ligar").performScrollTo().performClick()

        assertEquals(
            listOf<Pair<TransactionFilter, LocalDate?>>(
                TransactionFilter(
                    uncategorizedOnly = true,
                    month = november,
                    direction = Direction.IN,
                    excludeKinds = setOf(TransactionKind.SALARY, TransactionKind.MEAL_CARD_LOAD),
                    unlinkedOnly = true,
                    noPerson = true,
                ) to null,
            ),
            opened,
        )
    }

    /** The overview alone over [state]. */
    private fun show(state: AnalysisUiState) {
        compose.setContent {
            WalIntelTheme {
                AnalysisScreen(state = state, contentPadding = PaddingValues(), onShowMonth = {}, onImport = {})
            }
        }
    }

    /** The page alone over [state]. */
    private fun showPage(page: AnalysisPage, state: AnalysisUiState) {
        compose.setContent {
            WalIntelTheme {
                AnalysisPageScreen(
                    page,
                    state,
                    PaddingValues(),
                    onBack = {},
                    onOpenTransactions = { filter, day -> opened += filter to day },
                )
            }
        }
    }

    private fun String.nbsp() = replace(' ', ' ')

    private val cardChart = hasContentDescription("no fim ${formatEuros(cardBalances().last().second)}", substring = true)

    @Test
    fun balanceChartSwitchesAccount() {
        showPage(AnalysisPage.BALANCE, twoAccountsAnalysisState())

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
        showPage(AnalysisPage.BALANCE, twoAccountsAnalysisState(valid = false))

        compose.onNodeWithText("Cartão refeição").performScrollTo().performClick()

        waitFor("O saldo do cartão precisa do extrato completo, desde a criação do cartão")
        compose.onNode(cardChart).assertDoesNotExist()
    }

    @Test
    fun withOneAccountTheBalanceHasNoChoice() {
        showPage(AnalysisPage.BALANCE, sampleAnalysisState())

        compose.onNodeWithText("Saldo ao longo do tempo").assertExists()
        compose.onNodeWithText("Cartão refeição").assertDoesNotExist()
        compose.onNodeWithText("Conta à ordem").assertDoesNotExist()
    }

    @Test
    fun theBalancePageAlsoShowsTheBettingBalance() {
        showPage(AnalysisPage.BALANCE, sampleAnalysisState())
        compose.onNodeWithText("Apostas").performScrollTo().assertExists()
    }

    @Test
    fun settlePageTexts() {
        showPage(AnalysisPage.SETTLE, peopleAnalysisState())

        compose.onAllNodesWithText("Acertos").onFirst().assertIsDisplayed()
        compose.onNodeWithText("A Mãe deve-te 23,40 €").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Contas certas com a Avó").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Deves 5,00 € ao Pai").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("A Mãe deve-te 23,40 €").performClick()
        assertEquals(listOf<Pair<TransactionFilter, LocalDate?>>(TransactionFilter(personId = 1) to null), opened)
    }

    @Test
    fun withoutPeopleTheSettlePageHasNoBalances() {
        showPage(AnalysisPage.SETTLE, sampleAnalysisState())
        compose.onNodeWithText("Reembolsos e devoluções").performScrollTo()
        compose.onNodeWithText("deve-te", substring = true).assertDoesNotExist()
    }

    @Test
    fun fixedPageWithoutFixedCostsSaysSo() {
        val state = sampleAnalysisState()
        showPage(AnalysisPage.FIXED, state.copy(analysis = state.analysis!!.copy(recurring = emptyList())))
        compose.onNodeWithText("Sem dados neste mês").assertIsDisplayed()
    }

}
