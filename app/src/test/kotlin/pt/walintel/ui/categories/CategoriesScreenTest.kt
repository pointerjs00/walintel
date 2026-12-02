package pt.walintel.ui.categories

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performScrollTo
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
import pt.walintel.core.rules.PRIORITY_LEARNED
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.data.BudgetRepository
import pt.walintel.data.CategoryRepository
import pt.walintel.data.RuleRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.own
import pt.walintel.data.testSeeder
import pt.walintel.data.testTransaction
import pt.walintel.ui.theme.WalIntelTheme
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import pt.walintel.ui.components.EuroSheetTags

/** The categories screen on its real view model and a real (in-memory) database. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h2400dp")
class CategoriesScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: WalIntelDatabase
    private lateinit var categories: CategoryRepository
    private lateinit var rules: RuleRepository
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = ViewModelStore()

    @Before
    fun setUp() {
        db = TestDatabase.create()
        categories = CategoryRepository(db)
        rules = RuleRepository(db, TestClock)
        runBlocking { testSeeder(db).seedIfEmpty() }
    }

    @After
    fun tearDown() {
        closeAfterViewModels(db, store, appScope)
    }

    private fun show() {
        val viewModel = store.own(CategoriesViewModel(categories, RuleLearner(db, rules), BudgetRepository(db.budgetDao()), appScope))
        compose.setContent {
            WalIntelTheme { CategoriesDestination(PaddingValues(), onBack = {}, viewModel = viewModel) }
        }
        compose.waitUntilAtLeastOneExists(hasText("Supermercado"), timeoutMillis = 5_000)
    }

    private fun newCategory(name: String) {
        compose.onNodeWithText("Nova categoria").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Gravar"))
        compose.onNode(hasSetTextAction()).performTextInput(name)
        compose.onNodeWithText("Gravar").performClick()
        compose.waitForIdle()
    }

    @Test
    fun savingAnExistingNameShowsTheError() {
        show()

        newCategory("Supermercado")

        compose.onNodeWithText("Já tens uma categoria com este nome.").assertIsDisplayed()
        val names = runBlocking { categories.observeAll().first().map { it.name } }
        assertEquals(1, names.count { it == "Supermercado" })
    }

    @Test
    fun aNewCategoryShowsUpUnderDespesas() {
        show()

        newCategory("Cafés")

        compose.waitUntil(5_000) { runBlocking { categories.observeAll().first().any { it.name == "Cafés" } } }
        compose.waitUntilAtLeastOneExists(hasText("Cafés"), timeoutMillis = 5_000)
        val saved = runBlocking { categories.observeAll().first().single { it.name == "Cafés" } }
        assertEquals(CategoryType.EXPENSE, saved.type)
        val cafes = compose.onNodeWithText("Cafés").fetchSemanticsNode().boundsInRoot.top
        val expenses = compose.onNodeWithText("Despesas").fetchSemanticsNode().boundsInRoot.top
        val income = compose.onNodeWithText("Entradas").fetchSemanticsNode().boundsInRoot.top
        assertTrue(cafes > expenses && cafes < income, "Cafés at $cafes, Despesas at $expenses, Entradas at $income")
    }

    @Test
    fun theEditorSetsAndRemovesTheMonthlyBudgetOfAnExpenseCategory() {
        val budgets = BudgetRepository(db.budgetDao())
        val meals = runBlocking { categories.observeAll().first().single { it.name == "Refeições" }.id }
        show()

        compose.onNodeWithText("Refeições").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Orçamento mensal"))
        compose.onNodeWithText("Orçamento mensal").performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag(EuroSheetTags.AMOUNT))
        compose.onNodeWithTag(EuroSheetTags.AMOUNT).performTextInput("250")
        compose.onNodeWithTag(EuroSheetTags.SAVE).performClick()

        compose.waitUntil(5_000) { runBlocking { budgets.observeAll().first() } == mapOf(meals to 25_000L) }
        compose.waitUntilAtLeastOneExists(hasText("250,00 €"), 5_000)

        compose.onNodeWithText("Orçamento mensal").performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText("Remover orçamento"))
        compose.onNodeWithText("Remover orçamento").performClick()

        compose.waitUntil(5_000) { runBlocking { budgets.observeAll().first() }.isEmpty() }
    }

    @Test
    fun onlyExpenseCategoriesHaveABudget() {
        show()

        compose.onNodeWithText("Ordenado").performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText("Editar categoria"))
        compose.onNodeWithText("Orçamento mensal").assertDoesNotExist()

        // Despesa only in the draft (not saved yet): still no budget.
        compose.onNodeWithText("Despesa").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Orçamento mensal").assertDoesNotExist()
    }

    @Test
    fun deletingAsksWithTheCountsThenLeavesTheMovementsToOtherRules() {
        val (cafes, groceries) = runBlocking {
            val cafes = categories.create("Cafés", "local_cafe", 3, CategoryType.EXPENSE)
            rules.create("DELTA", RuleField.MERCHANT, null, cafes, PRIORITY_LEARNED, RuleOrigin.MANUAL)
            db.transactionDao().insertAll(
                listOf(
                    testTransaction(description = "COMPRA DELTA CAFES", merchant = "DELTA CAFES", categoryId = cafes),
                    // Also matches the default PINGO DOCE rule, which takes it once Cafés is gone.
                    testTransaction(description = "COMPRA PINGO DOCE DELTA", merchant = "PINGO DOCE DELTA", categoryId = cafes),
                ),
            )
            cafes to categories.observeAll().first().single { it.name == "Supermercado" }.id
        }
        show()

        compose.onNodeWithText("Cafés").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Apagar categoria"))
        compose.onNodeWithText("Apagar categoria").performClick()
        compose.waitUntilAtLeastOneExists(hasText("2 movimentos e 1 regra usam esta categoria.", substring = true), 5_000)
        compose.onNodeWithText(
            "2 movimentos e 1 regra usam esta categoria. Os movimentos ficam por classificar e as regras são apagadas.",
        ).assertIsDisplayed()

        compose.onNodeWithText("Apagar").performClick()

        compose.waitUntil(5_000) { runBlocking { db.transactionDao().nonManual().none { it.categoryId == cafes } } }
        compose.waitUntil(5_000) {
            runBlocking { db.transactionDao().nonManual().any { it.merchant == "PINGO DOCE DELTA" && it.categoryId == groceries } }
        }
        val movements = runBlocking { db.transactionDao().nonManual() }
        assertNull(movements.single { it.merchant == "DELTA CAFES" }.categoryId)
        assertEquals(groceries, movements.single { it.merchant == "PINGO DOCE DELTA" }.categoryId)
        assertEquals(0, runBlocking { db.ruleDao().countFor(cafes) })
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Cafés")).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun deletingHandsItsManualMovementsBackToTheRules() {
        val (manualId, groceries) = runBlocking {
            val cafes = categories.create("Cafés", "local_cafe", 3, CategoryType.EXPENSE)
            val ids = db.transactionDao().insertAll(
                listOf(
                    // Put in Cafés by hand, although the default PINGO DOCE rule matches it.
                    testTransaction(description = "COMPRA PINGO DOCE NOVO", merchant = "PINGO DOCE NOVO", categoryId = cafes, categoryManual = true),
                ),
            )
            ids.single() to categories.observeAll().first().single { it.name == "Supermercado" }.id
        }
        show()

        compose.onNodeWithText("Cafés").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Apagar categoria"))
        compose.onNodeWithText("Apagar categoria").performClick()
        compose.waitUntilAtLeastOneExists(hasText("1 movimento e 0 regras usam esta categoria.", substring = true), 5_000)
        compose.onNodeWithText("Apagar").performClick()

        compose.waitUntil(5_000) { runBlocking { db.transactionDao().get(manualId)?.categoryId == groceries } }
        val movement = runBlocking { db.transactionDao().get(manualId)!! }
        assertEquals(false, movement.categoryManual)
        assertEquals(groceries, movement.categoryId)
    }

    @Test
    fun reorderWritesTheNewOrderAndTheLastDropWins() {
        val viewModel = store.own(CategoriesViewModel(categories, RuleLearner(db, rules), BudgetRepository(db.budgetDao()), appScope))
        val ids = runBlocking { categories.observeAll().first().map { it.id } }

        runBlocking {
            viewModel.reorder(ids.reversed())
            viewModel.reorder(ids).join()
            // Unchanged: nothing to write.
            viewModel.reorder(ids).join()
        }

        assertEquals(ids, runBlocking { categories.observeAll().first().map { it.id } })
        runBlocking { viewModel.reorder(ids.reversed()).join() }
        assertEquals(ids.reversed(), runBlocking { categories.observeAll().first().map { it.id } })
    }

    @Test
    fun movingARowDownReordersItInItsGroupAndSavesTheWholeOrder() {
        val orders = mutableListOf<List<Long>>()
        val all = runBlocking { categories.observeAll().first() }
        val state = CategoriesUiState(
            groups = CategoryType.entries.map { t -> CategoryGroup(t, all.filter { it.type == t }) },
            loaded = true,
        )
        compose.setContent {
            WalIntelTheme {
                CategoriesScreen(
                    state = state,
                    contentPadding = PaddingValues(),
                    onBack = {},
                    onSave = {},
                    onReorder = { orders += it },
                    onRequestDelete = {},
                    onCancelDelete = {},
                    onConfirmDelete = {},
                    onSetBudget = { _, _ -> },
                    onRemoveBudget = {},
                )
            }
        }

        // The same move a drag makes, through the row's accessibility action.
        compose.onNodeWithText("Supermercado").performCustomAccessibilityActionWithLabel("Mover para baixo")
        compose.waitForIdle()

        val supermercado = all.single { it.name == "Supermercado" }.id
        val refeicoes = all.single { it.name == "Refeições" }.id
        val expected = all.map { it.id }.filter { it != supermercado }.toMutableList()
        expected.add(expected.indexOf(refeicoes) + 1, supermercado)
        assertEquals(listOf<List<Long>>(expected), orders)
        compose.onNodeWithText("Supermercado").assertIsDisplayed()
    }

    @Test
    fun nameErrorIgnoresCaseAccentsAndSpacesButNotItself() {
        val existing = runBlocking { categories.observeAll().first() }
        val groceries = existing.single { it.name == "Supermercado" }
        assertEquals(NameError.TAKEN, nameError("  supermercado ", null, existing))
        assertEquals(NameError.TAKEN, nameError("REFEICOES", null, existing))
        assertEquals(NameError.EMPTY, nameError("   ", null, existing))
        assertNull(nameError("Supermercado", groceries.id, existing))
        assertNull(nameError("Cafés", null, existing))
    }
}
