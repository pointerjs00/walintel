package pt.walintel.ui.home

import android.app.Application
import androidx.lifecycle.ViewModelStore
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import pt.walintel.analysis.AnalysisRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TipRepository
import pt.walintel.data.TransactionRepository
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.core.statement.Account
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.BudgetRepository
import pt.walintel.data.CategoryRepository
import pt.walintel.data.TestDatabase
import pt.walintel.data.clearAndAwait
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.testImporter
import pt.walintel.data.testSeeder
import pt.walintel.data.testTransaction
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class HomeViewModelTest {
    private lateinit var db: WalIntelDatabase

    private val store = ViewModelStore()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = TestDatabase.create()
        runBlocking { testSeeder(db).seedIfEmpty() }
    }

    @After
    fun tearDown() {
        // Stops the view model's queries and the shared analysis before the database goes.
        store.clearAndAwait()
        closeAfterViewModels(db, store, appScope)
        Dispatchers.resetMain()
    }

    private fun import(vararg rows: List<String?>) = runBlocking {
        val clock = Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC)
        testImporter(db, clock).import(statementOf(*rows), "extrato.xlsx")
    }

    private fun viewModel() = homeViewModel(store, db, appScope)

    /** Skips states until one matches: the database answers on its own threads. */
    private suspend fun ReceiveTurbine<HomeUiState>.awaitState(predicate: (HomeUiState) -> Boolean): HomeUiState {
        while (true) {
            val state = awaitItem()
            if (predicate(state)) return state
        }
    }

    @Test
    fun opensOnTheMonthOfTheLatestMovementWithBalanceAndSummary() = runTest {
        import(R1, R2, R3)
        viewModel().state.test {
            val state = awaitState { it.loaded && it.summary != null }
            assertTrue(state.hasData)
            assertEquals(November, state.month)
            assertEquals(November, state.firstMonth)
            assertEquals(November, state.lastMonth)
            assertEquals(116_800, state.balanceCents)
            assertEquals(LocalDate.of(2026, 11, 29), state.balanceDate)
            assertEquals(HomeToday, state.today)
            assertEquals(6_200, state.summary!!.outCents)
            assertEquals(5_000, state.summary!!.inCents)
            assertEquals(1, state.uncategorizedCount)
            assertTrue(state.categories.isNotEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }

    /** Card movements as the importer stores them: [balance] is the running sum from the card's start. */
    private fun insertCard(vararg rows: Triple<LocalDate, Long, Long>) = runBlocking {
        db.transactionDao().insertAll(
            rows.mapIndexed { i, (date, amount, balance) ->
                testTransaction("CARTAO $i", amount, date, merchant = "RESTAURANTE FICTICIO", key = "MC|$i").copy(
                    account = Account.MEAL_CARD,
                    kind = if (amount > 0) TransactionKind.MEAL_CARD_LOAD else TransactionKind.PURCHASE,
                    balanceAfterCents = balance,
                )
            },
        )
    }

    @Test
    fun homeShowsBothBalances() = runTest {
        import(R1, R2, R3)
        // The card's last movement is after the account's: it must not become the account's balance.
        insertCard(
            Triple(LocalDate.of(2026, 11, 1), 10_000, 10_000),
            Triple(LocalDate.of(2026, 11, 30), -1_000, 9_000),
        )
        viewModel().state.test {
            val state = awaitState { it.loaded && it.summary != null && it.cardBalanceCents != null }
            assertEquals(116_800, state.balanceCents)
            assertEquals(LocalDate.of(2026, 11, 29), state.balanceDate)
            assertEquals(9_000, state.cardBalanceCents)
            assertEquals(LocalDate.of(2026, 11, 30), state.cardBalanceDate)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun homeHidesInvalidCardBalance() = runTest {
        import(R1, R2, R3)
        // A purchase before any load: the stored card movements do not start at the card's start.
        insertCard(Triple(LocalDate.of(2026, 11, 30), -1_000, -1_000))
        viewModel().state.test {
            val state = awaitState { it.loaded && it.summary != null }
            assertEquals(116_800, state.balanceCents)
            assertEquals(LocalDate.of(2026, 11, 29), state.balanceDate)
            assertNull(state.cardBalanceCents)
            assertNull(state.cardBalanceDate)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun theCardBalanceDoesNotWaitForTheMonthOnScreen() = runTest {
        import(R1, R2, R3)
        insertCard(
            Triple(LocalDate.of(2026, 11, 1), 10_000, 10_000),
            Triple(LocalDate.of(2026, 11, 30), -1_000, 9_000),
        )
        // The month on screen never loads: the card's balance shows all the same.
        val failing = AnalysisRepository(
            flow { throw IllegalStateException("database is busy") },
            emptyFlow(),
            appScope,
            Dispatchers.Default,
            onError = {},
            retryDelayMillis = { 60_000 },
        )
        val vm = ViewModelProvider.create(
            store,
            viewModelFactory {
                initializer {
                    HomeViewModel(
                        TransactionRepository(db),
                        CategoryRepository(db),
                        failing,
                        TipRepository(db.dismissedTipDao(), TestClock),
                        HomeClock,
                        Dispatchers.Default,
                    )
                }
            },
        )[HomeViewModel::class]
        vm.state.test {
            val state = awaitState { it.loaded && November in it.failedMonths && it.cardBalanceCents != null }
            assertNull(state.summary)
            assertEquals(9_000, state.cardBalanceCents)
            assertEquals(LocalDate.of(2026, 11, 30), state.cardBalanceDate)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aCardImportedLaterStillShowsItsMonth() = runTest {
        import(R1, R2, R3)
        insertCard(
            Triple(LocalDate.of(2026, 11, 1), 10_000, 10_000),
            Triple(LocalDate.of(2026, 12, 2), -1_000, 9_000),
        )
        viewModel().state.test {
            val state = awaitState { it.loaded && it.summary != null }
            // The pager reaches the card's month, even though the checking account stops in November.
            assertEquals(YearMonth.of(2026, 12), state.lastMonth)
            assertEquals(YearMonth.of(2026, 12), state.month)
            assertTrue(state.pages.getValue(YearMonth.of(2026, 12)).hasMovements)
            assertNull(state.pages.getValue(YearMonth.of(2026, 12)).pace)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun noMovementsAtAllHasNoData() = runTest {
        viewModel().state.test {
            val state = awaitState { it.loaded }
            assertFalse(state.hasData)
            assertNull(state.month)
            assertNull(state.summary)
            assertNull(state.balanceCents)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun showMonthLoadsThatMonthAndItsNeighboursOnly() = runTest {
        import(SeptemberLine, R1, R2, R3)
        val vm = viewModel()
        vm.state.test {
            val first = awaitState { it.loaded && it.summary != null }
            assertEquals(YearMonth.of(2026, 9), first.firstMonth)
            // November and October before it; September is not loaded yet.
            assertEquals(setOf(YearMonth.of(2026, 10), November), first.pages.keys)
            assertFalse(first.pages.getValue(YearMonth.of(2026, 10)).hasMovements)

            vm.showMonth(YearMonth.of(2026, 9))
            val september = awaitState { it.month == YearMonth.of(2026, 9) && it.summary != null }
            assertEquals(2_000, september.summary!!.outCents)
            assertTrue(september.pages.getValue(YearMonth.of(2026, 9)).hasMovements)
            assertEquals(setOf(YearMonth.of(2026, 9), YearMonth.of(2026, 10)), september.pages.keys)
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun groceriesId() = runBlocking {
        CategoryRepository(db).observeAll().first().single { it.name == "Supermercado" }.id
    }

    @Test
    fun withThePreviousMonthThePageHasThePaceAndTheAverages() = runTest {
        import(OctoberLine, R1, R2, R3)
        viewModel().state.test {
            val state = awaitState { it.loaded && it.pages[November]?.pace?.previousCents != null }
            val page = state.pages.getValue(November)
            val pace = assertNotNull(page.pace)
            assertEquals(29, pace.day)
            assertEquals(6_200, pace.spentCents)
            assertEquals(4_000, pace.previousCents)
            assertEquals(55, pace.changePercent)
            assertEquals(30, page.dailyCumulative.size)
            assertEquals(31, page.previousDailyCumulative!!.size)
            assertEquals(4_000, page.bars.single { it.categoryId == groceriesId() }.averageCents)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun withOneMonthOnlyThereIsNoComparisonAndNoAverage() = runTest {
        import(R1, R2, R3)
        viewModel().state.test {
            val state = awaitState { it.loaded && it.pages[November]?.pace != null }
            val page = state.pages.getValue(November)
            assertNull(page.pace!!.changePercent)
            assertNull(page.previousDailyCumulative)
            assertTrue(page.bars.isNotEmpty())
            assertTrue(page.bars.all { it.averageCents == null })
            assertNull(page.tip)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun budgetsAndTheFirstTipReachThePageAndDismissingSavesTheKey() = runTest {
        import(R1, R2, R3)
        val groceries = groceriesId()
        BudgetRepository(db.budgetDao()).set(groceries, 3_500)
        val vm = viewModel()
        vm.state.test {
            val state = awaitState { it.loaded && it.pages[November]?.tip != null }
            val page = state.pages.getValue(November)
            assertEquals(3_200, page.budgets.single { it.categoryId == groceries }.spentCents)
            val tip = page.tip!!
            assertEquals("budget:$groceries:2026-11:80", tip.key)

            vm.dismissTip(tip.key)

            awaitState { it.pages[November]?.tip == null }
            assertEquals(setOf(tip.key), db.dismissedTipDao().observeAll().first().map { it.key }.toSet())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aBudgetStoredForAnIncomeCategoryIsNotShown() = runTest {
        import(R1, R2, R3)
        val groceries = groceriesId()
        val salary = runBlocking { CategoryRepository(db).observeAll().first().single { it.name == "Ordenado" }.id }
        BudgetRepository(db.budgetDao()).set(groceries, 100_000)
        BudgetRepository(db.budgetDao()).set(salary, 1_000)
        viewModel().state.test {
            val state = awaitState { it.loaded && it.pages[November]?.budgets?.isNotEmpty() == true }
            assertEquals(listOf(groceries), state.pages.getValue(November).budgets.map { it.categoryId })
            cancelAndIgnoreRemainingEvents()
        }
    }
}
