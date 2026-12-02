package pt.walintel.ui.rules

import android.app.Application
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.categorizing.RuleLearner
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.CategoryRepository
import pt.walintel.data.RuleRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.TransactionRepository
import pt.walintel.data.clearAndAwait
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.own
import pt.walintel.data.testSeeder
import pt.walintel.data.testTransaction
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RulesViewModelTest {
    private lateinit var db: WalIntelDatabase
    private lateinit var rules: RuleRepository
    private lateinit var vm: RulesViewModel
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = ViewModelStore()
    private var meals = 0L
    private var groceries = 0L
    private var other = 0L
    private var salary = 0L
    private var otherIncome = 0L

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = TestDatabase.create()
        rules = RuleRepository(db, TestClock)
        runBlocking {
            testSeeder(db).seedIfEmpty()
            val all = db.categoryDao().observeAll(false).first()
            meals = all.single { it.name == "Refeições" }.id
            groceries = all.single { it.name == "Supermercado" }.id
            other = all.single { it.name == "Outros" }.id
            salary = all.single { it.name == "Ordenado" }.id
            otherIncome = all.single { it.name == "Outras entradas" }.id
            db.transactionDao().insertAll(
                listOf(
                    testTransaction(description = "COMPRA CONTINENTE MODELO", merchant = "CONTINENTE MODELO"),
                    testTransaction(description = "COMPRA CONTINENTE BOM DIA", merchant = "CONTINENTE BOM DIA"),
                    // Manual: not left to the rules, so no rule counts it.
                    testTransaction(description = "COMPRA CONTINENTE ONLINE", merchant = "CONTINENTE ONLINE", categoryId = meals, categoryManual = true),
                    testTransaction(description = "COMPRA PADARIA DO BAIRRO", merchant = "PADARIA DO BAIRRO"),
                    testTransaction(description = "COMPRA PADARIA CENTRAL", merchant = "PADARIA CENTRAL", categoryId = groceries, categoryManual = true),
                    // Caught by the seeded kind-only rule (empty text + SALARY).
                    testTransaction(description = "ORDENADO EMPRESA FICTICIA", merchant = "EMPRESA FICTICIA", amountCents = 150_000)
                        .copy(kind = TransactionKind.SALARY),
                ),
            )
            RuleLearner(db, rules).reapplyRules()
        }
        vm = RulesViewModel(
            rules = rules,
            categories = CategoryRepository(db),
            transactions = TransactionRepository(db),
            learner = RuleLearner(db, rules),
            appScope = appScope,
            computeDispatcher = Dispatchers.Default,
        ).also { store.own(it) }
    }

    @After
    fun tearDown() {
        store.clearAndAwait()
        closeAfterViewModels(db, store, appScope)
        Dispatchers.resetMain()
    }

    private fun awaitState(predicate: (RulesUiState) -> Boolean): RulesUiState = runBlocking {
        withTimeout(5_000) { vm.state.first { it.loaded && predicate(it) } }
    }

    private fun movement(merchant: String) = runBlocking {
        db.transactionDao().between(java.time.LocalDate.MIN, java.time.LocalDate.MAX).single { it.merchant == merchant }
    }

    @Test
    fun eachRuleCountsTheNonManualMovementsItMatches() {
        val state = awaitState { true }

        val continente = state.rows.single { it.rule.text == "CONTINENTE" }
        assertEquals(2, continente.matches)
        assertEquals(RuleOrigin.DEFAULT, continente.rule.origin)
        assertEquals("Supermercado", continente.category.name)
        assertEquals(0, state.rows.single { it.rule.text == "PINGO DOCE" }.matches)
    }

    @Test
    fun aNewRuleIsTheUsersNormalizedAndReappliedButNeverTouchesManualMovements() {
        runBlocking { vm.save(RuleDraft(text = " padaria ", field = RuleField.MERCHANT, categoryId = meals)).join() }

        val row = awaitState { s -> s.rows.any { it.rule.text == "PADARIA" } }.rows.single { it.rule.text == "PADARIA" }
        assertEquals(RuleOrigin.MANUAL, row.rule.origin)
        assertEquals(1, row.matches)
        assertEquals(meals, movement("PADARIA DO BAIRRO").categoryId)
        assertEquals(groceries, movement("PADARIA CENTRAL").categoryId)
    }

    @Test
    fun editingARuleMakesItTheUsersAndReapplies() {
        val continente = awaitState { true }.rows.single { it.rule.text == "CONTINENTE" }.rule

        runBlocking { vm.save(RuleDraft(continente.id, "CONTINENTE", RuleField.MERCHANT, other)).join() }

        val row = awaitState { s -> s.rows.any { it.rule.id == continente.id && it.rule.categoryId == other } }
            .rows.single { it.rule.id == continente.id }
        assertEquals(RuleOrigin.MANUAL, row.rule.origin)
        assertEquals(other, movement("CONTINENTE MODELO").categoryId)
        assertEquals(other, movement("CONTINENTE BOM DIA").categoryId)
        // The rule matches it too, but a movement categorized by hand never moves.
        assertEquals(meals, movement("CONTINENTE ONLINE").categoryId)
        assertEquals(true, movement("CONTINENTE ONLINE").categoryManual)
    }

    @Test
    fun theSalaryRuleShowsItsKindAndCanBePointedElsewhere() {
        val rule = awaitState { true }.rows.single { it.rule.kind == TransactionKind.SALARY }
        assertEquals("", rule.rule.text)
        assertEquals(1, rule.matches)
        assertEquals(salary, movement("EMPRESA FICTICIA").categoryId)

        runBlocking { vm.save(RuleDraft(rule.rule.id, "", rule.rule.field, otherIncome, TransactionKind.SALARY)).join() }

        val saved = awaitState { s -> s.rows.any { it.rule.id == rule.rule.id && it.rule.categoryId == otherIncome } }
            .rows.single { it.rule.id == rule.rule.id }.rule
        assertEquals(TransactionKind.SALARY, saved.kind)
        assertEquals(otherIncome, movement("EMPRESA FICTICIA").categoryId)
    }

    @Test
    fun aRuleLikeAnExistingOneIsNotSaved() {
        val before = awaitState { true }.rows.size

        runBlocking { vm.save(RuleDraft(text = "pingo doce", field = RuleField.MERCHANT, categoryId = meals)).join() }

        assertEquals(before, runBlocking { db.ruleDao().count() })
        assertEquals(1, runBlocking { db.ruleDao().getAll().count { it.text == "PINGO DOCE" } })
    }

    @Test
    fun deletingARuleReappliesTheRest() {
        val continente = awaitState { true }.rows.single { it.rule.text == "CONTINENTE" }.rule
        assertEquals(groceries, movement("CONTINENTE MODELO").categoryId)

        runBlocking { vm.delete(continente.id).join() }

        awaitState { s -> s.rows.none { it.rule.id == continente.id } }
        assertNull(movement("CONTINENTE MODELO").categoryId)
        assertEquals(meals, movement("CONTINENTE ONLINE").categoryId)
    }
}
