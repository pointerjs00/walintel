package pt.walintel.ui.transactions

import android.app.Application
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.categorizing.RuleLearner
import pt.walintel.core.format.formatRelativeDay
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.Direction
import pt.walintel.data.CategoryRepository
import pt.walintel.data.RefundRepository
import pt.walintel.data.RuleRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.TransactionFilter
import pt.walintel.data.TransactionRepository
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.own
import pt.walintel.ui.theme.WalIntelTheme
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w400dp-h860dp")
class TransactionsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: WalIntelDatabase

    @Before
    fun setUp() {
        db = TestDatabase.create()
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = ViewModelStore()

    @After
    fun tearDown() {
        closeAfterViewModels(db, store, appScope)
    }

    private fun seed() = runBlocking {
        db.categoryDao().insertAll(SampleCategories)
        db.transactionDao().insertAll(sampleItems().map { it.transaction })
    }

    private fun start(filter: TransactionFilter = TransactionFilter(), focusDay: LocalDate? = null) {
        val viewModel = TransactionsViewModel(
            initialFilter = filter,
            transactions = TransactionRepository(db),
            categories = CategoryRepository(db),
            learner = RuleLearner(db, RuleRepository(db, TestClock)),
            appScope = appScope,
            clock = FixedClock,
            computeDispatcher = Dispatchers.Default,
        ).also { store.own(it) }
        val detail = DetailViewModel(
            transactions = TransactionRepository(db),
            categories = CategoryRepository(db),
            learner = RuleLearner(db, RuleRepository(db, TestClock)),
            refunds = RefundRepository(db, RuleLearner(db, RuleRepository(db, TestClock))),
            appScope = appScope,
            clock = FixedClock,
        ).also { store.own(it) }
        compose.setContent {
            WalIntelTheme { TransactionsDestination(filter, PaddingValues(), viewModel, detail, focusDay = focusDay) }
        }
    }

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), timeoutMillis = 5_000)

    @Test
    fun opensScrolledToTheDayAskedFor() {
        runBlocking {
            db.categoryDao().insertAll(SampleCategories)
            // Two movements a day from the 1st to the 25th: the 3rd is far below the first screen.
            db.transactionDao().insertAll(
                (1..25).flatMap { d ->
                    val day = LocalDate.of(2026, 11, d)
                    listOf(tx(d * 10L, day, "LOJA $d", -100L * d), tx(d * 10L + 1, day, "CAFE $d", -50L, orderInDay = 1))
                },
            )
        }
        val day = LocalDate.of(2026, 11, 3)
        start(TransactionFilter(month = YearMonth.of(2026, 11)), focusDay = day)

        val header = formatRelativeDay(day, Today)
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText(header)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(header).assertIsDisplayed()
        compose.onNodeWithText("Loja 3").assertIsDisplayed()
        // The newest day is scrolled away.
        compose.onNodeWithText(formatRelativeDay(LocalDate.of(2026, 11, 25), Today)).assertDoesNotExist()
    }

    @Test
    fun showsDaysRelativeToTheClockAndDisplayNames() {
        seed()
        start()
        waitFor("Pingo Doce M")

        compose.onNodeWithText("Hoje").assertIsDisplayed()
        compose.onNodeWithText("Ontem").assertIsDisplayed()
        compose.onNodeWithText("Pingo Doce M").assertIsDisplayed()
        compose.onNodeWithText("Supermercado").assertIsDisplayed()
        compose.onNodeWithText("Fulano de Tal").assertIsDisplayed()
        compose.onAllNodesWithText("Por classificar").onFirst().assertIsDisplayed()
        compose.onNodeWithText("Por classificar (2)").assertIsDisplayed()
    }

    @Test
    fun rowsReadAsOneElementAndDaysAreHeadings() {
        seed()
        start()
        waitFor("Pingo Doce M")

        compose.onNodeWithContentDescription("Pingo Doce M, Supermercado, -23,50 €, Hoje").assertIsDisplayed()
        compose.onNodeWithContentDescription("Fulano de Tal, Por classificar, +50,00 €, Ontem").assertIsDisplayed()
        compose.onNode(hasText("Hoje") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertIsDisplayed()
    }

    @Test
    fun openedWithTheUncategorizedFilterItCanBeCleared() {
        seed()
        start(TransactionFilter(uncategorizedOnly = true))
        waitFor("Cafe Central")
        compose.onNodeWithText("Pingo Doce M").assertDoesNotExist()

        compose.onNodeWithText("Limpar filtros").performClick()

        waitFor("Pingo Doce M")
        compose.onNodeWithText("Limpar filtros").assertDoesNotExist()
    }

    @Test
    fun theToLinkNarrowingIsAChipThatTakesItselfOff() {
        seed()
        runBlocking {
            db.transactionDao().insertAll(
                listOf(
                    tx(
                        7, Today.minusDays(2), "SICRANO", 10_000,
                        kind = TransactionKind.SALARY,
                        counterparty = "Sicrano",
                        description = "ORDENADO SICRANO",
                    ),
                ),
            )
        }
        start(
            TransactionFilter(
                uncategorizedOnly = true,
                direction = Direction.IN,
                excludeKinds = setOf(TransactionKind.SALARY),
                unlinkedOnly = true,
            ),
        )
        waitFor("Fulano de Tal")
        compose.onNodeWithText("Sicrano").assertDoesNotExist()

        compose.onNodeWithText("Por ligar").assertIsDisplayed().performClick()

        waitFor("Sicrano")
        compose.onNodeWithText("Por ligar").assertDoesNotExist()
        // The rest of the filter stays.
        compose.onNodeWithText("Limpar filtros").assertIsDisplayed()
    }

    @Test
    fun uncategorizedChipTogglesOnAndOff() {
        seed()
        start()
        waitFor("Pingo Doce M")

        compose.onNodeWithText("Por classificar (2)").performClick()
        compose.waitUntilDoesNotExist(hasText("Pingo Doce M"), timeoutMillis = 5_000)

        compose.onNodeWithText("Por classificar (2)").performClick()
        waitFor("Pingo Doce M")
    }

    @Test
    fun noResultsForTheFiltersOffersToClearThem() {
        seed()
        start(TransactionFilter(month = YearMonth.of(2026, 10)))
        waitFor("Nenhum movimento encontrado")

        compose.onAllNodesWithText("Limpar filtros").onFirst().performClick()

        waitFor("Pingo Doce M")
    }

    @Test
    fun noDataAtAllOffersToImport() {
        start()
        waitFor("Ainda não há movimentos")
        compose.onAllNodesWithText("Importar").onFirst().assertIsDisplayed()
        compose.onNodeWithText("Limpar filtros").assertDoesNotExist()
    }

    @Test
    fun tappingAMovementOpensItsDetail() {
        seed()
        start()
        waitFor("Tasca do Bairro")

        compose.onNodeWithText("Tasca do Bairro").performClick()

        waitFor("Descrição original")
        compose.onNodeWithText("COMPRA TASCA DO BAIRRO").assertIsDisplayed()
        compose.onNodeWithText("Compras").assertIsDisplayed()
    }

    @Test
    fun anotherMovementOpensAfterAnsweringTheQuestionClosedTheDetail() {
        seed()
        start()
        waitFor("Cafe Central")
        compose.onNodeWithText("Cafe Central").performClick()
        waitFor("Descrição original")

        // Categorize it: the detail's category row, then Supermercado in the picker (a button).
        compose.onNodeWithContentDescription("Categoria: Por classificar").performClick()
        val pickerCell = hasText("Supermercado") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
        compose.waitUntilAtLeastOneExists(pickerCell, timeoutMillis = 5_000)
        compose.onNode(pickerCell).performClick()
        waitFor("Sim, sempre")
        compose.onNodeWithText("Sim, sempre").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Descrição original")).fetchSemanticsNodes().isEmpty() }

        compose.onNodeWithText("Tasca do Bairro").performClick()

        waitFor("COMPRA TASCA DO BAIRRO")
        compose.onNodeWithText("COMPRA TASCA DO BAIRRO").assertIsDisplayed()
        compose.onNodeWithText("Descrição original").assertIsDisplayed()
    }
}
