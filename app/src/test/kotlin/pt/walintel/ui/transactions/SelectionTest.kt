package pt.walintel.ui.transactions

import android.app.Application
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelStore
import androidx.test.espresso.Espresso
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
import pt.walintel.categorizing.RuleLearner
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.CategoryRepository
import pt.walintel.data.RefundRepository
import pt.walintel.data.RuleRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.TransactionFilter
import pt.walintel.data.TransactionRepository
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.own
import pt.walintel.data.testSeeder
import pt.walintel.data.testTransaction
import pt.walintel.ui.theme.WalIntelTheme
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Selecting several movements and categorizing them at once, on a real (in-memory) database. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w400dp-h2400dp")
class SelectionTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: WalIntelDatabase
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = ViewModelStore()

    private var groceries = 0L
    private var leisure = 0L
    private lateinit var skal: List<Long>
    private lateinit var shops: List<Long>
    private var delta = 0L

    @Before
    fun setUp() = runBlocking {
        db = TestDatabase.create()
        testSeeder(db).seedIfEmpty()
        val categories = db.categoryDao().observeAll(true).first().associate { it.name to it.id }
        groceries = categories.getValue("Supermercado")
        leisure = categories.getValue("Lazer e saídas")
        // Invented shops: three from the same one, three different, and one already chosen by hand.
        skal = db.transactionDao().insertAll(
            (1..3).map { testTransaction(description = "COMPRA PADARIA AURORA 12345$it/01", merchant = "PADARIA AURORA", orderInDay = it) },
        )
        shops = db.transactionDao().insertAll(
            listOf("ALFA LDA", "BETA LDA", "GAMA LDA").mapIndexed { i, m ->
                testTransaction(description = "COMPRA $m", merchant = m, orderInDay = 10 + i)
            },
        )
        delta = db.transactionDao().insertAll(
            listOf(testTransaction(description = "COMPRA DELTA LDA", merchant = "DELTA LDA", orderInDay = 20, categoryId = leisure, categoryManual = true)),
        ).single()
        RuleLearner(db, RuleRepository(db, TestClock)).reapplyRules()
        Unit
    }

    @After
    fun tearDown() {
        closeAfterViewModels(db, store, appScope)
    }

    private fun start(filter: TransactionFilter = TransactionFilter()): TransactionsViewModel {
        val learner = RuleLearner(db, RuleRepository(db, TestClock))
        val viewModel = TransactionsViewModel(
            initialFilter = filter,
            transactions = TransactionRepository(db),
            categories = CategoryRepository(db),
            learner = learner,
            appScope = appScope,
            clock = FixedClock,
            computeDispatcher = Dispatchers.Default,
        ).also { store.own(it) }
        val detail = DetailViewModel(TransactionRepository(db), CategoryRepository(db), learner, RefundRepository(db, learner), appScope, FixedClock)
            .also { store.own(it) }
        compose.setContent {
            WalIntelTheme { TransactionsDestination(filter, PaddingValues(), viewModel, detail) }
        }
        waitFor("Alfa Lda")
        return viewModel
    }

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text, substring = true), timeoutMillis = 5_000)

    private fun gone(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isEmpty()

    private fun settle(condition: () -> Boolean) = compose.waitUntil(5_000) {
        compose.waitForIdle()
        condition()
    }

    private fun longPress(name: String) = compose.onAllNodesWithText(name)[0].performTouchInput { longClick() }

    private fun tx(id: Long) = runBlocking { db.transactionDao().get(id)!! }

    private fun learnedRules() = runBlocking { db.ruleDao().getAll().filter { it.origin == RuleOrigin.LEARNED } }

    private fun categorizeAsGroceries(beforePick: () -> Unit = {}) {
        compose.onNodeWithText("Categorizar").performClick()
        waitFor("Escolhe a categoria")
        beforePick()
        compose.onNodeWithText("Supermercado").performClick()
    }

    @Test
    fun longPressSelectsTapTogglesAndBackLeaves() {
        start()

        longPress("Alfa Lda")
        waitFor("1 selecionado")
        compose.onNode(hasContentDescription("Alfa Lda", substring = true) and isOn()).assertIsDisplayed()

        compose.onNodeWithText("Beta Lda").performClick()
        waitFor("2 selecionados")
        // Selecting does not open the detail.
        assertTrue(gone("Descrição original"))

        compose.onNodeWithText("Beta Lda").performClick()
        waitFor("1 selecionado")

        Espresso.pressBack()
        settle { gone("selecionado") }
        compose.onNodeWithText("Movimentos").assertIsDisplayed()
    }

    @Test
    fun selectAllWithTheUncategorizedFilterSelectsOnlyThose() {
        val viewModel = start(TransactionFilter(uncategorizedOnly = true))
        assertTrue(gone("Delta Lda"))

        longPress("Alfa Lda")
        waitFor("1 selecionado")
        compose.onNode(hasContentDescription("Selecionar tudo") or hasText("Selecionar tudo")).performClick()

        waitFor("6 selecionados")
        assertEquals((skal + shops).toSet(), viewModel.selection.value)
        assertFalse(delta in viewModel.selection.value)
    }

    @Test
    fun differentShopsAreCategorizedWithoutAskingAndUndoPutsThemBack() {
        start()
        longPress("Alfa Lda")
        waitFor("1 selecionado")
        compose.onNodeWithText("Beta Lda").performClick()
        compose.onNodeWithText("Gama Lda").performClick()
        waitFor("3 selecionados")

        // Frame by frame, so the snackbar's seconds do not pass in one idle.
        categorizeAsGroceries(beforePick = { compose.mainClock.autoAdvance = false })

        compose.waitUntil(5_000) {
            compose.mainClock.advanceTimeByFrame()
            !gone("3 movimentos categorizados")
        }
        // The selection bar fades out (the snackbar stays for seconds).
        compose.mainClock.advanceTimeBy(1_000)
        assertTrue(gone("selecionado"))
        compose.onNodeWithText("3 movimentos categorizados").assertIsDisplayed()
        assertTrue(gone("Sempre que aparecer"))
        for (id in shops) {
            assertEquals(groceries, tx(id).categoryId)
            assertTrue(tx(id).categoryManual)
        }
        assertTrue(learnedRules().isEmpty())

        compose.onNodeWithText("Desfazer").performClick()
        compose.mainClock.autoAdvance = true

        settle { shops.all { tx(it).categoryId == null } }
        assertTrue(shops.none { tx(it).categoryManual })
    }

    @Test
    fun theSameShopAsksAboutTheOthers() {
        start()
        longPress("Padaria Aurora")
        waitFor("1 selecionado")
        compose.onAllNodesWithText("Padaria Aurora")[1].performClick()
        waitFor("2 selecionados")

        categorizeAsGroceries()

        waitFor("Há mais 1 movimento assim.")
        compose.onNodeWithText("Sempre que aparecer \"Padaria Aurora\"?").assertIsDisplayed()
        compose.onNodeWithText("Só estes").assertIsDisplayed()

        compose.onNodeWithText("Sim, sempre").performClick()

        settle { skal.all { tx(it).categoryId == groceries } }
        assertEquals(groceries, learnedRules().single().categoryId)
        assertEquals(2, skal.count { tx(it).categoryManual })
        settle { gone("selecionado") }
    }

    @Test
    fun onlyTheseLearnsNoRule() {
        start()
        longPress("Padaria Aurora")
        compose.onAllNodesWithText("Padaria Aurora")[1].performClick()
        waitFor("2 selecionados")
        categorizeAsGroceries()
        waitFor("Só estes")

        compose.onNodeWithText("Só estes").performClick()

        settle { skal.count { tx(it).categoryId == groceries } == 2 }
        assertTrue(learnedRules().isEmpty())
        // The list is newest first: the first two rows are the last two inserted.
        assertNull(tx(skal[0]).categoryId)
    }

    /**
     * Two transfers from an invented person, linked as refunds of Delta Lda (in Lazer e saídas).
     */
    private fun linkedCredits(): List<Long> = runBlocking {
        val credits = db.transactionDao().insertAll(
            (1..2).map {
                testTransaction(
                    description = "IPS/RXX-FULANO DE TAL",
                    amountCents = 300L + it,
                    merchant = "FULANO DE TAL",
                    counterparty = "FULANO DE TAL",
                    orderInDay = 30 + it,
                ).copy(kind = TransactionKind.TRANSFER_IN)
            },
        )
        val refunds = RefundRepository(db, RuleLearner(db, RuleRepository(db, TestClock)))
        credits.forEach { refunds.link(it, delta) }
        credits
    }

    /** Frame by frame, so the snackbar's seconds do not pass in one idle. */
    private fun waitForSnackbar(text: String) {
        compose.waitUntil(5_000) {
            compose.mainClock.advanceTimeByFrame()
            !gone(text)
        }
    }

    @Test
    fun onlyLinkedCreditsSayTheyFollowTheirExpense() {
        val credits = linkedCredits()
        start()
        longPress("Fulano de Tal")
        compose.onAllNodesWithText("Fulano de Tal")[1].performClick()
        waitFor("2 selecionados")
        val before = runBlocking { db.transactionDao().observeAll().first() }

        categorizeAsGroceries(beforePick = { compose.mainClock.autoAdvance = false })

        waitForSnackbar("2 reembolsos ligados seguem a despesa. Desliga-os para mudar a categoria.")
        assertTrue(gone("Sempre que aparecer"))
        assertTrue(gone("Desfazer"))
        assertTrue(gone("categorizado"))
        assertTrue(learnedRules().isEmpty())
        assertEquals(before, runBlocking { db.transactionDao().observeAll().first() })
        assertTrue(credits.all { tx(it).categoryId == leisure })
    }

    @Test
    fun aMixedSelectionCategorizesTheRestAndMentionsTheLinkedCredit() {
        val credits = linkedCredits()
        start()
        longPress("Alfa Lda")
        compose.onNodeWithText("Beta Lda").performClick()
        compose.onAllNodesWithText("Fulano de Tal")[0].performClick()
        waitFor("3 selecionados")

        categorizeAsGroceries(beforePick = { compose.mainClock.autoAdvance = false })

        waitForSnackbar(
            "2 movimentos categorizados. 1 reembolso ligado segue a despesa. Desliga-o para mudar a categoria.",
        )
        assertEquals(groceries, tx(shops[0]).categoryId)
        assertEquals(groceries, tx(shops[1]).categoryId)
        assertTrue(credits.all { tx(it).categoryId == leisure })

        compose.onNodeWithText("Desfazer").performClick()
        compose.mainClock.autoAdvance = true
        settle { tx(shops[0]).categoryId == null && tx(shops[1]).categoryId == null }
        assertTrue(credits.all { tx(it).categoryId == leisure })
    }

    @Test
    fun aRuleLearnedWithNothingToMoveCanStillBeUndone() {
        start()
        longPress("Delta Lda")
        waitFor("1 selecionado")
        compose.onNodeWithText("Categorizar").performClick()
        waitFor("Escolhe a categoria")
        // Already there by hand, and no other movement is alike: only the rule is new.
        compose.onNode(hasText("Lazer e saídas") and !hasContentDescription("Delta Lda", substring = true)).performClick()
        waitFor("Sim, sempre")
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Sim, sempre").performClick()

        waitForSnackbar("Regra guardada")
        assertEquals(1, learnedRules().size)
        compose.onNodeWithText("Desfazer").performClick()
        compose.mainClock.autoAdvance = true

        settle { learnedRules().isEmpty() }
        assertEquals(leisure, tx(delta).categoryId)
    }

    private fun isOn() = SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On)
}
