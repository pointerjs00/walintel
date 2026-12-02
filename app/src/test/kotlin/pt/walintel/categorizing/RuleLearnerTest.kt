package pt.walintel.categorizing

import android.app.Application
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.core.rules.PRIORITY_LEARNED
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.rules.RuleSuggestion
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.RuleRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.db.TransactionEntity
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.testSeeder
import pt.walintel.data.testTransaction
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RuleLearnerTest {
    private lateinit var db: WalIntelDatabase
    private lateinit var rules: RuleRepository
    private lateinit var learner: RuleLearner
    private lateinit var categories: Map<String, Long>

    private val groceries get() = categories.getValue("Supermercado")
    private val meals get() = categories.getValue("Refeições")
    private val transport get() = categories.getValue("Transportes")
    private val leisure get() = categories.getValue("Lazer e saídas")

    @Before
    fun setUp() = runTest {
        db = TestDatabase.create()
        testSeeder(db).seedIfEmpty()
        rules = RuleRepository(db, TestClock)
        learner = RuleLearner(db, rules)
        categories = db.categoryDao().observeAll(true).first().associate { it.name to it.id }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun insert(vararg txs: TransactionEntity): List<Long> =
        db.transactionDao().insertAll(txs.toList())

    private fun purchase(merchant: String, n: Int, categoryId: Long? = null, manual: Boolean = false) =
        testTransaction(
            description = "COMPRA $merchant 12345$n/01",
            merchant = merchant,
            orderInDay = n,
            categoryId = categoryId,
            categoryManual = manual,
        )

    private suspend fun tx(id: Long) = db.transactionDao().get(id)!!

    private suspend fun learnedRules() = db.ruleDao().getAll().filter { it.origin == RuleOrigin.LEARNED }

    /** m1 and m2 not manual and uncategorized; m3 manual in Refeições. */
    private suspend fun threeSkal(): List<Long> = insert(
        purchase("PADARIA AURORA", 1),
        purchase("PADARIA AURORA", 2),
        purchase("PADARIA AURORA", 3, categoryId = meals, manual = true),
    )

    @Test
    fun categorizeWithRuleLearnsItAndSparesManualMovements() = runTest {
        val (m1, m2, m3) = threeSkal()

        val changed = learner.categorize(m1, groceries, RuleSuggestion("PADARIA AURORA", RuleField.MERCHANT))

        assertEquals(1, changed)
        assertEquals(groceries, tx(m1).categoryId)
        assertTrue(tx(m1).categoryManual)
        assertEquals(groceries, tx(m2).categoryId)
        assertFalse(tx(m2).categoryManual)
        assertEquals(meals, tx(m3).categoryId)
        assertTrue(tx(m3).categoryManual)
        val rule = learnedRules().single()
        assertEquals("PADARIA AURORA", rule.text)
        assertEquals(RuleField.MERCHANT, rule.field)
        assertNull(rule.kind)
        assertEquals(groceries, rule.categoryId)
        assertEquals(PRIORITY_LEARNED, rule.priority)
    }

    @Test
    fun categorizeWithoutRuleOnlyChangesThatMovement() = runTest {
        val (m1, m2, m3) = threeSkal()
        val rulesBefore = db.ruleDao().count()

        assertEquals(0, learner.categorize(m1, groceries, rule = null))

        assertEquals(groceries, tx(m1).categoryId)
        assertTrue(tx(m1).categoryManual)
        assertNull(tx(m2).categoryId)
        assertEquals(meals, tx(m3).categoryId)
        assertEquals(rulesBefore, db.ruleDao().count())
    }

    @Test
    fun categorizeAgainWithSameRuleUpdatesItInsteadOfDuplicating() = runTest {
        val (m1, m2, _) = threeSkal()
        learner.categorize(m1, groceries, RuleSuggestion("PADARIA AURORA", RuleField.MERCHANT))

        val changed = learner.categorize(m1, leisure, RuleSuggestion("padaria aurora ", RuleField.MERCHANT))

        assertEquals(1, changed)
        assertEquals(leisure, learnedRules().single().categoryId)
        assertEquals(leisure, tx(m2).categoryId)
    }

    @Test
    fun deletingLearnedRuleAndReapplyingClearsOnlyNonManual() = runTest {
        val (m1, m2, m3) = threeSkal()
        learner.categorize(m1, groceries, RuleSuggestion("PADARIA AURORA", RuleField.MERCHANT))

        rules.delete(learnedRules().single().id)
        assertEquals(1, learner.reapplyRules())

        assertNull(tx(m2).categoryId)
        assertEquals(groceries, tx(m1).categoryId)
        assertTrue(tx(m1).categoryManual)
        assertEquals(meals, tx(m3).categoryId)
    }

    @Test
    fun editingLearnedRuleAndReapplyingMovesOnlyNonManual() = runTest {
        val (m1, m2, m3) = threeSkal()
        learner.categorize(m1, groceries, RuleSuggestion("PADARIA AURORA", RuleField.MERCHANT))

        rules.update(learnedRules().single().copy(categoryId = leisure))
        assertEquals(1, learner.reapplyRules())

        assertEquals(leisure, tx(m2).categoryId)
        assertEquals(groceries, tx(m1).categoryId)
        assertEquals(meals, tx(m3).categoryId)
        assertEquals(0, learner.reapplyRules())
    }

    @Test
    fun learnedRuleBeatsLongerDefaultRule() = runTest {
        val (u1, u2) = insert(purchase("UBER TRIP", 1), purchase("UBER TRIP", 2))
        learner.reapplyRules()
        assertEquals(transport, tx(u2).categoryId)

        val changed = learner.categorize(u1, leisure, RuleSuggestion("UBER", RuleField.MERCHANT))

        assertEquals(1, changed)
        assertEquals(leisure, tx(u2).categoryId)
    }

    @Test
    fun resetToAutomaticTakesTheRuleCategory() = runTest {
        val (m) = insert(purchase("LIDL", 1, categoryId = meals, manual = true))

        learner.resetToAutomatic(m)

        assertEquals(groceries, tx(m).categoryId)
        assertFalse(tx(m).categoryManual)
    }

    @Test
    fun resetToAutomaticWithoutMatchingRuleLeavesItUncategorized() = runTest {
        val (m) = insert(purchase("PADARIA AURORA", 1, categoryId = meals, manual = true))

        learner.resetToAutomatic(m)

        assertNull(tx(m).categoryId)
        assertFalse(tx(m).categoryManual)
    }

    @Test
    fun countSimilarCountsNonManualAtWordStarts() = runTest {
        val (m1) = threeSkal()
        insert(purchase("XPADARIA AURORA", 4), purchase("ALPADARIA AURORA-2", 5), purchase("LOJA PADARIA AURORA", 6))
        val s = RuleSuggestion("PADARIA AURORA", RuleField.MERCHANT)

        // m1, m2 and LOJA PADARIA AURORA; not the manual one nor mid-word matches.
        assertEquals(3, learner.countSimilar(s))
        assertEquals(2, learner.countSimilar(s, excludeId = m1))
        assertEquals(0, learner.countSimilar(RuleSuggestion("", RuleField.MERCHANT)))
    }

    @Test
    fun learningOverDefaultRuleRepointsItAsLearned() = runTest {
        val (m1, m2) = insert(purchase("LIDL", 1), purchase("LIDL", 2))
        learner.reapplyRules()
        assertEquals(groceries, tx(m2).categoryId)

        assertEquals(1, learner.categorize(m1, meals, RuleSuggestion("LIDL", RuleField.MERCHANT)))

        val lidl = db.ruleDao().getAll().filter { it.text == "LIDL" }.single()
        assertEquals(RuleOrigin.LEARNED, lidl.origin)
        assertEquals(meals, lidl.categoryId)
        assertTrue(lidl.priority <= PRIORITY_LEARNED)
        assertEquals(meals, tx(m2).categoryId)
    }

    @Test
    fun countSimilarWithTargetCountsOnlyMovementsThatWouldChange() = runTest {
        // A learned UBER EATS -> Refeições, applied to a non-manual UBER EATS movement.
        val (e0, e1) = insert(purchase("UBER EATS", 1), purchase("UBER EATS", 2))
        learner.categorize(e0, meals, RuleSuggestion("UBER EATS", RuleField.MERCHANT))
        val (t1, x1) = insert(
            purchase("UBER TRIP", 3, categoryId = transport),
            purchase("UBER BOAT", 4, categoryId = leisure),
        )
        assertEquals(meals, tx(e1).categoryId)
        val uber = RuleSuggestion("UBER", RuleField.MERCHANT)

        // Only UBER TRIP would move: UBER EATS keeps the longer learned rule, UBER BOAT is in Lazer.
        assertEquals(1, learner.countSimilar(uber, targetCategoryId = leisure))
        assertEquals(0, learner.countSimilar(uber, excludeId = t1, targetCategoryId = leisure))
        // Without a target: every non-manual match.
        assertEquals(3, learner.countSimilar(uber))
        assertEquals(leisure, tx(x1).categoryId)
    }

    @Test
    fun countSimilarWithTargetInSkalScenario() = runTest {
        threeSkal()
        val s = RuleSuggestion("PADARIA AURORA", RuleField.MERCHANT)
        assertEquals(2, learner.countSimilar(s, targetCategoryId = groceries))
    }

    @Test
    fun suggestionIsNullWhenTextIsBlank() {
        assertNull(learner.suggestion(purchase(" ", 1).copy(merchant = "  ")))
    }

    @Test
    fun suggestionUsesStoredFields() {
        assertEquals(
            RuleSuggestion("PADARIA AURORA", RuleField.MERCHANT),
            learner.suggestion(purchase("PADARIA AURORA", 1)),
        )
        val transfer = testTransaction(description = "IPS/R1-FULANO DE TAL", counterparty = "Fulano de Tal")
            .copy(kind = TransactionKind.TRANSFER_IN)
        assertEquals(RuleSuggestion("FULANO DE TAL", RuleField.COUNTERPARTY), learner.suggestion(transfer))
        assertNull(learner.suggestion(transfer.copy(kind = TransactionKind.WITHDRAWAL)))
    }

    // Categorizing several movements at once.

    private val skal = RuleSuggestion("PADARIA AURORA", RuleField.MERCHANT)

    @Test
    fun categorizeManyWithoutRuleMovesTheSelectedByHandAndLearnsNothing() = runTest {
        val ids = insert(purchase("ALFA LDA", 1), purchase("BETA LDA", 2), purchase("GAMA LDA", 3))
        val rulesBefore = db.ruleDao().count()

        val result = learner.categorizeMany(ids.toSet(), groceries, rule = null)

        assertEquals(3, result.changed)
        assertEquals(0, result.others)
        for (id in ids) {
            assertEquals(groceries, tx(id).categoryId)
            assertTrue(tx(id).categoryManual)
        }
        assertEquals(rulesBefore, db.ruleDao().count())
    }

    @Test
    fun categorizeManyWithRuleMovesTheOthersToo() = runTest {
        val ids = insert(*(1..5).map { purchase("PADARIA AURORA", it) }.toTypedArray())
        val selected = ids.take(3).toSet()
        assertEquals(2, learner.countSimilar(skal, excludeIds = selected, targetCategoryId = groceries))

        val result = learner.categorizeMany(selected, groceries, skal)

        assertEquals(3, result.changed)
        assertEquals(2, result.others)
        for (id in ids) assertEquals(groceries, tx(id).categoryId)
        assertTrue(selected.all { tx(it).categoryManual })
        assertFalse(ids.drop(3).any { tx(it).categoryManual })
        assertEquals(groceries, learnedRules().single().categoryId)
    }

    @Test
    fun changedCountsOnlyTheSelectedThatActuallyChanged() = runTest {
        val ids = insert(purchase("ALFA LDA", 1, categoryId = groceries, manual = true), purchase("BETA LDA", 2))

        assertEquals(1, learner.categorizeMany(ids.toSet(), groceries, rule = null).changed)
    }

    @Test
    fun undoRestoresCategoriesManualFlagsAndDeletesTheCreatedRule() = runTest {
        val ids = insert(
            purchase("PADARIA AURORA", 1),
            purchase("PADARIA AURORA", 2, categoryId = meals, manual = true),
            purchase("PADARIA AURORA", 3),
            purchase("PADARIA AURORA", 4),
        )
        val selected = ids.take(2).toSet()
        val result = learner.categorizeMany(selected, groceries, skal)
        assertEquals(groceries, tx(ids[3]).categoryId)

        learner.undo(result.undo)

        assertNull(tx(ids[0]).categoryId)
        assertFalse(tx(ids[0]).categoryManual)
        assertEquals(meals, tx(ids[1]).categoryId)
        assertTrue(tx(ids[1]).categoryManual)
        assertNull(tx(ids[2]).categoryId)
        assertNull(tx(ids[3]).categoryId)
        assertTrue(learnedRules().isEmpty())
    }

    @Test
    fun undoPutsARepointedRuleBackAsItWas() = runTest {
        val ids = insert(purchase("LIDL", 1), purchase("LIDL", 2), purchase("LIDL", 3))
        learner.reapplyRules()
        val before = db.ruleDao().getAll().single { it.text == "LIDL" }
        assertEquals(RuleOrigin.DEFAULT, before.origin)

        val result = learner.categorizeMany(ids.take(2).toSet(), meals, RuleSuggestion("LIDL", RuleField.MERCHANT))
        assertEquals(1, result.others)
        assertEquals(meals, tx(ids[2]).categoryId)

        learner.undo(result.undo)

        assertEquals(before, db.ruleDao().getAll().single { it.text == "LIDL" })
        for (id in ids) {
            assertEquals(groceries, tx(id).categoryId)
            assertFalse(tx(id).categoryManual)
        }
    }

    @Test
    fun aManualMovementOutsideTheSelectionNeverChanges() = runTest {
        val (m1, m2, m3) = threeSkal()

        val result = learner.categorizeMany(setOf(m1), groceries, skal)

        assertEquals(1, result.others)
        assertEquals(groceries, tx(m2).categoryId)
        assertEquals(meals, tx(m3).categoryId)
        assertTrue(tx(m3).categoryManual)
        learner.undo(result.undo)
        assertEquals(meals, tx(m3).categoryId)
        assertTrue(tx(m3).categoryManual)
    }

    @Test
    fun categorizingAndUndoingTwelveHundredMovementsGoesInBlocksAndPutsEachBack() = runTest {
        // Three earlier states, interleaved: left to the rules, by hand in Refeições, by hand in Lazer.
        val ids = insert(
            *(1..1200).map { n ->
                when (n % 3) {
                    0 -> purchase("PADARIA AURORA", n)
                    1 -> purchase("PADARIA AURORA", n, categoryId = meals, manual = true)
                    else -> purchase("PADARIA AURORA", n, categoryId = leisure, manual = true)
                }
            }.toTypedArray(),
        )
        val (outsideRule, outsideManual) = insert(
            purchase("PADARIA AURORA", 2001),
            purchase("PADARIA AURORA", 2002, categoryId = transport, manual = true),
        )
        val before = ids.associateWith { tx(it) }

        val result = learner.categorizeMany(ids.toSet(), groceries, skal)

        assertEquals(1200, result.changed)
        assertEquals(1, result.others)
        for (id in ids) {
            assertEquals(groceries, tx(id).categoryId)
            assertTrue(tx(id).categoryManual)
        }
        assertEquals(groceries, tx(outsideRule).categoryId)
        assertEquals(transport, tx(outsideManual).categoryId)

        learner.undo(result.undo)

        for (id in ids) {
            assertEquals(before.getValue(id).categoryId, tx(id).categoryId, "movement $id")
            assertEquals(before.getValue(id).categoryManual, tx(id).categoryManual, "movement $id")
        }
        assertNull(tx(outsideRule).categoryId)
        assertEquals(transport, tx(outsideManual).categoryId)
        assertTrue(tx(outsideManual).categoryManual)
        assertTrue(learnedRules().isEmpty())
    }

    @Test
    fun commonSuggestionOnlyWhenAllAgree() = runTest {
        val (a, b) = insert(purchase("PADARIA AURORA", 1), purchase("PADARIA AURORA", 2))
        val (c) = insert(purchase("ALFA LDA", 3))

        assertEquals(skal, learner.commonSuggestion(listOf(tx(a), tx(b))))
        assertNull(learner.commonSuggestion(listOf(tx(a), tx(c))))
        assertNull(learner.commonSuggestion(emptyList()))
        val salary = testTransaction(description = "ORDENADO X", merchant = "X").copy(kind = TransactionKind.SALARY)
        assertNull(learner.commonSuggestion(listOf(salary, salary)))
    }
}
