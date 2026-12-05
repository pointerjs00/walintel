package pt.walintel.ui.transactions

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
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
import pt.walintel.categorizing.RuleLearner
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.CategoryRepository
import pt.walintel.data.PersonRepository
import pt.walintel.data.RefundRepository
import pt.walintel.data.RuleRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.TransactionRepository
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.PersonEntity
import pt.walintel.data.db.RefundLinkEntity
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.own
import pt.walintel.data.testSeeder
import pt.walintel.ui.categories.CategoryDraft
import pt.walintel.ui.theme.WalIntelTheme
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** «De onde vem isto?» in the movement detail, on the real view model and an in-memory database. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h2400dp")
class RefundDetailTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: WalIntelDatabase
    private lateinit var refunds: RefundRepository
    private lateinit var learner: RuleLearner
    private var meals = 0L
    private var otherIncome = 0L
    private var groceries = 0L
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = ViewModelStore()

    private val dinner = 101L
    private val oldShop = 102L
    private val ips = 103L
    private val voucher = 105L
    private val salary = 106L

    @Before
    fun setUp() = runBlocking {
        db = TestDatabase.create()
        testSeeder(db).seedIfEmpty()
        val categories = db.categoryDao().observeAll(true).first().associate { it.name to it.id }
        meals = categories.getValue("Refeições")
        otherIncome = categories.getValue("Outras entradas")
        groceries = categories.getValue("Supermercado")
        learner = RuleLearner(db, RuleRepository(db, TestClock))
        refunds = RefundRepository(db, learner)
        db.transactionDao().insertAll(
            listOf(
                // Synthetic: an invented restaurant, shop and person.
                tx(dinner, LocalDate.of(2026, 11, 18), "TASCA FICTICIA", -8_000, meals),
                tx(oldShop, LocalDate.of(2026, 10, 1), "LOJA ANTIGA", -2_000, meals),
                tx(
                    ips, LocalDate.of(2026, 11, 20), "FULANO DE TAL", 6_000,
                    kind = TransactionKind.TRANSFER_IN,
                    counterparty = "Fulano de Tal",
                    description = "IPS/RXX-Fulano de Tal",
                ),
                // A shop's refund: not a transfer.
                tx(
                    voucher, LocalDate.of(2026, 11, 21), "MB CREDIT VOUCHER", 6_490,
                    kind = TransactionKind.OTHER,
                    description = "MB CREDIT VOUCHER 1234567/00",
                ),
                tx(
                    salary, LocalDate.of(2026, 11, 25), "EMPRESA FICTICIA", 120_000,
                    kind = TransactionKind.SALARY,
                    counterparty = "Empresa Ficticia",
                    description = "ORDENADO EMPRESA FICTICIA",
                ),
            ),
        )
        // The dinner's category is the user's, so the rules leave it there.
        db.transactionDao().setCategory(dinner, meals, manual = true)
    }

    @After
    fun tearDown() {
        closeAfterViewModels(db, store, appScope)
    }

    private fun show(txId: Long): DetailViewModel {
        val viewModel = store.own(
            DetailViewModel(
                TransactionRepository(db), CategoryRepository(db), learner, RuleRepository(db, TestClock), refunds,
                PersonRepository(db, learner), appScope, FixedClock,
            ),
        )
        val snackbar = SnackbarHostState()
        compose.setContent {
            WalIntelTheme {
                Box(Modifier.fillMaxSize()) {
                    TransactionDetail(viewModel, snackbar)
                    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
                }
            }
        }
        open(viewModel, txId)
        return viewModel
    }

    private fun open(viewModel: DetailViewModel, txId: Long) {
        compose.runOnIdle { viewModel.open(txId) }
        waitFor("Descrição original")
    }

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text, substring = true), timeoutMillis = 5_000)

    /** Waits for the split's bar, which reads its sums as one sentence ([text]). */
    private fun waitForSummary(text: String) =
        compose.waitUntilAtLeastOneExists(hasContentDescription(text, substring = true), timeoutMillis = 5_000)

    private fun settle(condition: () -> Boolean) = compose.waitUntil(5_000) {
        compose.waitForIdle()
        condition()
    }

    private fun gone(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isEmpty()

    private fun tx(id: Long) = runBlocking { db.transactionDao().get(id)!! }

    private fun links() = runBlocking { refunds.observeAll().first() }

    @Test
    fun anUncategorizedIncomingTransferAsksWhereItComesFrom() {
        show(ips)

        compose.onNodeWithText("De onde vem isto?").assertIsDisplayed()
        compose.onNodeWithText("É reembolso de…").assertIsDisplayed()
        compose.onNodeWithText("É rendimento").assertIsDisplayed()
    }

    @Test
    fun aPaymentFromSomeoneNeverAsksNorOffersToLink() {
        runBlocking {
            val mae = db.personDao().insert(PersonEntity(name = "Mãe"))
            db.transactionDao().setPerson(listOf(ips), mae)
        }
        show(ips)
        assertTrue(gone("De onde vem isto?"))
        assertTrue(gone("É reembolso de…"))
        assertTrue(gone("Ligar a uma despesa"))
    }

    @Test
    fun theSplitOfASharedPurchaseCountsOnlyTheOwnShare() {
        val shared = 110L
        val refund = 111L
        runBlocking {
            val mae = db.personDao().insert(PersonEntity(name = "Mãe"))
            db.transactionDao().insertAll(
                listOf(
                    // 50 €, 30 € of it the Mãe's; then a refund of 10 €.
                    tx(shared, LocalDate.of(2026, 11, 19), "LOJA PARTILHADA", -5_000, meals)
                        .copy(personId = mae, personShareCents = 3_000),
                    tx(refund, LocalDate.of(2026, 11, 20), "SICRANO", 1_000, kind = TransactionKind.TRANSFER_IN, orderInDay = 1),
                ),
            )
            // Stored before a purchase of someone stopped taking refunds: the detail still adds up.
            db.refundLinkDao().upsert(RefundLinkEntity(refund, shared))
        }
        show(shared)

        waitForSummary("Pagaste 20,00 €, recebeste 10,00 € → a tua parte: 10,00 €")
    }

    @Test
    fun anUncategorizedCreditThatIsNotATransferAsksToo() {
        show(voucher)

        compose.onNodeWithText("De onde vem isto?").assertIsDisplayed()
        compose.onNodeWithText("É reembolso de…").assertIsDisplayed()
        compose.onNodeWithText("É rendimento").assertIsDisplayed()
        assertTrue(gone("Ligar a uma despesa"))
    }

    @Test
    fun aCreditCategorizedByARuleOffersToLink() {
        categorizeVoucherByRule()
        show(voucher)

        waitFor("Ligar a uma despesa")
        assertTrue(gone("De onde vem isto?"))
    }

    @Test
    fun aCreditCategorizedByHandOffersToLinkToo() {
        runBlocking { db.transactionDao().setCategory(voucher, groceries, manual = true) }
        show(voucher)

        waitFor("Ligar a uma despesa")
        compose.onNodeWithText("Escolhida por ti").assertIsDisplayed()
        assertTrue(gone("De onde vem isto?"))
    }

    @Test
    fun aCreditInAnIncomeCategoryDoesNotOfferToLink() {
        runBlocking { db.transactionDao().setCategory(voucher, otherIncome, manual = true) }
        show(voucher)

        compose.onNodeWithText("Outras entradas").assertIsDisplayed()
        assertTrue(gone("Ligar a uma despesa"))
        assertTrue(gone("De onde vem isto?"))
    }

    @Test
    fun aDebitDoesNotAsk() {
        runBlocking { db.transactionDao().setCategory(dinner, null, manual = false) }
        show(dinner)

        assertTrue(gone("De onde vem isto?"))
        assertTrue(gone("Ligar a uma despesa"))
    }

    @Test
    fun aSalaryNeverAsksNorOffersToLink() {
        show(salary)
        assertTrue(gone("De onde vem isto?"))
        assertTrue(gone("Ligar a uma despesa"))
    }

    @Test
    fun aCategorizedSalaryDoesNotOfferToLinkEither() {
        runBlocking { db.transactionDao().setCategory(salary, otherIncome, manual = true) }
        show(salary)
        assertTrue(gone("De onde vem isto?"))
        assertTrue(gone("Ligar a uma despesa"))
    }

    @Test
    fun linkingACategorizedCreditTakesTheExpenseCategoryAndUnlinkingGivesItBackToTheRules() {
        categorizeVoucherByRule()
        val viewModel = show(voucher)
        compose.onNodeWithText("Ligar a uma despesa").performClick()
        waitFor("Tasca Ficticia")

        compose.onNodeWithText("Tasca Ficticia").performClick()

        settle { links()[voucher] == dinner }
        settle { tx(voucher).categoryId == meals }
        assertTrue(tx(voucher).categoryManual)

        open(viewModel, voucher)
        compose.onNodeWithText("Desligar").performClick()

        // The rules decide again: here the rule puts it back where it was.
        settle { links().isEmpty() && tx(voucher).categoryId == groceries }
        assertFalse(tx(voucher).categoryManual)
        waitFor("Ligar a uma despesa")
    }

    /** A rule for the voucher's merchant, applied: its category is automatic. */
    private fun categorizeVoucherByRule() = runBlocking {
        RuleRepository(db, TestClock).create(
            "MB CREDIT VOUCHER", RuleField.MERCHANT, kind = null, categoryId = groceries, priority = 10, origin = RuleOrigin.MANUAL,
        )
        learner.reapplyRules()
        check(tx(voucher).categoryId == groceries && !tx(voucher).categoryManual)
    }

    @Test
    fun choosingTheDinnerLinksItAndTheDinnerShowsTheSplit() {
        val viewModel = show(ips)
        compose.onNodeWithText("É reembolso de…").performClick()
        waitFor("Tasca Ficticia")
        // More than 30 days before the transfer.
        assertTrue(gone("Loja Antiga"))

        // Frame by frame, so the snackbar's few seconds do not pass in one idle.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Tasca Ficticia").performClick()
        compose.waitUntil(5_000) {
            compose.mainClock.advanceTimeByFrame()
            !gone("Ligado a Tasca Ficticia")
        }
        assertTrue(gone("Descrição original"))
        compose.mainClock.autoAdvance = true

        assertEquals(mapOf(ips to dinner), links())
        assertEquals(meals, tx(ips).categoryId)
        assertTrue(tx(ips).categoryManual)

        open(viewModel, dinner)
        waitForSummary("Pagaste 80,00 €, recebeste 60,00 € → a tua parte: 20,00 €")
    }

    @Test
    fun aLinkedCreditSaysWhatItRefundsAndUnlinks() {
        runBlocking { refunds.link(ips, dinner) }
        show(ips)

        compose.onNodeWithText("Reembolso de Tasca Ficticia (18 nov)").assertIsDisplayed()
        // Its category is the expense's: it is not changed from here.
        compose.onNodeWithText("Segue a categoria da despesa").assertIsDisplayed()
        assertTrue(gone("Repor automática"))
        compose.onNodeWithText("Categoria").performClick()
        compose.waitForIdle()
        assertTrue(gone("Escolhe a categoria"))

        compose.onNodeWithText("Desligar").performClick()

        settle { links().isEmpty() && tx(ips).categoryId == null }
        assertFalse(tx(ips).categoryManual)
        // Back to the question.
        waitFor("De onde vem isto?")
        waitFor("Por classificar")
    }

    @Test
    fun incomeOffersOnlyIncomeCategoriesAndAsksNoRule() {
        show(ips)
        compose.onNodeWithText("É rendimento").performClick()
        waitFor("Outras entradas")
        assertTrue(gone("Refeições"))
        assertTrue(gone("Transferências próprias"))

        compose.onNodeWithText("Outras entradas").performClick()

        settle { tx(ips).categoryId == otherIncome }
        assertTrue(tx(ips).categoryManual)
        settle { gone("De onde vem isto?") }
        assertTrue(gone("Ligar a uma despesa"))
        assertTrue(gone("Sempre que aparecer"))
        assertTrue(runBlocking { db.ruleDao().getAll().none { it.origin == RuleOrigin.LEARNED } })
        assertTrue(links().isEmpty())
    }

    @Test
    fun receivingMoreThanWasPaidSaysByHowMuch() {
        runBlocking {
            refunds.link(ips, dinner)
            db.transactionDao().insertAll(
                listOf(
                    tx(104L, LocalDate.of(2026, 11, 21), "SICRANO", 2_500, kind = TransactionKind.TRANSFER_IN, orderInDay = 1),
                ),
            )
            refunds.link(104L, dinner)
        }
        show(dinner)

        waitFor("Pagaste 80,00 €, recebeste 85,00 € → recebeste mais 5,00 € do que pagaste.")
        assertTrue(gone("a tua parte"))
    }

    @Test
    fun receivingExactlyWhatWasPaidLeavesAShareOfZero() {
        runBlocking {
            refunds.link(ips, dinner)
            db.transactionDao().insertAll(
                listOf(
                    tx(104L, LocalDate.of(2026, 11, 21), "SICRANO", 2_000, kind = TransactionKind.TRANSFER_IN, orderInDay = 1),
                ),
            )
            refunds.link(104L, dinner)
        }
        show(dinner)

        waitForSummary("Pagaste 80,00 €, recebeste 80,00 € → a tua parte: 0,00 €")
    }

    @Test
    fun aCategoryCreatedFromIncomeIsIncome() {
        show(ips)
        compose.onNodeWithText("É rendimento").performClick()
        waitFor("Nova")
        compose.onNodeWithText("Nova").performClick()
        waitFor("Gravar")
        // The type is settled: nothing to choose.
        assertTrue(gone("Fora das contas"))

        compose.onNode(hasSetTextAction() and hasText("Nome")).performTextInput("Explicações")
        compose.onNodeWithText("Gravar").performClick()

        settle { tx(ips).categoryId != null }
        val created = runBlocking { db.categoryDao().observeAll(true).first().single { it.name == "Explicações" } }
        assertEquals(CategoryType.INCOME, created.type)
        assertEquals(created.id, tx(ips).categoryId)
        assertTrue(tx(ips).categoryManual)
        assertTrue(gone("Sempre que aparecer"))
    }

    @Test
    fun theIncomeFlowNeverCreatesAnotherType() {
        val viewModel = show(ips)
        compose.runOnIdle {
            viewModel.openIncomePicker()
            viewModel.closePicker()
            viewModel.createCategory(CategoryDraft(name = "Explicações", type = CategoryType.EXPENSE))
        }

        settle { tx(ips).categoryId != null }
        val created = runBlocking { db.categoryDao().observeAll(true).first().single { it.name == "Explicações" } }
        assertEquals(CategoryType.INCOME, created.type)
    }

    @Test
    fun aPurchaseOfSomeoneIsNeverOfferedAsTheExpenseOfARefund() {
        runBlocking {
            val tia = db.personDao().insert(PersonEntity(name = "Tia"))
            db.transactionDao().setPerson(listOf(dinner), tia)
            // Even when only part of it is theirs.
            db.transactionDao().setPersonShare(dinner, 2_000)
        }
        val viewModel = show(ips)

        compose.onNodeWithText("É reembolso de…").performClick()

        waitFor("Não há despesas nos 30 dias antes desta entrada.")
        assertEquals(emptyList(), viewModel.state.value.refundCandidates)
    }

    @Test
    fun withoutExpensesTheSheetSaysSo() {
        runBlocking { db.openHelper.writableDatabase.execSQL("DELETE FROM transactions WHERE id = $dinner") }
        show(ips)

        compose.onNodeWithText("É reembolso de…").performClick()

        waitFor("Não há despesas nos 30 dias antes desta entrada.")
        assertNull(tx(ips).categoryId)
    }
}
