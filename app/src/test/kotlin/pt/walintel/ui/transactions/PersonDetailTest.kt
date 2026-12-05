package pt.walintel.ui.transactions

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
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
import pt.walintel.core.analysis.PersonBalance
import pt.walintel.core.analysis.counterpartyKey
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.RefundRepository
import pt.walintel.data.RuleRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.PersonEntity
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.own
import pt.walintel.data.testSeeder
import pt.walintel.data.testTransaction
import pt.walintel.ui.components.EuroSheetTags
import pt.walintel.ui.home.analysisRepository
import pt.walintel.ui.theme.WalIntelTheme
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Marking a movement as someone else's from its detail, on the real view model and an in-memory
 * database. Synthetic data: invented shops and people.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w400dp-h2400dp")
class PersonDetailTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: WalIntelDatabase
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = ViewModelStore()

    private var groceries = 0L
    private var mae = 0L
    private var purchase = 0L
    private var ownPurchase = 0L
    private var transfer = 0L

    @Before
    fun setUp() = runBlocking {
        db = TestDatabase.create()
        testSeeder(db).seedIfEmpty()
        groceries = db.categoryDao().observeAll(true).first().single { it.name == "Supermercado" }.id
        val ids = db.transactionDao().insertAll(
            listOf(
                testTransaction(
                    description = "COMPRA MERCADO FICTICIO",
                    amountCents = -5_000,
                    bookingDate = LocalDate.of(2026, 11, 10),
                    merchant = "MERCADO FICTICIO",
                    categoryId = groceries,
                    categoryManual = true,
                ),
                testTransaction(
                    description = "COMPRA PADARIA FICTICIA",
                    amountCents = -2_000,
                    bookingDate = LocalDate.of(2026, 11, 11),
                    merchant = "PADARIA FICTICIA",
                    categoryId = groceries,
                    categoryManual = true,
                ),
                testTransaction(
                    description = "IPS/RXX-Fulano de Tal",
                    amountCents = 3_000,
                    bookingDate = LocalDate.of(2026, 11, 20),
                    merchant = "FULANO DE TAL",
                    counterparty = "Fulano de Tal",
                ).copy(kind = TransactionKind.TRANSFER_IN),
            ),
        )
        purchase = ids[0]
        ownPurchase = ids[1]
        transfer = ids[2]
        mae = db.personDao().insert(PersonEntity(name = "Mãe"))
    }

    @After
    fun tearDown() {
        closeAfterViewModels(db, store, appScope)
    }

    private fun show(txId: Long): DetailViewModel {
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
        waitFor("Descrição original")
        return viewModel
    }

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text, substring = true), timeoutMillis = 5_000)

    /** Waits for the split's bar, which reads its sums as one sentence ([text]). */
    private fun waitForSummary(text: String) =
        compose.waitUntilAtLeastOneExists(hasContentDescription(text, substring = true), timeoutMillis = 5_000)

    private fun gone(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isEmpty()

    /** Waits for [condition], idling the main looper (where the view models' states arrive) on each check. */
    private fun settle(condition: () -> Boolean) = compose.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun tx(id: Long) = runBlocking { db.transactionDao().get(id)!! }

    private fun personRules() = runBlocking { db.personRuleDao().getAll() }

    private fun pickMae(offer: String) {
        compose.onNodeWithText(offer).performClick()
        waitFor("De quem é?")
        compose.onNodeWithText("Mãe").performClick()
    }

    @Test
    fun markPurchaseAsPersonsExcludesFromSpend() {
        show(purchase)

        pickMae("É de outra pessoa")

        settle { tx(purchase).personId == mae }
        assertNull(tx(purchase).personShareCents)
        waitForSummary("De: Mãe · parte dela 50,00 €")
        assertTrue(gone("É de outra pessoa"))

        // Análise: the purchase is the Mãe's, so only the 20 € at the bakery are the user's.
        val analysis = runBlocking {
            analysisRepository(db, appScope).observe(YearMonth.of(2026, 11)).first { it.isSuccess }.getOrThrow()
        }
        assertEquals(2_000, analysis.summary.outCents)
        assertEquals(2_000, analysis.summary.expenses.single { it.categoryId == groceries }.totalCents)
        assertEquals(listOf(PersonBalance(mae, owedCents = 5_000, paidCents = 0)), analysis.people)
    }

    @Test
    fun partialShare() {
        runBlocking { db.transactionDao().setPerson(listOf(purchase), mae) }
        show(purchase)
        waitForSummary("De: Mãe · parte dela 50,00 €")

        compose.onNodeWithText("Mudar parte").performClick()
        waitFor("De 0 a 50,00 €. Vazio é a compra toda.")
        // More than the purchase is refused.
        compose.onNodeWithTag(EuroSheetTags.AMOUNT).performTextInput("60")
        compose.onNodeWithTag(EuroSheetTags.SAVE).performClick()
        waitFor("Escreve um valor de 0 a 50,00 €.")
        assertNull(tx(purchase).personShareCents)

        compose.onNodeWithTag(EuroSheetTags.AMOUNT).performTextReplacement("30")
        compose.onNodeWithTag(EuroSheetTags.SAVE).performClick()

        settle { tx(purchase).personShareCents == 3_000L }
        waitForSummary("De: Mãe · parte dela 30,00 €")

        // Cents, with a comma.
        compose.onNodeWithText("Mudar parte").performClick()
        waitFor("De 0 a 50,00 €. Vazio é a compra toda.")
        compose.onNodeWithTag(EuroSheetTags.AMOUNT).performTextReplacement("12,50")
        compose.onNodeWithTag(EuroSheetTags.SAVE).performClick()
        settle { tx(purchase).personShareCents == 1_250L }
        waitForSummary("De: Mãe · parte dela 12,50 €")

        // Nothing of it hers is a share too.
        compose.onNodeWithText("Mudar parte").performClick()
        waitFor("De 0 a 50,00 €. Vazio é a compra toda.")
        compose.onNodeWithTag(EuroSheetTags.AMOUNT).performTextReplacement("0")
        compose.onNodeWithTag(EuroSheetTags.SAVE).performClick()
        settle { tx(purchase).personShareCents == 0L }
        waitForSummary("De: Mãe · parte dela 0,00 €")

        // Empty is the whole purchase again.
        compose.onNodeWithText("Mudar parte").performClick()
        waitFor("De 0 a 50,00 €. Vazio é a compra toda.")
        compose.onNodeWithTag(EuroSheetTags.AMOUNT).performTextReplacement("")
        compose.onNodeWithTag(EuroSheetTags.SAVE).performClick()

        settle { tx(purchase).personShareCents == null }
        waitForSummary("De: Mãe · parte dela 50,00 €")
    }

    @Test
    fun clearingThePersonOffersItAgain() {
        runBlocking { db.transactionDao().setPerson(listOf(purchase), mae) }
        show(purchase)
        waitFor("De: Mãe")

        compose.onNodeWithText("Já não é de ninguém").performClick()

        settle { tx(purchase).personId == null }
        waitFor("É de outra pessoa")
    }

    @Test
    fun paymentWithAlwaysCreatesRule() {
        show(transfer)

        pickMae("Pagamento de…")

        waitFor("Sempre que vier de Fulano de Tal?")
        compose.onNodeWithText("As próximas entradas de Fulano de Tal passam a ser pagamentos da Mãe.").assertExists()
        compose.onNodeWithText("Sim, sempre").performClick()

        settle { tx(transfer).personId == mae }
        settle { personRules().isNotEmpty() }
        val rule = personRules().single()
        assertEquals(counterpartyKey("Fulano de Tal"), rule.counterpartyKey)
        assertEquals(mae, rule.personId)
        waitFor("De: Mãe")
        // Someone's payment is not a refund.
        assertTrue(gone("De onde vem isto?"))
        assertTrue(gone("Ligar a uma despesa"))
    }

    @Test
    fun paymentOnlyThisLearnsNoRule() {
        show(transfer)

        pickMae("Pagamento de…")
        waitFor("Só esta")
        compose.onNodeWithText("Só esta").performClick()

        settle { tx(transfer).personId == mae }
        assertTrue(personRules().isEmpty())
    }

    @Test
    fun aNewPersonFromThePicker() {
        show(purchase)
        compose.onNodeWithText("É de outra pessoa").performClick()
        waitFor("Nova pessoa")
        compose.onNodeWithText("Nova pessoa").performClick()
        waitFor("Criar")
        compose.onNode(hasSetTextAction() and hasText("Nome")).performTextInput("INÊS EXEMPLO")
        compose.onNodeWithText("Criar").performClick()

        settle { tx(purchase).personId != null && tx(purchase).personId != mae }
        val ines = runBlocking { db.personDao().getAll() }.single { it.name == "INÊS EXEMPLO" }
        assertEquals(ines.id, tx(purchase).personId)
        // Not a family word: no article.
        waitForSummary("De: INÊS EXEMPLO · parte: 50,00 €")
    }

    @Test
    fun aLinkedCreditOffersNoPayment() {
        runBlocking {
            RefundRepository(db, RuleLearner(db, RuleRepository(db, TestClock))).link(transfer, ownPurchase)
        }
        show(transfer)
        waitFor("Desligar")
        assertTrue(gone("Pagamento de…"))
    }

    @Test
    fun aRefundedPurchaseIsNotOfferedUntilUnlinked() {
        val refunds = RefundRepository(db, RuleLearner(db, RuleRepository(db, TestClock)))
        runBlocking { refunds.link(transfer, purchase) }
        show(purchase)
        waitForSummary("a tua parte")
        assertTrue(gone("É de outra pessoa"))

        runBlocking { refunds.unlink(transfer) }
        waitFor("É de outra pessoa")
    }

    @Test
    fun aSalaryOffersNoPayment() {
        val salary = runBlocking {
            db.transactionDao().insertAll(
                listOf(
                    testTransaction(
                        description = "ORDENADO EMPRESA FICTICIA",
                        amountCents = 100_000,
                        merchant = "EMPRESA FICTICIA",
                        counterparty = "EMPRESA FICTICIA",
                        orderInDay = 5,
                    ).copy(kind = TransactionKind.SALARY),
                ),
            ).single()
        }
        show(salary)
        assertTrue(gone("Pagamento de…"))
    }
}
