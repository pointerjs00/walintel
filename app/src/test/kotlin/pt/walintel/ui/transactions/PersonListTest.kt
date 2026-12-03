package pt.walintel.ui.transactions

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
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
import pt.walintel.categorizing.RuleLearner
import pt.walintel.data.RefundRepository
import pt.walintel.data.RuleRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.TransactionFilter
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.PersonEntity
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.own
import pt.walintel.ui.theme.WalIntelTheme
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * People in the movements list: the selection's «É de…», the list of one person (its chip, header
 * and menu), on a real (in-memory) database. Synthetic data: invented shops and people.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w400dp-h860dp")
class PersonListTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: WalIntelDatabase
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = ViewModelStore()

    private var mae = 0L
    private var pai = 0L

    @Before
    fun setUp() = runBlocking {
        db = TestDatabase.create()
        db.categoryDao().insertAll(SampleCategories)
        db.transactionDao().insertAll(sampleItems().map { it.transaction })
        mae = db.personDao().insert(PersonEntity(name = "Mãe"))
        pai = db.personDao().insert(PersonEntity(name = "Pai"))
    }

    @After
    fun tearDown() {
        closeAfterViewModels(db, store, appScope)
    }

    private fun start(filter: TransactionFilter = TransactionFilter()): TransactionsViewModel {
        val viewModel = store.own(transactionsViewModel(db, appScope, filter))
        val detail = store.own(detailViewModel(db, appScope))
        compose.setContent {
            WalIntelTheme { TransactionsDestination(filter, PaddingValues(), viewModel, detail) }
        }
        return viewModel
    }

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text, substring = true), timeoutMillis = 5_000)

    private fun gone(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isEmpty()

    /** Waits for [condition], idling the main looper (where the view models' states arrive) on each check. */
    private fun settle(condition: () -> Boolean) = compose.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun tx(id: Long) = runBlocking { db.transactionDao().get(id)!! }

    private fun people() = runBlocking { db.personDao().getAll() }

    @Test
    fun multiSelectAssignsOnlyDebits() {
        start()
        waitFor("Pingo Doce M")

        // Two purchases and the transfer from Fulano de Tal (id 3).
        compose.onAllNodesWithText("Pingo Doce M")[0].performTouchInput { longClick() }
        waitFor("1 selecionado")
        compose.onNodeWithText("Cafe Central").performClick()
        compose.onNodeWithText("Fulano de Tal").performClick()
        waitFor("3 selecionados")

        compose.onNodeWithContentDescription("É de…").performClick()
        waitFor("De quem é?")
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Pai").performClick()

        // Frame by frame, so the snackbar's seconds do not pass in one idle.
        compose.waitUntil(5_000) {
            compose.mainClock.advanceTimeByFrame()
            !gone("2 compras marcadas")
        }
        compose.onNodeWithText("2 compras marcadas. 1 entrada ficou de fora.").assertExists()
        compose.mainClock.autoAdvance = true
        assertEquals(pai, tx(1).personId)
        assertEquals(pai, tx(2).personId)
        assertNull(tx(3).personId)
        settle { gone("selecionado") }
    }

    @Test
    fun multiSelectSkipsRefundedPurchases() {
        // The Tasca (id 4) has the transfer (id 3) linked as its refund.
        runBlocking { RefundRepository(db, RuleLearner(db, RuleRepository(db, TestClock))).link(3, 4) }
        start()
        waitFor("Pingo Doce M")

        compose.onAllNodesWithText("Pingo Doce M")[0].performTouchInput { longClick() }
        waitFor("1 selecionado")
        compose.onNodeWithText("Cafe Central").performClick()
        compose.onNodeWithText("Tasca do Bairro").performClick()
        compose.onNodeWithText("Empresa Ficticia Lda").performClick()
        waitFor("4 selecionados")

        compose.onNodeWithContentDescription("É de…").performClick()
        waitFor("De quem é?")
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Pai").performClick()

        compose.waitUntil(5_000) {
            compose.mainClock.advanceTimeByFrame()
            !gone("2 compras marcadas")
        }
        compose.onNodeWithText("2 compras marcadas. 1 entrada e 1 compra com reembolso ficaram de fora.").assertExists()
        compose.mainClock.autoAdvance = true
        assertEquals(pai, tx(1).personId)
        assertEquals(pai, tx(2).personId)
        assertNull(tx(4).personId)
        assertNull(tx(5).personId)
        // The refund is still linked.
        assertEquals(mapOf(3L to 4L), runBlocking { db.refundLinkDao().observeAll().first() }.associate { it.creditId to it.expenseId })
    }

    @Test
    fun personFilterChipAndHeader() {
        runBlocking {
            // The Mãe's: Pingo Doce (23,50 €), 5,00 € of the Tasca (12,40 €), and a payment of 50,00 €.
            db.transactionDao().setPerson(listOf(1, 3, 4), mae)
            db.transactionDao().setPersonShare(4, 500)
        }
        start(TransactionFilter(personId = mae))

        waitFor("Deves 21,50 € à Mãe")
        compose.onNodeWithText("De: Mãe").assertIsDisplayed()
        compose.onNodeWithText("Total das compras").assertIsDisplayed()
        compose.onNodeWithText("28,50 €").assertIsDisplayed()
        compose.onNodeWithText("Total pago").assertIsDisplayed()
        compose.onNodeWithText("50,00 €").assertIsDisplayed()
        // Only hers.
        waitFor("Tasca do Bairro")
        assertTrue(gone("Clube Vila"))

        // The chip takes itself off: back to everyone's movements, without the header.
        compose.onNodeWithText("De: Mãe").performClick()
        waitFor("Clube Vila")
        assertTrue(gone("Total das compras"))
        assertTrue(gone("De: Mãe"))
    }

    @Test
    fun deletePersonOnlyWhenEmpty() {
        runBlocking { db.transactionDao().setPerson(listOf(1), mae) }
        start(TransactionFilter(personId = mae))
        waitFor("A Mãe deve-te 23,50 €")

        compose.onNodeWithContentDescription("Mais opções").performClick()
        compose.onNodeWithText("Apagar pessoa").assertIsNotEnabled()
        compose.onNodeWithText("Apagar pessoa").performClick()
        compose.waitForIdle()
        assertEquals(2, people().size)
    }

    @Test
    fun deletingAPersonWithoutMovements() {
        val viewModel = start(TransactionFilter(personId = pai))
        waitFor("Contas certas com o Pai")

        compose.onNodeWithContentDescription("Mais opções").performClick()
        compose.onNodeWithText("Apagar pessoa").assertIsEnabled().performClick()

        settle { people().none { it.id == pai } }
        // The filter goes with the person.
        settle { viewModel.state.value.filter.personId == null }
        waitFor("Tasca do Bairro")
        assertTrue(gone("De: Pai"))
    }

    @Test
    fun theAccountChipIsRightAfterTheMonth() {
        start()
        waitFor("Pingo Doce M")

        // «Conta» comes right after «Mês» (at 400dp it starts at the screen's edge, so the row
        // shows it can scroll).
        val month = compose.onNodeWithText("Mês").fetchSemanticsNode().boundsInRoot
        val account = compose.onNodeWithText("Conta").fetchSemanticsNode().boundsInRoot
        assertTrue(account.left > month.right, "Conta at $account, Mês at $month")
        compose.onNodeWithText("Conta").assertIsDisplayed()
    }
}
