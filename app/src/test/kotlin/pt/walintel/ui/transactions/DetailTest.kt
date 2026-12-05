package pt.walintel.ui.transactions

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import android.os.Looper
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import pt.walintel.categorizing.RuleLearner
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.statement.Account
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.db.TransactionWithCategory
import pt.walintel.data.RuleRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.own
import pt.walintel.data.testSeeder
import pt.walintel.data.testTransaction
import pt.walintel.ui.theme.WalIntelTheme
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The movement detail on its real view model and a real (in-memory) database with the defaults. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h2400dp")
class DetailTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: WalIntelDatabase
    private lateinit var skal: List<Long>
    private var salary = 0L
    private var groceries = 0L
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = ViewModelStore()

    @Before
    fun setUp() = runBlocking {
        db = TestDatabase.create()
        testSeeder(db).seedIfEmpty()
        groceries = db.categoryDao().observeAll(true).first().single { it.name == "Supermercado" }.id
        // Three non-manual, uncategorized movements from the same (invented) shop, and a salary.
        skal = db.transactionDao().insertAll(
            (1..3).map { n ->
                testTransaction(description = "COMPRA PADARIA AURORA 12345$n/01", merchant = "PADARIA AURORA", orderInDay = n)
            },
        )
        salary = db.transactionDao().insertAll(
            listOf(
                testTransaction(
                    description = "ORDENADO EMPRESA FICTICIA LDA",
                    amountCents = 145_000,
                    merchant = "EMPRESA FICTICIA LDA",
                    counterparty = "EMPRESA FICTICIA LDA",
                    orderInDay = 9,
                ).copy(kind = TransactionKind.SALARY),
            ),
        ).single()
        // As after an import: the default rules have had their say (the salary goes to
        // Ordenado; no rule knows PADARIA AURORA).
        RuleLearner(db, RuleRepository(db, TestClock)).reapplyRules()
        Unit
    }

    @After
    fun tearDown() {
        closeAfterViewModels(db, store, appScope)
    }

    private fun show(txId: Long, name: String): DetailViewModel {
        val viewModel = store.own(detailViewModel(db, appScope))
        val snackbar = SnackbarHostState()
        compose.setContent {
            WalIntelTheme {
                Box(Modifier.fillMaxSize()) {
                    TransactionDetail(viewModel, snackbar)
                    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
                }
            }
        }
        compose.runOnIdle { viewModel.open(txId) }
        compose.waitUntilAtLeastOneExists(hasText(name), timeoutMillis = 5_000)
        return viewModel
    }

    private fun chooseGroceries() {
        compose.onNodeWithText("Categoria").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Supermercado"), timeoutMillis = 5_000)
        compose.onNodeWithText("Supermercado").performClick()
    }

    /** Waits for [condition] while letting the UI (animations, main-thread work) run. */
    private fun settle(condition: () -> Boolean) = compose.waitUntil(5_000) {
        compose.waitForIdle()
        condition()
    }

    private fun gone(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isEmpty()

    /** Puts movement [id] by hand in Supermercado, before the screen opens. */
    private fun manual(id: Long) = runBlocking { db.transactionDao().setCategory(id, groceries, true) }

    private fun tx(id: Long) = runBlocking { db.transactionDao().get(id)!! }

    private fun learnedRules() = runBlocking { db.ruleDao().getAll().filter { it.origin == RuleOrigin.LEARNED } }

    @Test
    fun choosingACategoryAsksAboutTheOtherSimilarMovements() {
        show(skal[0], "Padaria Aurora")

        chooseGroceries()

        compose.waitUntilAtLeastOneExists(hasText("Há mais 2 movimentos assim.", substring = true), timeoutMillis = 5_000)
        compose.onNodeWithText("Sempre que aparecer \"Padaria Aurora\"?").assertIsDisplayed()
        compose.onNodeWithText("Sim, sempre").assertIsDisplayed()
        compose.onNodeWithText("Só este").assertIsDisplayed()
    }

    @Test
    fun alwaysLearnsTheRuleAndMovesAllThree() {
        show(skal[0], "Padaria Aurora")
        chooseGroceries()
        compose.waitUntilAtLeastOneExists(hasText("Sim, sempre"), timeoutMillis = 5_000)

        // Frame by frame, so the snackbar's few seconds do not pass in one idle.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Sim, sempre").performClick()

        // The detail slides away, then the count shows above it all.
        compose.waitUntil(5_000) {
            compose.mainClock.advanceTimeByFrame()
            !gone("2 movimentos atualizados")
        }
        compose.onNodeWithText("2 movimentos atualizados").assertIsDisplayed()
        assertTrue(gone("Descrição original"))
        compose.mainClock.autoAdvance = true
        settle { skal.all { tx(it).categoryId == groceries } }
        val rule = learnedRules().single()
        assertEquals("PADARIA AURORA", rule.text)
        assertEquals(RuleField.MERCHANT, rule.field)
        assertEquals(groceries, rule.categoryId)
        assertTrue(tx(skal[0]).categoryManual)
        assertFalse(tx(skal[1]).categoryManual)
        assertFalse(tx(skal[2]).categoryManual)
    }

    @Test
    fun onlyThisMovesJustThatOneByHand() {
        show(skal[0], "Padaria Aurora")
        chooseGroceries()
        compose.waitUntilAtLeastOneExists(hasText("Só este"), timeoutMillis = 5_000)

        compose.onNodeWithText("Só este").performClick()

        settle { tx(skal[0]).categoryId == groceries }
        assertTrue(tx(skal[0]).categoryManual)
        assertNull(tx(skal[1]).categoryId)
        assertNull(tx(skal[2]).categoryId)
        assertTrue(learnedRules().isEmpty())
        settle { gone("Descrição original") }
        assertTrue(gone("atualizado"))
    }

    @Test
    fun dismissingTheQuestionLeavesTheMovementAsItWas() {
        show(skal[0], "Padaria Aurora")
        chooseGroceries()
        compose.waitUntilAtLeastOneExists(hasText("Sim, sempre"), timeoutMillis = 5_000)

        Espresso.pressBack()

        settle { gone("Sim, sempre") }
        assertNull(tx(skal[0]).categoryId)
        assertFalse(tx(skal[0]).categoryManual)
        assertTrue(learnedRules().isEmpty())
        // Still in the detail, to pick again if wanted.
        compose.onNodeWithText("Descrição original").assertIsDisplayed()
    }

    @Test
    fun oneOtherMovementUsesTheSingular() {
        manual(skal[2])
        show(skal[0], "Padaria Aurora")

        chooseGroceries()

        compose.waitUntilAtLeastOneExists(
            hasText("Há mais 1 movimento assim. Passa para Supermercado, e os próximos também."),
            timeoutMillis = 5_000,
        )
    }

    @Test
    fun noOtherMovementSaysOnlyTheNextOnesWillMove() {
        manual(skal[1])
        manual(skal[2])
        show(skal[0], "Padaria Aurora")

        chooseGroceries()

        compose.waitUntilAtLeastOneExists(
            hasText("Os próximos movimentos de Padaria Aurora passam a Supermercado."),
            timeoutMillis = 5_000,
        )
    }

    @Test
    fun resetGivesAManualMovementBackToTheRules() {
        manual(skal[0])
        show(skal[0], "Padaria Aurora")
        compose.onNodeWithText("Escolhida por ti").assertIsDisplayed()

        compose.onNodeWithText("Repor automática").performClick()

        settle { !tx(skal[0]).categoryManual }
        // No rule matches it, so it goes back to uncategorized.
        assertNull(tx(skal[0]).categoryId)
        settle { gone("Escolhida por ti") }
        compose.onNodeWithText("Por classificar").assertIsDisplayed()
    }

    @Test
    fun aSalaryIsCategorizedWithoutAsking() {
        show(salary, "Empresa Ficticia Lda")

        chooseGroceries()

        settle { tx(salary).categoryId == groceries }
        assertTrue(tx(salary).categoryManual)
        compose.waitForIdle()
        assertTrue(gone("Sempre que aparecer"))
        assertTrue(learnedRules().isEmpty())
        // Back in the detail, now showing the new category; nothing else moved, so no snackbar.
        compose.onNodeWithText("Descrição original").assertIsDisplayed()
        settle { !gone("Supermercado") }
        assertTrue(gone("atualizado"))
    }

    @Test
    fun theNoteIsSavedAfterTyping() {
        show(skal[0], "Padaria Aurora")

        compose.onNode(hasSetTextAction()).performTextInput("Jantar de anos")
        compose.waitForIdle()
        assertNull(tx(skal[0]).note)
        // Robolectric's main looper keeps its own clock: move it past the debounce.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(NOTE_DEBOUNCE_MS))

        settle { tx(skal[0]).note == "Jantar de anos" }
        assertTrue(tx(skal[0]).searchText.contains("JANTAR DE ANOS"))
    }

    @Test
    fun closingSavesANoteStillWaiting() {
        val viewModel = show(skal[0], "Padaria Aurora")
        compose.onNode(hasSetTextAction()).performTextInput("Prenda")
        compose.waitForIdle()

        compose.runOnIdle { viewModel.close() }

        settle { tx(skal[0]).note == "Prenda" }
        assertTrue(compose.onAllNodes(hasText("Padaria Aurora")).fetchSemanticsNodes().isEmpty())
    }

    @OptIn(ExperimentalMaterial3Api::class)
    private fun showStatic(item: TransactionWithCategory) {
        compose.setContent {
            WalIntelTheme {
                TransactionDetailSheet(item = item, today = Today, onNoteChange = {}, onCategory = {}, onReset = {}, onDismiss = {})
            }
        }
    }

    @Test
    fun detailShowsTheCardAccountAndItsCalculatedBalance() {
        val card = tx(20, Today, "CANTINA EXEMPLO", -900).copy(account = Account.MEAL_CARD, balanceAfterCents = 7_500)
        showStatic(TransactionWithCategory(card, null))
        compose.onNodeWithText("Mais detalhes").performClick()

        compose.onNodeWithText("Conta").assertExists()
        compose.onNodeWithText("Cartão refeição").assertExists()
        compose.onNodeWithText("Saldo depois (calculado)").assertExists()
        compose.onNodeWithText("Saldo após").assertDoesNotExist()
    }

    @Test
    fun detailShowsTheCheckingAccount() {
        showStatic(TransactionWithCategory(tx(21, Today, "LOJA EXEMPLO", -1_000), null))
        compose.onNodeWithText("Mais detalhes").performClick()

        compose.onNodeWithText("Conta").assertExists()
        compose.onNodeWithText("Conta à ordem").assertExists()
        compose.onNodeWithText("Saldo após").assertExists()
    }
}
