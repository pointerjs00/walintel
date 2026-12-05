package pt.walintel.ui.transactions

import android.app.Application
import androidx.lifecycle.ViewModelStore
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.categorizing.RuleLearner
import pt.walintel.core.analysis.MonthTotal
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.data.RuleRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.clearAndAwait
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.TransactionEntity
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.own
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** What the detail's view model says about a movement's rule and its shop. Invented shops only. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DetailViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var db: WalIntelDatabase
    private val store = ViewModelStore()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        db = TestDatabase.create()
        runBlocking { db.categoryDao().insertAll(SampleCategories) }
    }

    @After
    fun tearDown() {
        store.clearAndAwait(dispatcher.scheduler::runCurrent)
        closeAfterViewModels(db, store, appScope)
        Dispatchers.resetMain()
    }

    private fun viewModel() = store.own(detailViewModel(db, appScope))

    private fun insert(vararg txs: TransactionEntity) = runBlocking { db.transactionDao().insertAll(txs.toList()) }

    private suspend fun ReceiveTurbine<DetailUiState>.awaitState(predicate: (DetailUiState) -> Boolean): DetailUiState {
        while (true) {
            val state = awaitItem()
            if (predicate(state)) return state
        }
    }

    /** A rule «MERCEARIA» → Supermercado, applied as after an import. */
    private fun ruleForMercearia(): Long = runBlocking {
        val id = RuleRepository(db, TestClock).create(
            "MERCEARIA", RuleField.MERCHANT, kind = null, categoryId = Groceries.id, priority = 10, origin = RuleOrigin.MANUAL,
        )
        RuleLearner(db, RuleRepository(db, TestClock)).reapplyRules()
        id
    }

    @Test
    fun aMovementCategorizedByARuleHasThatRule() = runTest(dispatcher) {
        insert(tx(1, Today, "MERCEARIA DO BAIRRO", -1_250))
        val ruleId = ruleForMercearia()
        val vm = viewModel()
        vm.state.test {
            vm.open(1)
            val state = awaitState { it.item?.transaction?.categoryId == Groceries.id }
            val rule = assertNotNull(state.rule)
            assertEquals("MERCEARIA", rule.text)
            assertEquals(ruleId, rule.id)
        }
    }

    @Test
    fun aMovementCategorizedByHandHasNoRule() = runTest(dispatcher) {
        insert(tx(1, Today, "MERCEARIA DO BAIRRO", -1_250))
        ruleForMercearia()
        runBlocking { db.transactionDao().setCategory(1, Groceries.id, manual = true) }
        val vm = viewModel()
        vm.state.test {
            vm.open(1)
            val state = awaitState { it.item != null }
            assertEquals(true, state.item?.transaction?.categoryManual)
            assertNull(state.rule)
        }
    }

    @Test
    fun aShopWithSpendingInThreeMonthsHasSixMonthsOfHistory() = runTest(dispatcher) {
        // Today is 29 November 2026.
        insert(
            tx(1, Today, "PADARIA AURORA", -300, Groceries.id),
            tx(2, Today.minusDays(3), "PADARIA AURORA", -200, Groceries.id, orderInDay = 1),
            tx(3, Today.minusMonths(1), "PADARIA AURORA", -450, Groceries.id),
            tx(4, Today.minusMonths(3), "PADARIA AURORA", -1_000, Groceries.id),
            // Another shop never counts.
            tx(5, Today, "LOJA EXEMPLO", -9_900, Groceries.id, orderInDay = 2),
        )
        val vm = viewModel()
        vm.state.test {
            vm.open(1)
            val state = awaitState { it.item != null && it.merchantHistory != null }
            val history = assertNotNull(state.merchantHistory)
            assertEquals(6, history.size)
            assertEquals(
                listOf(
                    MonthTotal(YearMonth.of(2026, 6), 0),
                    MonthTotal(YearMonth.of(2026, 7), 0),
                    MonthTotal(YearMonth.of(2026, 8), 1_000),
                    MonthTotal(YearMonth.of(2026, 9), 0),
                    MonthTotal(YearMonth.of(2026, 10), 450),
                    MonthTotal(YearMonth.of(2026, 11), 500),
                ),
                history,
            )
            assertEquals(2 to 500L, state.merchantThisMonth)
        }
    }

    @Test
    fun theShopWindowEndsAtTheLatestMonthWithDataNotAtThePhonesDate() = runTest(dispatcher) {
        // Today is 29 November 2026 but the data ends in October: October is «this month».
        insert(
            tx(1, Today.minusMonths(1), "PADARIA AURORA", -300, Groceries.id),
            tx(2, Today.minusMonths(1).minusDays(2), "PADARIA AURORA", -200, Groceries.id, orderInDay = 1),
            tx(3, Today.minusMonths(2), "PADARIA AURORA", -450, Groceries.id),
            tx(4, Today.minusMonths(4), "PADARIA AURORA", -1_000, Groceries.id),
        )
        val vm = viewModel()
        vm.state.test {
            vm.open(1)
            val state = awaitState { it.item != null && it.merchantHistory != null }
            assertEquals(YearMonth.of(2026, 10), assertNotNull(state.merchantHistory).last().month)
            assertEquals(2 to 500L, state.merchantThisMonth)
        }
    }

    @Test
    fun aShopWithSpendingInOneMonthOnlyHasNoHistory() = runTest(dispatcher) {
        insert(
            tx(1, Today, "PADARIA AURORA", -300, Groceries.id),
            tx(2, Today.minusDays(3), "PADARIA AURORA", -200, Groceries.id, orderInDay = 1),
        )
        val vm = viewModel()
        vm.state.test {
            vm.open(1)
            val state = awaitState { it.item != null }
            assertNull(state.merchantHistory)
        }
    }
}
