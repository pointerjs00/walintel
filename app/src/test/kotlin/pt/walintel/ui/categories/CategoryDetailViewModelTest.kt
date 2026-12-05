package pt.walintel.ui.categories

import android.app.Application
import androidx.lifecycle.ViewModelStore
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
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
import pt.walintel.analysis.AnalysisRepository
import pt.walintel.analysis.BudgetProgress
import pt.walintel.data.BudgetRepository
import pt.walintel.core.rules.CategoryType
import pt.walintel.data.CategoryRepository
import pt.walintel.data.TestDatabase
import pt.walintel.data.TransactionRepository
import pt.walintel.data.clearAndAwait
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.own
import pt.walintel.data.testImporter
import pt.walintel.data.testSeeder
import pt.walintel.data.testTransaction
import pt.walintel.ui.home.HomeClock
import pt.walintel.ui.home.HomeToday
import pt.walintel.ui.home.November
import pt.walintel.ui.home.OctoberLine
import pt.walintel.ui.home.R1
import pt.walintel.ui.home.R2
import pt.walintel.ui.home.R3
import pt.walintel.ui.home.analysisRepository
import pt.walintel.ui.home.statementOf
import pt.walintel.ui.navigation.CategoryDetailRoute
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The category detail's view model on a real (in-memory) database. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CategoryDetailViewModelTest {
    private lateinit var db: WalIntelDatabase
    private val store = ViewModelStore()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = TestDatabase.create()
        runBlocking {
            testSeeder(db).seedIfEmpty()
            val clock = Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC)
            testImporter(db, clock).import(statementOf(OctoberLine, R1, R2, R3), "extrato.xlsx")
        }
    }

    @After
    fun tearDown() {
        store.clearAndAwait()
        closeAfterViewModels(db, store, appScope)
        Dispatchers.resetMain()
    }

    private fun groceriesId() = runBlocking {
        CategoryRepository(db).observeAll().first().single { it.name == "Supermercado" }.id
    }

    private fun viewModel(
        categoryId: Long,
        analysis: AnalysisRepository = analysisRepository(db, appScope),
        month: YearMonth = November,
    ) = store.own(
        CategoryDetailViewModel(
            CategoryDetailRoute(categoryId, month),
            TransactionRepository(db),
            CategoryRepository(db),
            analysis,
            BudgetRepository(db.budgetDao()),
            HomeClock,
            appScope,
        ),
    )

    private suspend fun ReceiveTurbine<CategoryDetailUiState>.awaitState(
        predicate: (CategoryDetailUiState) -> Boolean,
    ): CategoryDetailUiState {
        while (true) {
            val state = awaitItem()
            if (predicate(state)) return state
        }
    }

    @Test
    fun theViewModelHasTheCategorysTotalHistoryAverageAndMovements() = runTest {
        val groceries = groceriesId()
        viewModel(groceries).state.test {
            val state = awaitState { it.loaded && it.category != null && it.movements.isNotEmpty() }
            assertEquals("Supermercado", state.category?.name)
            assertEquals(3_200, state.totalCents)
            // October (from day 2, so comparable) is the only earlier month.
            assertEquals(4_000L, state.averageCents)
            assertEquals(6, state.history.size)
            assertEquals(November, state.history.last().month)
            assertEquals(listOf(0L, 0L, 0L, 0L, 4_000L, 3_200L), state.history.map { it.cents })
            assertEquals(listOf(-3_200L), state.movements.map { it.transaction.amountCents })
            assertNull(state.budget)
            assertEquals(HomeToday, state.today)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun settingAndRemovingTheBudgetWritesIt() = runTest {
        val groceries = groceriesId()
        val budgets = BudgetRepository(db.budgetDao())
        val vm = viewModel(groceries)
        vm.state.test {
            awaitState { it.loaded && it.category != null }

            vm.setBudget(25_000).join()
            assertEquals(mapOf(groceries to 25_000L), budgets.observeAll().first())
            assertEquals(BudgetProgress(groceries, 3_200, 25_000), awaitState { it.budget != null }.budget)

            vm.removeBudget().join()
            assertEquals(emptyMap(), budgets.observeAll().first())
            awaitState { it.budget == null }

            // Nothing that is not above zero is written.
            vm.setBudget(0).join()
            assertEquals(emptyMap(), budgets.observeAll().first())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aRefundInTheCategoryIsAmongItsMovementsAndOffsetsTheTotal() = runTest {
        val groceries = groceriesId()
        runBlocking {
            db.transactionDao().insertAll(
                listOf(
                    testTransaction(
                        description = "DEVOLUCAO CONTINENTE",
                        merchant = "CONTINENTE",
                        amountCents = 1_000,
                        bookingDate = LocalDate.of(2026, 11, 29),
                        categoryId = groceries,
                    ),
                ),
            )
        }
        viewModel(groceries).state.test {
            val state = awaitState { it.loaded && it.movements.size == 2 && it.totalCents == 2_200L }
            assertEquals(setOf(-3_200L, 1_000L), state.movements.map { it.transaction.amountCents }.toSet())
            assertEquals(2_200L, state.history.last().cents)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun anAverageThatIsNotPositiveIsNotShown() = runTest {
        val groceries = groceriesId()
        runBlocking {
            // A refund larger than October's spending: October nets -20,00 €.
            db.transactionDao().insertAll(
                listOf(
                    testTransaction(
                        description = "DEVOLUCAO MERCADO",
                        merchant = "MERCADO",
                        amountCents = 6_000,
                        bookingDate = LocalDate.of(2026, 10, 20),
                        categoryId = groceries,
                    ),
                ),
            )
        }
        viewModel(groceries).state.test {
            val state = awaitState { it.loaded && it.category != null && it.history.any { m -> m.cents == -2_000L } }
            assertNull(state.averageCents)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aFailedAnalysisStillHasTheCategorysName() = runTest {
        val groceries = groceriesId()
        val failing = AnalysisRepository(
            flow { throw IllegalStateException("database is busy") },
            emptyFlow(),
            appScope,
            Dispatchers.Default,
            onError = {},
            retryDelayMillis = { 60_000 },
        )
        viewModel(groceries, failing).state.test {
            val state = awaitState { it.loaded && it.failed && it.category != null }
            assertEquals("Supermercado", state.category?.name)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aCategoryThatNoLongerExistsIsAFailureNotABlankScreen() = runTest {
        viewModel(999_999).state.test {
            val state = awaitState { it.loaded }
            assertTrue(state.failed)
            assertNull(state.category)
            cancelAndIgnoreRemainingEvents()
        }
    }

    private val december = YearMonth.of(2026, 12)

    /** A purchase in the category on [day] of December 2026 (31 days). */
    private fun spendInDecember(categoryId: Long, day: Int, cents: Long) = runBlocking {
        db.transactionDao().insertAll(
            listOf(
                testTransaction(
                    description = "COMPRA CONTINENTE $day",
                    merchant = "CONTINENTE",
                    amountCents = -cents,
                    bookingDate = LocalDate.of(2026, 12, day),
                    categoryId = categoryId,
                ),
            ),
        )
    }

    @Test
    fun theCurrentMonthProjectsTheMonthEndAndSaysWhatIsLeftPerDay() = runTest {
        val groceries = groceriesId()
        // 120 € by day 10 of a 31-day month: 120 / 10 * 31 = 372 €; 80 € left over 21 days.
        spendInDecember(groceries, 10, 12_000)
        BudgetRepository(db.budgetDao()).set(groceries, 20_000)
        viewModel(groceries, month = december).state.test {
            val state = awaitState { it.loaded && it.budget != null && it.projectionCents != null }
            assertEquals(10, state.day)
            assertEquals(37_200L, state.projectionCents)
            assertEquals(381L, state.perDayLeftCents)
            assertEquals(31, state.daily.size)
            assertEquals(12_000L, state.daily[9])
            assertEquals(1, state.merchants.size)
            assertEquals(12_000L, state.merchants.single().totalCents)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun beforeDay5ThereIsNoProjection() = runTest {
        val groceries = groceriesId()
        spendInDecember(groceries, 3, 3_000)
        viewModel(groceries, month = december).state.test {
            val state = awaitState { it.loaded && it.category != null && it.day == 3 }
            assertNull(state.projectionCents)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aPastMonthHasNeitherProjectionNorPerDayAndShowsTheWholeMonth() = runTest {
        val groceries = groceriesId()
        spendInDecember(groceries, 10, 12_000)
        BudgetRepository(db.budgetDao()).set(groceries, 5_000)
        viewModel(groceries).state.test {
            val state = awaitState { it.loaded && it.budget != null && it.daily.isNotEmpty() }
            assertNull(state.projectionCents)
            assertNull(state.perDayLeftCents)
            assertEquals(30, state.day)
            assertEquals(30, state.daily.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun anIncomeCategoryHasNoBudgetProjectionOrPace() = runTest {
        val income = runBlocking {
            CategoryRepository(db).observeAll().first().first { it.type == CategoryType.INCOME }.id
        }
        spendInDecember(income, 10, 12_000)
        viewModel(income, month = december).state.test {
            val state = awaitState { it.loaded && it.category != null && it.movements.isNotEmpty() }
            assertNull(state.budget)
            assertNull(state.projectionCents)
            assertNull(state.perDayLeftCents)
            assertNull(state.averageCents)
            assertTrue(state.daily.isEmpty())
            assertTrue(state.merchants.isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }
}
