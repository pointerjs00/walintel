package pt.walintel.ui.importing

import android.app.Application
import androidx.lifecycle.ViewModelStore
import app.cash.turbine.test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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
import pt.walintel.analysis.BudgetLine
import pt.walintel.analysis.StoredBudgetLines
import pt.walintel.data.BudgetRepository
import pt.walintel.data.CategoryRepository
import pt.walintel.data.TestDatabase
import pt.walintel.data.TransactionRepository
import pt.walintel.data.clearAndAwait
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.own
import pt.walintel.data.testImporter
import pt.walintel.data.testSeeder
import pt.walintel.platform.IncomingFile
import pt.walintel.ui.home.statementLine
import pt.walintel.ui.home.statementOf
import kotlin.test.assertEquals

/** The import summary's budget lines, from a real import into a real (in-memory) database. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ImportBudgetLinesTest {
    private lateinit var db: WalIntelDatabase
    private val store = ViewModelStore()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = TestDatabase.create()
        runBlocking { testSeeder(db).seedIfEmpty() }
    }

    @After
    fun tearDown() {
        store.clearAndAwait()
        closeAfterViewModels(db, store)
        Dispatchers.resetMain()
    }

    private fun categoryId(name: String) = runBlocking { CategoryRepository(db).observeAll().first().single { it.name == name }.id }

    @Test
    fun anImportThatTakesMealsTo84PercentShowsTheLine() = runTest {
        val budgets = BudgetRepository(db.budgetDao())
        budgets.set(categoryId("Refeições"), 25_000)
        // Far below its limit: no line.
        budgets.set(categoryId("Supermercado"), 50_000)
        // Budgets are for spending: one stored for an income category gives no line.
        budgets.set(categoryId("Ordenado"), 1)
        // October's meals do not count towards November.
        val statement = statementOf(
            statementLine("29/11/2026", "COMPRA UBER    EATS 123456/01", "-150,00 €", "1.000,00 €"),
            statementLine("12/11/2026", "COMPRA UBER    EATS 123456/01", "-60,00 €", "1.150,00 €"),
            statementLine("10/11/2026", "COMPRA CONTINENTE BAIXA 123456/01", "-40,00 €", "1.210,00 €"),
            statementLine("20/10/2026", "COMPRA UBER    EATS 123456/01", "-300,00 €", "1.250,00 €"),
        )
        val lines = StoredBudgetLines(TransactionRepository(db), CategoryRepository(db), budgets)
        val viewModel = store.own(ImportViewModel(testImporter(db), lines))

        viewModel.state.test {
            assertEquals(ImportUiState.Idle, awaitItem())
            viewModel.import(IncomingFile("extrato.xlsx", statement))
            var state = awaitItem()
            while (state !is ImportUiState.Done) state = awaitItem()
            assertEquals(listOf(BudgetLine("Refeições", 84)), state.budgets)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
