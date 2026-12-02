package pt.walintel.data

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.categorizing.BulkResult
import pt.walintel.categorizing.BulkUndo
import pt.walintel.categorizing.RuleLearner
import pt.walintel.core.analysis.RecurringState
import pt.walintel.core.rules.PRIORITY_LEARNED
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.rules.RuleSuggestion
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.tips.TipThresholds
import pt.walintel.data.db.WalIntelDatabase
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AnalysisReposTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var db: WalIntelDatabase
    private lateinit var rules: RuleRepository
    private lateinit var learner: RuleLearner
    private lateinit var refunds: RefundRepository
    private lateinit var budgets: BudgetRepository
    private lateinit var recurring: RecurringRepository
    private lateinit var tips: TipRepository
    private var groceries = 0L
    private var gifts = 0L

    private val clock: Clock = Clock.fixed(Instant.parse("2026-12-02T09:30:00Z"), ZoneOffset.UTC)

    @Before
    fun setUp() = runTest {
        db = TestDatabase.create()
        rules = RuleRepository(db, TestClock)
        learner = RuleLearner(db, rules)
        refunds = RefundRepository(db, learner)
        budgets = BudgetRepository(db.budgetDao())
        recurring = RecurringRepository(db.recurringStateDao())
        tips = TipRepository(db.dismissedTipDao(), clock)
        groceries = db.categoryDao().insert(testCategory("Supermercado", 0))
        gifts = db.categoryDao().insert(testCategory("Prendas", 1))
    }

    @After
    fun tearDown() = db.close()

    private suspend fun tx(id: Long) = db.transactionDao().get(id)!!

    /**
     * A debit in Supermercado (by the rules) and an IPS credit from FULANO DE TAL, uncategorized.
     */
    private suspend fun expenseAndCredit(): Pair<Long, Long> {
        val (expense, credit) = db.transactionDao().insertAll(
            listOf(
                testTransaction(description = "COMPRA LOJA FICTICIA", amountCents = -3_000, categoryId = groceries),
                testTransaction(
                    description = "TRF IPS/R1-FULANO DE TAL",
                    amountCents = 1_500,
                    merchant = "FULANO DE TAL",
                    counterparty = "FULANO DE TAL",
                ).copy(kind = TransactionKind.TRANSFER_IN),
            ),
        )
        return expense to credit
    }

    @Test
    fun linkPutsTheCreditInTheExpenseCategoryByHand() = runTest {
        val (expense, credit) = expenseAndCredit()

        refunds.link(credit, expense)

        assertEquals(mapOf(credit to expense), refunds.observeAll().first())
        assertEquals(groceries, tx(credit).categoryId)
        assertTrue(tx(credit).categoryManual)
        // Only the credit changes.
        assertEquals(groceries, tx(expense).categoryId)
        assertFalse(tx(expense).categoryManual)
    }

    @Test
    fun linkOnlyAcceptsACreditAndADebit() = runTest {
        val (expense, credit) = expenseAndCredit()

        assertFailsWith<IllegalArgumentException> { refunds.link(expense, credit) }
        assertFailsWith<IllegalArgumentException> { refunds.link(credit, credit) }
        assertFailsWith<IllegalArgumentException> { refunds.link(credit, 9_999) }
        assertTrue(refunds.observeAll().first().isEmpty())
        assertNull(tx(credit).categoryId)
        assertFalse(tx(credit).categoryManual)
    }

    @Test
    fun unlinkHandsAnIpsCreditBackToUncategorized() = runTest {
        val (expense, credit) = expenseAndCredit()
        refunds.link(credit, expense)

        refunds.unlink(credit)

        assertTrue(refunds.observeAll().first().isEmpty())
        assertNull(tx(credit).categoryId)
        assertFalse(tx(credit).categoryManual)
    }

    @Test
    fun unlinkHandsTheCreditBackToAMatchingRule() = runTest {
        val (expense, credit) = expenseAndCredit()
        refunds.link(credit, expense)
        rules.create("FULANO DE TAL", RuleField.COUNTERPARTY, null, gifts, PRIORITY_LEARNED, RuleOrigin.MANUAL)

        refunds.unlink(credit)

        assertEquals(gifts, tx(credit).categoryId)
        assertFalse(tx(credit).categoryManual)
    }

    // A linked credit follows its expense's category, whatever changes it.

    private suspend fun linkedPair(): Pair<Long, Long> =
        expenseAndCredit().also { (expense, credit) -> refunds.link(credit, expense) }

    private suspend fun assertCreditFollows(credit: Long, categoryId: Long?) {
        assertEquals(categoryId, tx(credit).categoryId)
        assertTrue(tx(credit).categoryManual)
    }

    @Test
    fun theCreditFollowsWhenTheExpenseIsCategorized() = runTest {
        val (expense, credit) = linkedPair()

        learner.categorize(expense, gifts, rule = null)

        assertCreditFollows(credit, gifts)
    }

    @Test
    fun aCreditLinkedToAnUncategorizedExpenseFollowsItLater() = runTest {
        val (expense, credit) = expenseAndCredit()
        db.transactionDao().setCategory(expense, null, manual = false)
        refunds.link(credit, expense)
        assertCreditFollows(credit, null)

        learner.categorize(expense, gifts, rule = null)

        assertCreditFollows(credit, gifts)
    }

    @Test
    fun theCreditFollowsWhenTheRulesMoveTheExpense() = runTest {
        val (_, credit) = linkedPair()
        rules.create("LOJA FICTICIA", RuleField.MERCHANT, null, gifts, PRIORITY_LEARNED, RuleOrigin.MANUAL)

        learner.reapplyRules()

        assertCreditFollows(credit, gifts)
    }

    @Test
    fun theCreditFollowsWhenTheExpenseGoesBackToAutomatic() = runTest {
        val (expense, credit) = linkedPair()
        rules.create("LOJA FICTICIA", RuleField.MERCHANT, null, groceries, PRIORITY_LEARNED, RuleOrigin.MANUAL)
        learner.categorize(expense, gifts, rule = null)

        learner.resetToAutomatic(expense)

        assertCreditFollows(credit, groceries)
    }

    @Test
    fun theCreditFollowsABulkCategorizeAndItsUndo() = runTest {
        val (expense, credit) = expenseAndCredit()
        db.transactionDao().setCategory(expense, groceries, manual = true)
        refunds.link(credit, expense)

        val result = learner.categorizeMany(setOf(expense), gifts, rule = null)
        assertCreditFollows(credit, gifts)

        learner.undo(result.undo)
        assertCreditFollows(credit, groceries)
    }

    @Test
    fun aLinkedCreditSelectedWithoutItsExpenseStaysWithIt() = runTest {
        val (_, credit) = linkedPair()
        // So the rules keep the expense where it is.
        rules.create("LOJA FICTICIA", RuleField.MERCHANT, null, groceries, PRIORITY_LEARNED, RuleOrigin.MANUAL)

        val result = learner.categorizeMany(setOf(credit), gifts, rule = null)

        assertCreditFollows(credit, groceries)
        assertEquals(0, result.changed)
    }

    @Test
    fun linkedCreditsAloneLearnNoRule() = runTest {
        val (_, credit) = linkedPair()
        assertNull(learner.commonSuggestion(listOf(tx(credit))))
        val before = db.transactionDao().observeAll().first()

        val result = learner.categorizeMany(setOf(credit), gifts, RuleSuggestion("FULANO DE TAL", RuleField.COUNTERPARTY))

        assertTrue(rules.specs().isEmpty())
        assertEquals(before, db.transactionDao().observeAll().first())
        assertEquals(BulkResult(changed = 0, others = 0, linkedSkipped = 1, undo = BulkUndo(emptyList(), null)), result)
    }

    @Test
    fun undoAfterUnlinkingLeavesTheCreditAsUnlinkLeftIt() = runTest {
        val (expense, credit) = expenseAndCredit()
        db.transactionDao().setCategory(expense, groceries, manual = true)
        refunds.link(credit, expense)

        val result = learner.categorizeMany(setOf(expense, credit), gifts, rule = null)
        // Its expense is selected too, so the credit went along.
        assertEquals(0, result.linkedSkipped)
        assertEquals(2, result.changed)
        assertCreditFollows(credit, gifts)
        refunds.unlink(credit)

        learner.undo(result.undo)

        assertEquals(groceries, tx(expense).categoryId)
        assertNull(tx(credit).categoryId)
        assertFalse(tx(credit).categoryManual)
    }

    @Test
    fun deletingTheExpensesCategoryLeavesTheCreditUncategorizedToo() = runTest {
        val (expense, credit) = linkedPair()
        // A rule that would take the credit, were it not linked.
        rules.create("FULANO DE TAL", RuleField.COUNTERPARTY, null, gifts, PRIORITY_LEARNED, RuleOrigin.MANUAL)

        learner.thenReapply { CategoryRepository(db).delete(groceries) }

        assertNull(tx(expense).categoryId)
        assertCreditFollows(credit, null)
        assertEquals(mapOf(credit to expense), refunds.observeAll().first())
    }

    @Test
    fun settingTheExpensesCategoryDirectlyMovesTheCredit() = runTest {
        val (expense, credit) = linkedPair()

        TransactionRepository(db).setCategory(expense, gifts, manual = true)

        assertCreditFollows(credit, gifts)
    }

    @Test
    fun deletingTheExpenseDeletesTheLink() = runTest {
        val (expense, credit) = expenseAndCredit()
        refunds.link(credit, expense)

        db.openHelper.writableDatabase.execSQL("DELETE FROM transactions WHERE id = $expense")

        assertTrue(refunds.observeAll().first().isEmpty())
    }

    @Test
    fun budgetsSetReplaceRemoveAndGoWithTheirCategory() = runTest {
        budgets.set(groceries, 30_000)
        budgets.set(gifts, 5_000)
        budgets.set(groceries, 25_000)
        assertEquals(mapOf(groceries to 25_000L, gifts to 5_000L), budgets.observeAll().first())

        budgets.remove(gifts)
        assertEquals(mapOf(groceries to 25_000L), budgets.observeAll().first())

        CategoryRepository(db).delete(groceries)
        assertTrue(budgets.observeAll().first().isEmpty())
    }

    @Test
    fun recurringStatesAreStoredByKey() = runTest {
        recurring.setState("NETFLIX", RecurringState.CONFIRMED)
        recurring.setState("GINASIO", RecurringState.IGNORED)
        recurring.setState("NETFLIX", RecurringState.IGNORED)

        assertEquals(
            mapOf("NETFLIX" to RecurringState.IGNORED, "GINASIO" to RecurringState.IGNORED),
            recurring.observeStates().first(),
        )
    }

    @Test
    fun dismissAndResetAll() = runTest {
        assertTrue(tips.observeDismissed().first().isEmpty())

        tips.dismiss("pace:2026-12")
        tips.dismiss("budget:3:2026-12")

        assertEquals(setOf("pace:2026-12", "budget:3:2026-12"), tips.observeDismissed().first())
        assertEquals(clock.millis(), db.dismissedTipDao().observeAll().first().first().dismissedAt)

        tips.resetAll()
        assertTrue(tips.observeDismissed().first().isEmpty())
    }

    private fun TestScope.settings() = SettingsRepository(
        PreferenceDataStoreFactory.create(scope = backgroundScope) { File(tmp.root, "settings.preferences_pb") },
    )

    @Test
    fun tipThresholdsDefaultAndPersist() {
        runTest {
            val settings = settings()
            assertEquals(TipThresholds(), settings.tipThresholds.first())
            assertEquals(TipThresholds(500, 2000, 1.8), settings.tipThresholds.first())
            settings.setTipThresholds(TipThresholds(smallSpendCents = 1_000, paceMinAverageCents = 5_000, weekdayFactor = 2.5))
        }
        runTest {
            assertEquals(TipThresholds(1_000, 5_000, 2.5), settings().tipThresholds.first())
        }
    }

    @Test
    fun recapSettingsDefaultAndPersist() {
        runTest {
            val settings = settings()
            assertTrue(settings.recapNotifications.first())
            assertNull(settings.lastRecapMonth.first())
            settings.setRecapNotifications(false)
            settings.setLastRecapMonth(YearMonth.of(2026, 11))
        }
        runTest {
            val settings = settings()
            assertFalse(settings.recapNotifications.first())
            assertEquals(YearMonth.of(2026, 11), settings.lastRecapMonth.first())
            settings.setLastRecapMonth(null)
            assertNull(settings.lastRecapMonth.first())
        }
    }
}
