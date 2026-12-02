package pt.walintel.ui.importing

import androidx.lifecycle.ViewModelStore
import app.cash.turbine.test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.walintel.analysis.BudgetLine
import pt.walintel.analysis.BudgetLines
import pt.walintel.core.importing.ImportError
import pt.walintel.core.importing.ImportException
import pt.walintel.data.clearAndAwait
import pt.walintel.data.own
import pt.walintel.importing.ImportResult
import pt.walintel.importing.Importer
import pt.walintel.platform.IncomingFile
import java.time.YearMonth
import kotlin.test.assertEquals

// Robolectric for android.util.Log, which the view model uses for unexpected errors.
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ImportViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    private val file = IncomingFile("extrato.xlsx", byteArrayOf(1, 2, 3))

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() {
        store.clearAndAwait(dispatcher.scheduler::runCurrent)
        Dispatchers.resetMain()
    }

    private fun viewModel(importer: Importer, budgetLines: BudgetLines = BudgetLines { emptyList() }) =
        store.own(ImportViewModel(importer, budgetLines))

    @Test
    fun goesFromIdleToReadingToDone() = runTest(dispatcher) {
        val result = importResult(added = 12, duplicates = 3, categorized = 9)
        val gate = CompletableDeferred<ImportResult>()
        var received: Pair<Int, String>? = null
        val viewModel = viewModel(
            Importer { bytes, name ->
                received = bytes.size to name
                gate.await()
            },
        )

        viewModel.state.test {
            assertEquals(ImportUiState.Idle, awaitItem())
            viewModel.import(file)
            assertEquals(ImportUiState.Reading, awaitItem())
            gate.complete(result)
            assertEquals(ImportUiState.Done(result), awaitItem())
        }
        assertEquals(3 to "extrato.xlsx", received)
    }

    @Test
    fun importErrorBecomesFailed() = runTest(dispatcher) {
        val viewModel = viewModel(Importer { _, _ -> throw ImportException(ImportError.EMPTY) })

        viewModel.state.test {
            assertEquals(ImportUiState.Idle, awaitItem())
            viewModel.import(file)
            assertEquals(ImportUiState.Reading, awaitItem())
            assertEquals(ImportUiState.Failed(ImportError.EMPTY), awaitItem())
        }
    }

    @Test
    fun anUnexpectedErrorBecomesFailedWithoutCrashing() = runTest(dispatcher) {
        val viewModel = viewModel(Importer { _, _ -> throw IllegalStateException("database is gone") })

        viewModel.state.test {
            assertEquals(ImportUiState.Idle, awaitItem())
            viewModel.import(file)
            assertEquals(ImportUiState.Reading, awaitItem())
            assertEquals(ImportUiState.Failed(null), awaitItem())
        }
    }

    @Test
    fun dismissReturnsToIdle()= runTest(dispatcher) {
        val result = importResult(added = 1, duplicates = 0, categorized = 1)
        val viewModel = viewModel(Importer { _, _ -> result })

        viewModel.state.test {
            assertEquals(ImportUiState.Idle, awaitItem())
            viewModel.import(file)
            assertEquals(ImportUiState.Reading, awaitItem())
            assertEquals(ImportUiState.Done(result), awaitItem())
            viewModel.dismiss()
            assertEquals(ImportUiState.Idle, awaitItem())
        }
    }

    @Test
    fun aNewerFileReplacesTheOneBeingRead() = runTest(dispatcher) {
        val first = CompletableDeferred<ImportResult>()
        val second = importResult(added = 2, duplicates = 0, categorized = 0)
        val viewModel = viewModel(
            Importer { _, name -> if (name == "a.xlsx") first.await() else second },
        )

        viewModel.state.test {
            assertEquals(ImportUiState.Idle, awaitItem())
            viewModel.import(IncomingFile("a.xlsx", byteArrayOf(1)))
            assertEquals(ImportUiState.Reading, awaitItem())
            viewModel.import(IncomingFile("b.xlsx", byteArrayOf(2)))
            assertEquals(ImportUiState.Done(second), awaitItem())
            first.complete(importResult(added = 9, duplicates = 0, categorized = 0))
            expectNoEvents()
        }
    }

    @Test
    fun doneHasTheBudgetLinesOfTheMonthOfTheLastMovement() = runTest(dispatcher) {
        val result = importResult(added = 3, duplicates = 0, categorized = 3)
        val months = mutableListOf<YearMonth>()
        val lines = listOf(BudgetLine("Refeições", 84))
        val viewModel = viewModel(Importer { _, _ -> result }) { month -> months += month; lines }

        viewModel.state.test {
            assertEquals(ImportUiState.Idle, awaitItem())
            viewModel.import(file)
            assertEquals(ImportUiState.Reading, awaitItem())
            assertEquals(ImportUiState.Done(result, lines), awaitItem())
        }
        assertEquals(listOf(YearMonth.of(2026, 11)), months)
    }

    @Test
    fun budgetLinesThatFailLeaveTheSummaryWithoutThem() = runTest(dispatcher) {
        val result = importResult(added = 3, duplicates = 0, categorized = 3)
        val viewModel = viewModel(Importer { _, _ -> result }) { error("database is gone") }

        viewModel.state.test {
            assertEquals(ImportUiState.Idle, awaitItem())
            viewModel.import(file)
            assertEquals(ImportUiState.Reading, awaitItem())
            assertEquals(ImportUiState.Done(result), awaitItem())
        }
    }
}
