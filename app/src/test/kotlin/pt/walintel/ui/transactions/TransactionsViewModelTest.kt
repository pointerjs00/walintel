package pt.walintel.ui.transactions

import android.app.Application
import androidx.lifecycle.ViewModelStore
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import pt.walintel.categorizing.RuleLearner
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.CategoryRepository
import pt.walintel.data.RuleRepository
import pt.walintel.data.TestClock
import pt.walintel.data.Direction
import pt.walintel.data.TestDatabase
import pt.walintel.data.TransactionFilter
import pt.walintel.data.TransactionRepository
import pt.walintel.data.clearAndAwait
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.WalIntelDatabase
import java.time.Clock
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import pt.walintel.data.own

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class TransactionsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var db: WalIntelDatabase
    private val store = ViewModelStore()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        db = TestDatabase.create()
        runBlocking {
            db.categoryDao().insertAll(SampleCategories)
            db.transactionDao().insertAll(sampleItems().map { it.transaction })
        }
    }

    @After
    fun tearDown() {
        store.clearAndAwait(dispatcher.scheduler::runCurrent)
        closeAfterViewModels(db, store, appScope)
        Dispatchers.resetMain()
    }

    private fun viewModel(filter: TransactionFilter = TransactionFilter()) = TransactionsViewModel(
        initialFilter = filter,
        transactions = TransactionRepository(db),
        categories = CategoryRepository(db),
        learner = RuleLearner(db, RuleRepository(db, TestClock)),
        appScope = appScope,
        clock = FixedClock,
        computeDispatcher = dispatcher,
    ).also { store.own(it) }

    private fun TransactionsUiState.ids() = groups.flatMap { g -> g.items.map { it.transaction.id } }

    /** Skips states until one matches: the database answers on its own threads. */
    private suspend fun ReceiveTurbine<TransactionsUiState>.awaitState(
        predicate: (TransactionsUiState) -> Boolean,
    ): TransactionsUiState {
        while (true) {
            val state = awaitItem()
            if (predicate(state)) return state
        }
    }

    @Test
    fun loadsEverythingGroupedByDayWithCountsAndMonths() = runTest(dispatcher) {
        viewModel().state.test {
            val state = awaitState { it.loaded }
            assertEquals(listOf(Today, Today.minusDays(1), Today.minusDays(3)), state.groups.map { it.day })
            assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L), state.ids())
            assertEquals(2, state.uncategorizedCount)
            assertEquals(listOf(YearMonth.of(2026, 11)), state.months)
            assertEquals(SampleCategories.map { it.name }, state.categories.map { it.name })
            assertEquals(Today, state.today)
            assertTrue(state.hasData)
            assertFalse(state.filter.isActive)
        }
    }

    @Test
    fun searchWaitsForTheDebounce() = runTest(dispatcher) {
        val vm = viewModel()
        vm.state.test {
            awaitState { it.loaded }

            vm.setQuery("pingo")
            advanceTimeBy(200)
            runCurrent()
            expectNoEvents()

            advanceTimeBy(100)
            val state = awaitState { it.filter.text == "pingo" }
            assertEquals(listOf(Today), state.groups.map { it.day })
            assertEquals(listOf(1L), state.ids())
            assertEquals(-2_350L, state.groups.single().totalCents)
        }
    }

    @Test
    fun clearingTheSearchIsImmediate() = runTest(dispatcher) {
        val vm = viewModel(TransactionFilter(text = "pingo"))
        vm.state.test {
            awaitState { it.loaded && it.ids() == listOf(1L) }
            vm.setQuery("")
            runCurrent()
            assertEquals(6, awaitState { it.filter.text.isEmpty() }.ids().size)
        }
    }

    @Test
    fun toggleUncategorizedShowsOnlyThoseWithoutCategoryAndTogglesBack() = runTest(dispatcher) {
        val vm = viewModel()
        vm.state.test {
            awaitState { it.loaded }

            vm.toggleUncategorized()
            val only = awaitState { it.filter.uncategorizedOnly }
            assertEquals(listOf(2L, 3L), only.ids())
            assertTrue(only.groups.all { g -> g.items.all { it.category == null } })

            vm.toggleUncategorized()
            assertEquals(6, awaitState { !it.filter.uncategorizedOnly }.ids().size)
        }
    }

    @Test
    fun startsWithTheRouteFilterAndClearFiltersShowsEverything() = runTest(dispatcher) {
        val vm = viewModel(TransactionFilter(uncategorizedOnly = true))
        vm.state.test {
            val filtered = awaitState { it.loaded }
            assertTrue(filtered.filter.uncategorizedOnly)
            assertEquals(listOf(2L, 3L), filtered.ids())

            vm.clearFilters()
            val all = awaitState { !it.filter.isActive }
            assertEquals(6, all.ids().size)
        }
    }

    private val toLink = TransactionFilter(
        uncategorizedOnly = true,
        direction = Direction.IN,
        excludeKinds = setOf(TransactionKind.SALARY),
        unlinkedOnly = true,
    )

    /** A salary nobody categorized: «Por ligar» leaves it out. */
    private fun addUncategorizedSalary() = runBlocking {
        db.transactionDao().insertAll(
            listOf(tx(7, Today.minusDays(2), "SICRANO", 10_000, kind = TransactionKind.SALARY, counterparty = "Sicrano")),
        )
    }

    /** «Por ligar» stays through month changes; turning «Por classificar» off takes it away. */
    @Test
    fun toLinkStaysWithTheMonthAndGoesWithUncategorized() = runTest(dispatcher) {
        addUncategorizedSalary()
        val vm = viewModel(toLink)
        vm.state.test {
            assertEquals(listOf(3L), awaitState { it.loaded }.ids())

            vm.setMonth(YearMonth.of(2026, 11))
            val month = awaitState { it.filter.month != null }
            assertTrue(month.filter.isToLink)
            assertEquals(listOf(3L), month.ids())

            vm.toggleUncategorized()
            val off = awaitState { !it.filter.uncategorizedOnly }
            assertEquals(TransactionFilter(direction = Direction.IN, month = YearMonth.of(2026, 11)), off.filter)
            assertEquals(listOf(3L, 7L, 5L), off.ids())
        }
    }

    @Test
    fun toLinkGoesWithEntradasOrItsOwnClose() = runTest(dispatcher) {
        addUncategorizedSalary()
        val vm = viewModel(toLink)
        vm.state.test {
            awaitState { it.loaded }

            vm.setDirection(Direction.OUT)
            assertFalse(awaitState { it.filter.direction == Direction.OUT }.filter.isToLink)
        }
        val closed = viewModel(toLink)
        closed.state.test {
            awaitState { it.loaded }

            closed.clearToLink()
            val state = awaitState { !it.filter.isToLink }
            assertEquals(TransactionFilter(uncategorizedOnly = true, direction = Direction.IN), state.filter)
            assertEquals(listOf(3L, 7L), state.ids())
        }
    }

    @Test
    fun categoryDirectionAndMonthCombine() = runTest(dispatcher) {
        val vm = viewModel()
        vm.state.test {
            awaitState { it.loaded }

            vm.setDirection(Direction.IN)
            assertEquals(listOf(3L, 5L), awaitState { it.filter.direction == Direction.IN }.ids())

            vm.setCategory(Salary.id)
            assertEquals(listOf(5L), awaitState { it.filter.categoryId == Salary.id }.ids())

            vm.setMonth(YearMonth.of(2026, 10))
            val none = awaitState { it.filter.month != null }
            assertTrue(none.groups.isEmpty())
            assertTrue(none.hasData)
        }
    }

    @Test
    fun pickingWithoutAQuestionCategorizesTheSelection() = runTest(dispatcher) {
        val vm = viewModel()
        vm.events.test {
            vm.startSelection(2)
            vm.toggle(4)
            vm.pickForSelection(Groceries.id)

            val event = awaitItem() as TransactionsEvent.Categorized
            assertEquals(setOf(2L, 4L), event.undo.previous.map { it.txId }.toSet())
            assertTrue(vm.selection.value.isEmpty())
            assertEquals(Groceries.id, db.transactionDao().get(2)!!.categoryId)
        }
    }

    @Test
    fun pickingWithoutAQuestionDoesNothingIfTheSelectionChangedMeanwhile() = runTest(dispatcher) {
        val vm = viewModel()
        vm.events.test {
            vm.startSelection(2)
            vm.toggle(4)
            vm.pickForSelection(Groceries.id)
            // Before the pick has read the selected movements, one more is selected.
            vm.toggle(6)

            // Real time, so the database answers and the pick finishes.
            withContext(Dispatchers.Default) { delay(500) }
            runCurrent()

            expectNoEvents()
            assertEquals(setOf(2L, 4L, 6L), vm.selection.value)
            assertNull(db.transactionDao().get(2)!!.categoryId)
            assertEquals(Restaurants.id, db.transactionDao().get(4)!!.categoryId)
        }
    }

    // Tested on its own: next to the database (real threads) runTest skips virtual time ahead.
    @Test
    fun todayMovesOnAtMidnight() = runTest(dispatcher) {
        val start = Today.atTime(23, 59).toInstant(ZoneOffset.UTC)
        val clock = object : Clock() {
            override fun getZone(): ZoneId = ZoneOffset.UTC

            override fun withZone(zone: ZoneId?): Clock = this

            override fun instant(): Instant = start.plusMillis(testScheduler.currentTime)
        }
        daysOf(clock).test {
            assertEquals(Today, awaitItem())

            advanceTimeBy(59_000)
            runCurrent()
            expectNoEvents()

            advanceTimeBy(2_000)
            runCurrent()
            assertEquals(Today.plusDays(1), awaitItem())
        }
    }
}
