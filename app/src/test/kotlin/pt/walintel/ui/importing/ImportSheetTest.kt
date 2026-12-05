package pt.walintel.ui.importing

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.hasText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.Lifecycle
import androidx.test.espresso.Espresso
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.walintel.core.importing.ImportError
import pt.walintel.core.statement.Account
import pt.walintel.importing.Importer
import pt.walintel.platform.IncomingFile
import pt.walintel.platform.IncomingFiles
import pt.walintel.data.TransactionFilter
import pt.walintel.ui.home.staticHome
import pt.walintel.ui.navigation.HomeRoute
import pt.walintel.ui.navigation.TransactionsRoute
import pt.walintel.ui.navigation.WalIntelRoot
import pt.walintel.ui.transactions.staticTransactions
import pt.walintel.ui.theme.WalIntelTheme
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
class ImportSheetTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var classified = 0
    private var pickedAnother = 0
    private var dismissed = 0

    private fun show(state: ImportUiState) = compose.setContent {
        WalIntelTheme {
            ImportSheet(
                state = state,
                onClassify = { classified++ },
                onPickAnother = { pickedAnother++ },
                onDismiss = { dismissed++ },
            )
        }
    }

    @Test
    fun readingShowsTheLoadingText() {
        show(ImportUiState.Reading)
        compose.onNodeWithText("A ler o extrato…").assertIsDisplayed()
    }

    @Test
    fun doneShowsTheSummaryAndClassifyNow() {
        show(SampleDone)

        compose.onNodeWithText("12 movimentos novos").assertIsDisplayed()
        compose.onNodeWithText("3 já tinhas").assertIsDisplayed()
        compose.onNodeWithText("9 categorizados sozinhos").assertIsDisplayed()
        compose.onNodeWithText("3 por classificar").assertIsDisplayed()
        compose.onNodeWithText("1 linha não lida").assertIsDisplayed()

        compose.onNodeWithText("Classificar agora").performClick()
        compose.waitForIdle()
        assertEquals(1, classified)
    }

    @Test
    fun doneListsTheBudgetsAtEightyPercentOrMore() {
        show(SampleDoneWithBudgets)

        compose.onNodeWithText("Refeições: 84% do orçamento").assertIsDisplayed()
        compose.onNodeWithText("Supermercado: 112% do orçamento").assertIsDisplayed()
    }

    @Test
    fun invalidRowsExpandToShowTheirDetail() {
        show(SampleDone)
        compose.onNodeWithText("Linha 7: valor ilegível: \"abc\"").assertDoesNotExist()

        compose.onNodeWithText("1 linha não lida").performClick()

        compose.onNodeWithText("Linha 7: valor ilegível: \"abc\"").assertIsDisplayed()
    }

    @Test
    fun allCategorizedShowsSingularAndDone() {
        show(ImportUiState.Done(importResult(added = 1, duplicates = 0, categorized = 1)))

        compose.onNodeWithText("1 movimento novo").assertIsDisplayed()
        compose.onNodeWithText("1 categorizado sozinho").assertIsDisplayed()
        compose.onNodeWithText("já tinhas", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Classificar agora").assertDoesNotExist()

        compose.onNodeWithText("Feito").performClick()
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun backWhileReadingDoesNothingAndTheSummaryStillShows() {
        var state: ImportUiState by mutableStateOf(ImportUiState.Reading)
        compose.setContent {
            WalIntelTheme { ImportSheet(state = state, onClassify = {}, onPickAnother = {}, onDismiss = { dismissed++ }) }
        }
        compose.onNodeWithText("A ler o extrato…").assertIsDisplayed()

        Espresso.pressBackUnconditionally()
        compose.waitForIdle()
        assertEquals(0, dismissed)
        compose.onNodeWithText("A ler o extrato…").assertIsDisplayed()

        state = SampleDone
        compose.onNodeWithText("12 movimentos novos").assertIsDisplayed()

        // Once the summary shows, back closes it.
        Espresso.pressBackUnconditionally()
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun backOnTheSummaryClosesIt() {
        show(SampleDone)
        compose.onNodeWithText("12 movimentos novos").assertIsDisplayed()

        Espresso.pressBackUnconditionally()
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun aDoubleTapActsOnlyOnce() {
        show(ImportUiState.Done(importResult(added = 1, duplicates = 0, categorized = 1)))
        // Both taps land before the sheet finishes sliding away.
        compose.mainClock.autoAdvance = false
        val done = compose.onNodeWithText("Feito")
        done.performSemanticsAction(SemanticsActions.OnClick)
        done.performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun failedShowsTheMessageAndPickAnother() {
        show(ImportUiState.Failed(ImportError.EMPTY))

        compose.onNodeWithText("O ficheiro não tem movimentos.").assertIsDisplayed()
        compose.onNodeWithText("Escolher outro ficheiro").performClick()
        assertEquals(1, pickedAnother)
    }

    @Test
    fun eachErrorHasItsMessage() {
        val messages = mapOf<ImportError?, String>(
            null to "Algo correu mal ao importar. Nada foi gravado. Tenta outra vez.",
            ImportError.NOT_SPREADSHEET to "Não consegui ler este ficheiro. Tem de ser a folha de cálculo que exportas da conta (.xlsx) ou do cartão refeição (.xls).",
            ImportError.UNKNOWN_FORMAT to "Este ficheiro não parece um extrato da conta nem do cartão refeição: não encontrei as colunas de data, descrição e valor.",
            ImportError.EMPTY to "O ficheiro não tem movimentos.",
            ImportError.NOTHING_READABLE to "Não consegui ler nenhum movimento deste ficheiro.",
        )
        var state: ImportUiState by mutableStateOf(ImportUiState.Failed(ImportError.NOT_SPREADSHEET))
        compose.setContent {
            WalIntelTheme { ImportSheet(state = state, onClassify = {}, onPickAnother = {}, onDismiss = {}) }
        }
        for ((error, message) in messages) {
            state = ImportUiState.Failed(error)
            compose.onNodeWithText(message).assertIsDisplayed()
        }
    }

    @Test
    fun doneSaysWhichAccount() {
        var state: ImportUiState by mutableStateOf(SampleDone)
        compose.setContent {
            WalIntelTheme { ImportSheet(state = state, onClassify = {}, onPickAnother = {}, onDismiss = {}) }
        }
        compose.onNodeWithText("Conta à ordem").assertIsDisplayed()
        compose.onNodeWithText("Cartão refeição").assertDoesNotExist()

        state = ImportUiState.Done(importResult(added = 2, duplicates = 1, categorized = 2, account = Account.MEAL_CARD))
        compose.onNodeWithText("Cartão refeição").assertIsDisplayed()
        compose.onNodeWithText("Conta à ordem").assertDoesNotExist()
    }

    @Test
    fun idleShowsNothing() {
        show(ImportUiState.Idle)
        compose.onNodeWithText("Feito").assertDoesNotExist()
        compose.onNodeWithText("A ler o extrato…").assertDoesNotExist()
    }

    @Test
    fun aFileOfferedOnTheBusIsImportedAndClassifyOpensTransactions() {
        val incoming = IncomingFiles(CoroutineScope(Dispatchers.Unconfined))
        val viewModel = ImportViewModel(Importer { _, _ -> SampleDone.result })
        lateinit var backStack: NavBackStack<NavKey>
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute)
            WalIntelRoot(
                importFlow = { onClassify -> ImportFlow(incoming, onClassify, viewModel) },
                backStack = backStack,
                home = staticHome(),
                transactions = staticTransactions(),
            )
        }

        incoming.offer(IncomingFile("extrato.xlsx", byteArrayOf(1)))

        compose.onNodeWithText("12 movimentos novos").assertIsDisplayed()
        assertNull(incoming.files.value)

        compose.onNodeWithText("Classificar agora").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("12 movimentos novos").assertDoesNotExist()
        // The bar's tab has the same text; the screen's own title is not selectable.
        compose.onNode(hasText("Movimentos") and !isSelectable()).assertIsDisplayed()
        assertEquals(TransactionsRoute(TransactionFilter(uncategorizedOnly = true)), backStack.last())
        assertEquals(listOf<NavKey>(HomeRoute, backStack.last()), backStack.toList())
        assertEquals(ImportUiState.Idle, viewModel.state.value)
    }

    @Test
    fun anUnexpectedImporterErrorShowsTheGenericMessage() {
        val incoming = IncomingFiles(CoroutineScope(Dispatchers.Unconfined))
        val viewModel = ImportViewModel(Importer { _, _ -> throw IllegalStateException("database is gone") })
        compose.setContent {
            WalIntelRoot(
                importFlow = { onClassify -> ImportFlow(incoming, onClassify, viewModel) },
                home = staticHome(),
                transactions = staticTransactions(),
            )
        }

        incoming.offer(IncomingFile("extrato.xlsx", byteArrayOf(1)))

        compose.onNodeWithText("Algo correu mal ao importar. Nada foi gravado. Tenta outra vez.").assertIsDisplayed()
        compose.onNodeWithText("Escolher outro ficheiro").assertIsDisplayed()
        assertEquals(ImportUiState.Failed(null), viewModel.state.value)
    }

    @Test
    fun twoImportFlowsOnTheSameBusImportAFileOnce() {
        val incoming = IncomingFiles(CoroutineScope(Dispatchers.Unconfined))
        var imports = 0
        val importer = Importer { _, _ -> imports++; SampleDone.result }
        val first = ImportViewModel(importer)
        val second = ImportViewModel(importer)
        compose.setContent {
            WalIntelTheme {
                ImportFlow(incoming, onClassify = {}, viewModel = first)
                ImportFlow(incoming, onClassify = {}, viewModel = second)
            }
        }

        incoming.offer(IncomingFile("extrato.xlsx", byteArrayOf(1)))
        compose.waitForIdle()

        assertEquals(1, imports)
        assertEquals(1, listOf(first, second).count { it.state.value is ImportUiState.Done })
        assertNull(incoming.files.value)
    }

    @Test
    fun aStoppedImportFlowLeavesTheFileOnTheBus() {
        val incoming = IncomingFiles(CoroutineScope(Dispatchers.Unconfined))
        var imports = 0
        val viewModel = ImportViewModel(Importer { _, _ -> imports++; SampleDone.result })
        compose.setContent { WalIntelTheme { ImportFlow(incoming, onClassify = {}, viewModel = viewModel) } }
        compose.waitForIdle()

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        incoming.offer(IncomingFile("extrato.xlsx", byteArrayOf(1)))
        compose.waitForIdle()
        assertEquals(0, imports)
        assertEquals("extrato.xlsx", incoming.files.value?.name)

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertEquals(1, imports)
        assertNull(incoming.files.value)
    }
}
