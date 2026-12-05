package pt.walintel.ui.transactions

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import pt.walintel.core.format.formatRelativeDay
import pt.walintel.core.statement.Account
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.Direction
import pt.walintel.data.TestDatabase
import pt.walintel.data.TransactionFilter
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
        val viewModel = store.own(transactionsViewModel(db, appScope, filter))
        val detail = store.own(detailViewModel(db, appScope))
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
    fun theHeaderOffersAnImportIconButton() {
        seed()
        start()
        waitFor("Pingo Doce M")
        compose.onNodeWithContentDescription("Importar extrato").assertIsDisplayed()
        compose.onNodeWithText("Importar").assertDoesNotExist()
    }

    @Test
    fun tappingAMovementOpensItsDetail() {
        seed()
        start()
        waitFor("Tasca do Bairro")

        compose.onNodeWithText("Tasca do Bairro").performClick()

        waitFor("Descrição original")
        compose.onNodeWithText("COMPRA TASCA DO BAIRRO").assertIsDisplayed()
        compose.onNodeWithText("Mais detalhes").performScrollTo().performClick()
        compose.onNodeWithText("Compras").performScrollTo().assertIsDisplayed()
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

    /** The sample movements plus a meal card purchase at an invented canteen. */
    private fun seedWithCard() {
        seed()
        runBlocking {
            db.transactionDao().insertAll(listOf(tx(9, Today.minusDays(2), "CANTINA EXEMPLO", -900).copy(account = Account.MEAL_CARD)))
        }
    }

    /** Waits for [condition], letting the database's answers reach the main thread. */
    private fun settle(condition: () -> Boolean) = compose.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun count(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().size

    /** The account filter chip: «Cartão refeição» outside a movement row (rows carry a description). */
    private val accountChip = hasText("Cartão refeição") and hasClickAction() and SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription)

    private fun chipCount() = compose.onAllNodes(accountChip).fetchSemanticsNodes().size

    @Test
    fun cardRowShowsIndicator() {
        seedWithCard()
        start()
        waitFor("Cantina Exemplo")

        // Only the card's row has the indicator.
        val indicators = compose.onAllNodes(hasText("Cartão refeição"), useUnmergedTree = true)
        settle { indicators.fetchSemanticsNodes().size == 1 }
        compose.onNodeWithContentDescription("Cantina Exemplo", substring = true).assertIsDisplayed()
    }

    @Test
    fun accountFilterChipRemovable() {
        seedWithCard()
        start()
        waitFor("Cantina Exemplo")

        compose.onNodeWithText("Conta").performClick()
        compose.onNodeWithText("Todas").assertIsDisplayed()
        compose.onNodeWithText("Conta à ordem").assertIsDisplayed()
        compose.onNode(hasText("Cartão refeição") and hasAnyAncestor(isDialog())).performClick()

        // Only the card's movements, and a chip that says so.
        settle { count("Pingo Doce M") == 0 && chipCount() == 1 }
        compose.onNodeWithText("Cantina Exemplo").assertIsDisplayed()
        // At the start of the chips, scrolled away from the account's chip.
        compose.onNodeWithText("Limpar filtros").assertExists()

        compose.onNode(accountChip).performClick()

        settle { count("Pingo Doce M") == 1 && chipCount() == 0 }
        compose.onNodeWithText("Conta").assertIsDisplayed()
        compose.onNodeWithText("Limpar filtros").assertDoesNotExist()
    }
}
