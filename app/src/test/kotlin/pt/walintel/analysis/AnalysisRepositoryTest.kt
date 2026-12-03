package pt.walintel.analysis

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.categorizing.RuleLearner
import pt.walintel.core.analysis.BettingBalance
import pt.walintel.core.analysis.PersonBalance
import pt.walintel.core.analysis.RecurringState
import pt.walintel.core.statement.Account
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.summary.SummaryItem
import pt.walintel.core.summary.summarizeMonth
import pt.walintel.core.tips.BudgetLevel
import pt.walintel.core.tips.Tip
import pt.walintel.core.tips.TipThresholds
import pt.walintel.data.BudgetRepository
import pt.walintel.data.CategoryRepository
import pt.walintel.data.RecurringRepository
import pt.walintel.data.PersonRepository
import pt.walintel.data.RefundRepository
import pt.walintel.data.RuleRepository
import pt.walintel.data.SettingsRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.TipRepository
import pt.walintel.data.TransactionRepository
import pt.walintel.data.db.PersonEntity
import pt.walintel.data.db.TransactionEntity
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.testSeeder
import pt.walintel.data.testTransaction
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AnalysisRepositoryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var db: WalIntelDatabase
    private lateinit var settingsScope: CoroutineScope
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var transactions: TransactionRepository
    private lateinit var refunds: RefundRepository
    private lateinit var budgets: BudgetRepository
    private lateinit var recurring: RecurringRepository
    private lateinit var tips: TipRepository
    private lateinit var repo: AnalysisRepository

    private var groceries = 0L
    private var subscriptions = 0L
    private var betting = 0L
    private var salary = 0L
    private var nov5Expense = 0L
    private var nov10Credit = 0L

    private val october = YearMonth.of(2026, 10)
    private val november = YearMonth.of(2026, 11)

    @Before
    fun setUp() {
        db = TestDatabase.create()
        settingsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        runBlocking {
            testSeeder(db).seedIfEmpty()
            val byName = CategoryRepository(db).observeAll(includeArchived = true).first().associateBy { it.name }
            groceries = byName.getValue("Supermercado").id
            subscriptions = byName.getValue("Subscrições").id
            betting = byName.getValue("Apostas").id
            salary = byName.getValue("Ordenado").id
            seed()
        }
        val rules = RuleRepository(db, TestClock)
        transactions = TransactionRepository(db)
        refunds = RefundRepository(db, RuleLearner(db, rules))
        budgets = BudgetRepository(db.budgetDao())
        recurring = RecurringRepository(db.recurringStateDao())
        tips = TipRepository(db.dismissedTipDao(), TestClock)
        val settings = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = settingsScope) { File(tmp.root, "settings.preferences_pb") },
        )
        repo = AnalysisRepository(
            transactions,
            CategoryRepository(db),
            budgets,
            refunds,
            PersonRepository(db, RuleLearner(db, rules)),
            recurring,
            tips,
            settings,
            appScope,
            Dispatchers.Default,
        )
    }

    @After
    fun tearDown() {
        // The shared analyses outlive their collectors for a while: stop them before the database goes.
        runBlocking {
            appScope.coroutineContext.job.cancelAndJoin()
            settingsScope.coroutineContext.job.cancelAndJoin()
        }
        db.close()
    }

    /**
     * October: groceries 100 €, salary, a direct debit of 12,99 €. November: groceries 60 € + 80 €,
     * salary, the direct debit, a bet of 10 € and an IPS credit of 20 € from FULANO DE TAL.
     */
    private suspend fun seed() {
        fun day(month: Int, d: Int) = LocalDate.of(2026, month, d)
        val ids = db.transactionDao().insertAll(
            listOf(
                testTransaction("COMPRA MERCADO", -10_000, day(10, 2), merchant = "MERCADO", categoryId = groceries),
                testTransaction("ORDENADO", 100_000, day(10, 3), merchant = "EMPRESA", categoryId = salary)
                    .copy(kind = TransactionKind.SALARY),
                testTransaction("DD STREAMING", -1_299, day(10, 4), merchant = "STREAMING", categoryId = subscriptions)
                    .copy(kind = TransactionKind.DIRECT_DEBIT),
                testTransaction("ORDENADO", 100_000, day(11, 1), merchant = "EMPRESA", categoryId = salary)
                    .copy(kind = TransactionKind.SALARY),
                testTransaction("COMPRA MERCADO", -6_000, day(11, 2), merchant = "MERCADO", categoryId = groceries),
                testTransaction("DD STREAMING", -1_299, day(11, 4), merchant = "STREAMING", categoryId = subscriptions)
                    .copy(kind = TransactionKind.DIRECT_DEBIT),
                testTransaction("COMPRA MERCADO", -8_000, day(11, 5), merchant = "MERCADO", categoryId = groceries),
                testTransaction("TRF IPS/R1-FULANO DE TAL", 2_000, day(11, 10), merchant = "FULANO DE TAL", counterparty = "FULANO DE TAL")
                    .copy(kind = TransactionKind.TRANSFER_IN),
                testTransaction("APOSTA FICTICIA", -1_000, day(11, 12), merchant = "APOSTA FICTICIA", categoryId = betting),
            ),
        )
        nov5Expense = ids[6]
        nov10Credit = ids[7]
    }

    /** The analysis of [month], each value a success (the database is fine in these tests). */
    private fun AnalysisRepository.analysis(month: YearMonth) = observe(month).map { it.getOrThrow() }

    /** Skips emissions until one matches: the database answers on its own threads. */
    private suspend fun ReceiveTurbine<MonthAnalysis>.awaitAnalysis(predicate: (MonthAnalysis) -> Boolean): MonthAnalysis {
        while (true) {
            val item = awaitItem()
            if (predicate(item)) return item
        }
    }

    @Test
    fun summaryIsTheSameAsHome() = runTest {
        val home = summarizeMonth(
            transactions.observeMonth(november).first()
                .map { SummaryItem(it.transaction.amountCents, it.category?.id, it.category?.type) },
        )
        val analysis = repo.analysis(november).first()
        assertEquals(home, analysis.summary)
        assertEquals(november, analysis.month)
        assertEquals(LocalDate.of(2026, 11, 12), analysis.lastDay)
        assertEquals(30, analysis.dailyCumulative.size)
        assertEquals(16_299, analysis.dailyCumulative[11])
        assertEquals(31, analysis.previousDailyCumulative!!.size)
        assertTrue(analysis.categories.containsKey(groceries))
    }

    @Test
    fun paceComparesWithThePreviousMonth() = runTest {
        val pace = assertNotNull(repo.analysis(november).first().pace)
        assertEquals(12, pace.day)
        assertEquals(16_299, pace.spentCents)
        assertEquals(11_299, pace.previousCents)
        assertEquals(44, pace.changePercent)
    }

    @Test
    fun averagesOnlyHaveOctober() = runTest {
        val analysis = repo.analysis(november).first()
        assertEquals(mapOf(groceries to 10_000L, subscriptions to 1_299L), analysis.averages)
        // October has no earlier month: no averages and nothing to compare the pace with.
        val oct = repo.analysis(october).first()
        assertTrue(oct.averages.isEmpty())
        assertNull(oct.pace!!.previousCents)
        assertNull(oct.previousDailyCumulative)
    }

    @Test
    fun linkingARefundChangesWhatWasReceived() = runTest {
        repo.analysis(november).test {
            val before = awaitItem()
            assertEquals(RefundsSummary(receivedCents = 0, toLinkCount = 1), before.refunds)

            refunds.link(nov10Credit, nov5Expense)

            val after = awaitAnalysis { it.refunds.receivedCents != 0L }
            assertEquals(RefundsSummary(receivedCents = 2_000, toLinkCount = 0), after.refunds)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun anyUnlinkedCreditButTheSalaryIsToLinkAndItsListHasTheSameMovements() = runTest {
        fun day(d: Int) = LocalDate.of(2026, 11, d)
        val ids = db.transactionDao().insertAll(
            listOf(
                // A shop's refund: no transfer, no category.
                testTransaction("MB CREDIT VOUCHER 1234567/00", 6_490, day(15), merchant = "MB CREDIT VOUCHER")
                    .copy(kind = TransactionKind.OTHER),
                // A salary nobody categorized yet: income, never a refund.
                testTransaction("ORDENADO EXTRA", 50_000, day(20), merchant = "EMPRESA")
                    .copy(kind = TransactionKind.SALARY),
                // Already linked, to an expense still without a category.
                testTransaction("COMPRA LOJA FICTICIA", -3_000, day(16), merchant = "LOJA FICTICIA"),
                testTransaction("TRF IPS/R2-SICRANO", 1_500, day(17), merchant = "SICRANO", counterparty = "SICRANO")
                    .copy(kind = TransactionKind.TRANSFER_IN),
            ),
        )
        val voucher = ids[0]
        refunds.link(ids[3], ids[2])

        val analysis = repo.analysis(november).first { it.refunds.receivedCents == 1_500L }
        assertEquals(2, analysis.refunds.toLinkCount)

        val listed = transactions.observe(toLinkFilter(november)).first().map { it.transaction.id }
        assertEquals(setOf(nov10Credit, voucher), listed.toSet())
    }

    @Test
    fun dismissingATipTakesItOut() = runTest {
        budgets.set(groceries, 10_000)
        repo.analysis(november).test {
            val withTip = awaitAnalysis { a -> a.tips.any { it is Tip.BudgetWarning } }
            val tip = withTip.tips.filterIsInstance<Tip.BudgetWarning>().single()
            assertEquals(BudgetLevel.OVER_100, tip.level)
            assertEquals(listOf(BudgetProgress(groceries, 14_000, 10_000)), withTip.budgets)

            tips.dismiss(tip.key)

            val without = awaitAnalysis { a -> a.tips.none { it is Tip.BudgetWarning } }
            assertTrue(without.tips.none { it.key == tip.key })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun tipsOnlyForTheLatestMonth() = runTest {
        budgets.set(groceries, 5_000)
        assertTrue(repo.analysis(november).first().tips.isNotEmpty())
        assertTrue(repo.analysis(october).first().tips.isEmpty())
    }

    @Test
    fun bettingIsNullWithoutBettingMovements() = runTest {
        val nov = repo.analysis(november).first()
        assertEquals(BettingBalance(depositedCents = 1_000, withdrawnCents = 0), nov.betting)
        assertEquals(BettingBalance(depositedCents = 1_000, withdrawnCents = 0), nov.bettingAllTime)
        val oct = repo.analysis(october).first()
        assertNull(oct.betting)
        assertNotNull(oct.bettingAllTime)
    }

    @Test
    fun recurringKeepsIgnoredOnesWithTheirState() = runTest {
        val detected = repo.analysis(november).first().recurring
        val streaming = detected.single { it.first.key == "M:STREAMING" }
        assertEquals(RecurringState.CANDIDATE, streaming.second)

        recurring.setState("M:STREAMING", RecurringState.IGNORED)

        // The shared analysis may still replay the value from before the change first.
        repo.analysis(november).test {
            awaitAnalysis { a -> a.recurring.single { it.first.key == "M:STREAMING" }.second == RecurringState.IGNORED }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun historyBalancesAndMerchants() = runTest {
        val nov = repo.analysis(november).first()
        assertEquals(6, nov.history.size)
        assertEquals(november, nov.history.last().month)
        assertEquals(LocalDate.of(2026, 10, 2), nov.balances.getValue(Account.CHECKING).first().first)
        assertEquals(LocalDate.of(2026, 11, 12), nov.balances.getValue(Account.CHECKING).last().first)
        assertEquals("M:MERCADO", nov.merchants.first().key)
        assertEquals(14_000, nov.merchants.first().totalCents)
        assertEquals(16_299, nov.dailySpend.values.sum())
    }

    @Test
    fun latestMonthFollowsTheMovements() = runTest {
        assertEquals(november, repo.observeLatestMonth().first())
        db.openHelper.writableDatabase.execSQL("DELETE FROM transactions")
        assertNull(repo.observeLatestMonth().first())
        assertNull(repo.analysis(november).first().lastDay)
    }

    /** [transactions] (numbered from 1) with the seeded categories, nothing else stored. */
    private suspend fun inputsOf(
        vararg transactions: TransactionEntity,
        people: List<PersonEntity> = emptyList(),
        budgets: Map<Long, Long> = emptyMap(),
    ) = AnalysisInputs(
        transactions = transactions.mapIndexed { i, t -> t.copy(id = i + 1L) },
        categories = CategoryRepository(db).observeAll(includeArchived = true).first(),
        budgets = budgets,
        links = emptyMap(),
        recurringStates = emptyMap(),
        dismissed = emptySet(),
        thresholds = TipThresholds(),
        people = people,
    )

    private val mae = PersonEntity(id = 7, name = "Mãe")
    private val ines = PersonEntity(id = 8, name = "INÊS EXEMPLO")

    /**
     * November: groceries of 50 € (30 € of it the Mãe's), of 40 € (all the Mãe's) and of 10 €;
     * the Mãe pays 45 €.
     */
    private fun sharedNovember(): Array<TransactionEntity> {
        fun day(d: Int) = LocalDate.of(2026, 11, d)
        return arrayOf(
            testTransaction("COMPRA MERCADO", -5_000, day(3), merchant = "MERCADO", categoryId = groceries)
                .copy(personId = mae.id, personShareCents = 3_000),
            testTransaction("COMPRA MERCADO", -4_000, day(4), merchant = "MERCADO", categoryId = groceries)
                .copy(personId = mae.id),
            testTransaction("COMPRA MERCADO", -1_000, day(5), merchant = "MERCADO", categoryId = groceries),
            testTransaction("TRF IPS/R1-MAE", 4_500, day(6), merchant = "MAE", counterparty = "MAE")
                .copy(kind = TransactionKind.TRANSFER_IN, personId = mae.id),
        )
    }

    @Test
    fun summaryCountsOnlyOwnShare() = runTest {
        val a = computeAnalysis(november, inputsOf(*sharedNovember(), people = listOf(mae), budgets = mapOf(groceries to 10_000)))
        // 20 € of the first purchase and the 10 € one; the Mãe's payment is nobody's income.
        assertEquals(3_000, a.summary.outCents)
        assertEquals(0, a.summary.inCents)
        assertEquals(3_000, a.summary.expenses.single { it.categoryId == groceries }.totalCents)
        assertEquals(listOf(BudgetProgress(groceries, 3_000, 10_000)), a.budgets)
        assertEquals(3_000, a.dailyCumulative.last())
        assertEquals(3_000, a.dailySpend.values.sum())
        assertEquals(3_000, a.merchants.single().totalCents)
        assertEquals(2, a.merchants.single().visits)
        // The purchase that is all the Mãe's is in none of them.
        assertNull(a.dailySpend[LocalDate.of(2026, 11, 4)])
        assertEquals(RefundsSummary(receivedCents = 0, toLinkCount = 0), a.refunds)
    }

    @Test
    fun aMonthStartingWithSomeoneElsesPurchasesIsStillComparable() = runTest {
        val inputs = inputsOf(
            // October starts with a purchase wholly the Mãe's; the user's own only on the 25th.
            testTransaction("COMPRA MERCADO", -2_000, LocalDate.of(2026, 10, 1), merchant = "MERCADO", categoryId = groceries)
                .copy(personId = mae.id),
            testTransaction("COMPRA MERCADO", -1_000, LocalDate.of(2026, 10, 25), merchant = "MERCADO", categoryId = groceries),
            testTransaction("COMPRA MERCADO", -500, LocalDate.of(2026, 11, 3), merchant = "MERCADO", categoryId = groceries),
            // December so far: only a purchase wholly the Mãe's. It has data all the same.
            testTransaction("COMPRA MERCADO", -700, LocalDate.of(2026, 12, 2), merchant = "MERCADO", categoryId = groceries)
                .copy(personId = mae.id),
            people = listOf(mae),
        )
        val nov = computeAnalysis(november, inputs)
        assertTrue(nov.previousComparable)
        assertEquals(mapOf(groceries to 1_000L), nov.averages)
        assertNotNull(nov.previousDailyCumulative)
        assertEquals(500, nov.summary.outCents)

        val dec = computeAnalysis(YearMonth.of(2026, 12), inputs)
        assertEquals(LocalDate.of(2026, 12, 2), dec.lastDay)
        assertEquals(0, dec.summary.outCents)
    }

    @Test
    fun aCardOnlyImportDoesNotCompleteTheCheckingMonth() = runTest {
        fun card(description: String, amount: Long, date: LocalDate) =
            testTransaction(description, amount, date, merchant = "RESTAURANTE FICTICIO").copy(account = Account.MEAL_CARD)
        val inputs = inputsOf(
            testTransaction("COMPRA MERCADO", -1_000, LocalDate.of(2026, 10, 1), merchant = "MERCADO", categoryId = groceries),
            testTransaction("COMPRA MERCADO", -1_000, LocalDate.of(2026, 10, 31), merchant = "MERCADO", categoryId = groceries),
            // Checking stops on 15 November.
            testTransaction("COMPRA MERCADO", -500, LocalDate.of(2026, 11, 3), merchant = "MERCADO", categoryId = groceries),
            testTransaction("COMPRA MERCADO", -500, LocalDate.of(2026, 11, 15), merchant = "MERCADO", categoryId = groceries),
            // The card was imported on 2 December.
            card("RESTAURANTE A", -800, LocalDate.of(2026, 11, 29)),
            card("RESTAURANTE B", -800, LocalDate.of(2026, 12, 2)),
        )
        val nov = computeAnalysis(november, inputs)
        // November still waits for the checking account's import.
        assertTrue(nov.recap.needsImport)
        assertEquals(15, nov.pace!!.day)
        // The card's movements are still November's data.
        assertEquals(LocalDate.of(2026, 11, 29), nov.lastDay)

        val dec = computeAnalysis(YearMonth.of(2026, 12), inputs)
        // December has data (Início shows it), but no pace or tips of its own yet.
        assertEquals(LocalDate.of(2026, 12, 2), dec.lastDay)
        assertNull(dec.pace)
        assertTrue(dec.tips.isEmpty())
    }

    @Test
    fun peopleHaveTheirBalancesOverTheWholeHistory() = runTest {
        val a = computeAnalysis(november, inputsOf(*sharedNovember(), people = listOf(ines, mae)))
        assertEquals(listOf(PersonBalance(mae.id, 7_000, 4_500), PersonBalance(ines.id, 0, 0)), a.people)
        // Any month: the balances are of the whole history.
        assertEquals(a.people, computeAnalysis(october, inputsOf(*sharedNovember(), people = listOf(ines, mae))).people)
    }

    @Test
    fun balancesPerAccountNeverMixed() = runTest {
        fun day(d: Int) = LocalDate.of(2026, 11, d)
        val checking = arrayOf(
            testTransaction("COMPRA A", -1_000, day(2)).copy(balanceAfterCents = 99_000),
            testTransaction("COMPRA B", -1_000, day(10)).copy(balanceAfterCents = 98_000),
        )
        val card = arrayOf(
            testTransaction("CARREGAMENTO", 10_000, day(1)).copy(
                account = Account.MEAL_CARD,
                kind = TransactionKind.MEAL_CARD_LOAD,
                balanceAfterCents = 10_000,
            ),
            // All the Mãe's: out of the analysis, but still in the card's balance.
            testTransaction("RESTAURANTE", -700, day(5)).copy(account = Account.MEAL_CARD, balanceAfterCents = 9_300, personId = mae.id),
        )
        val a = computeAnalysis(november, inputsOf(*checking, *card, people = listOf(mae)))
        val checkingBalances = a.balances.getValue(Account.CHECKING)
        assertEquals(day(2) to 99_000L, checkingBalances.first())
        assertEquals(day(10) to 98_000L, checkingBalances.last())
        assertTrue(checkingBalances.all { it.second == 99_000L || it.second == 98_000L })
        val cardBalances = a.balances.getValue(Account.MEAL_CARD)
        assertEquals(day(1) to 10_000L, cardBalances.first())
        assertEquals(day(5) to 9_300L, cardBalances.last())
        assertTrue(cardBalances.all { it.second == 10_000L || it.second == 9_300L })
        assertTrue(a.cardBalanceValid)

        // A purchase before any load: the card's statement does not go back to its start.
        val early = testTransaction("COMPRA C", -500, LocalDate.of(2026, 10, 30)).copy(account = Account.MEAL_CARD)
        assertFalse(computeAnalysis(november, inputsOf(early, *checking, *card)).cardBalanceValid)
        // Without card movements there is nothing wrong with the card.
        val checkingOnly = computeAnalysis(november, inputsOf(*checking))
        assertTrue(checkingOnly.cardBalanceValid)
        assertEquals(setOf(Account.CHECKING), checkingOnly.balances.keys)
    }

    @Test
    fun toLinkSkipsPersonCreditsAndLoads() = runTest {
        fun day(d: Int) = LocalDate.of(2026, 11, d)
        val maeId = db.personDao().insert(PersonEntity(name = "Mãe"))
        val ids = db.transactionDao().insertAll(
            listOf(
                testTransaction("MB CREDIT VOUCHER 1234567/00", 6_490, day(15), merchant = "MB CREDIT VOUCHER")
                    .copy(kind = TransactionKind.OTHER),
                testTransaction("TRF IPS/R3-MAE", 2_500, day(16), merchant = "MAE", counterparty = "MAE")
                    .copy(kind = TransactionKind.TRANSFER_IN, personId = maeId),
                testTransaction("CARREGAMENTO", 15_000, day(17), merchant = "CARREGAMENTO")
                    .copy(kind = TransactionKind.MEAL_CARD_LOAD, account = Account.MEAL_CARD),
            ),
        )
        val voucher = ids[0]

        val analysis = repo.analysis(november).first { a -> a.people.isNotEmpty() }
        assertEquals(2, analysis.refunds.toLinkCount)

        val listed = transactions.observe(toLinkFilter(november)).first().map { it.transaction.id }
        assertEquals(setOf(nov10Credit, voucher), listed.toSet())
    }

    @Test
    fun monthsShareOneReadingOfTheInputs() = runBlocking {
        val starts = AtomicInteger()
        val source = flow {
            starts.incrementAndGet()
            emit(AnalysisInputs(emptyList(), emptyList(), emptyMap(), emptyMap(), emptyMap(), emptySet(), TipThresholds()))
            awaitCancellation()
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val shared = AnalysisRepository(source, emptyFlow(), scope, Dispatchers.Default)
        try {
            // Início's window and Análise: two months, one of them twice, all at the same time.
            val firsts = listOf(october, november, november).map { CompletableDeferred<MonthAnalysis>() }
            val collectors = listOf(october, november, november).mapIndexed { i, m ->
                scope.launch { shared.observe(m).collect { firsts[i].complete(it.getOrThrow()) } }
            }
            val results = firsts.awaitAll()
            assertEquals(listOf(october, november, november), results.map { it.month })
            assertEquals(1, starts.get())
            // The same month is computed once for both of its collectors.
            assertSame(results[1], results[2])
            collectors.forEach { it.cancelAndJoin() }
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun aFailedReadIsReportedAndTriedAgain() = runBlocking {
        val attempts = AtomicInteger()
        val errors = CopyOnWriteArrayList<Throwable>()
        val source = flow {
            if (attempts.incrementAndGet() == 1) throw IllegalStateException("database is busy")
            emit(AnalysisInputs(emptyList(), emptyList(), emptyMap(), emptyMap(), emptyMap(), emptySet(), TipThresholds()))
            awaitCancellation()
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val shared = AnalysisRepository(
            source, emptyFlow(), scope, Dispatchers.Default,
            onError = { errors += it },
            retryDelayMillis = { 10 },
        )
        try {
            shared.observe(november).test {
                val failure = awaitItem()
                assertTrue(failure.isFailure)
                assertEquals("database is busy", failure.exceptionOrNull()?.message)
                val success = awaitItem()
                assertEquals(november, success.getOrThrow().month)
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(2, attempts.get())
            assertEquals(1, errors.size)
            // The scope survived: the sharing coroutine did not die with the error.
            assertTrue(scope.isActive)
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun retriesBackOffUpTo30Seconds() {
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L), (0L..6L).map(::retryBackoff))
    }
}
