package pt.walintel.data

import android.app.Application
import app.cash.turbine.test
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.rules.PRIORITY_LEARNED
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.data.db.TransactionWithCategory
import pt.walintel.data.db.WalIntelDatabase
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RepositoriesTest {
    private lateinit var db: WalIntelDatabase
    private lateinit var transactions: TransactionRepository
    private lateinit var categories: CategoryRepository
    private lateinit var rules: RuleRepository

    @Before
    fun setUp() {
        db = TestDatabase.create()
        transactions = TransactionRepository(db)
        categories = CategoryRepository(db)
        rules = RuleRepository(db, TestClock)
    }

    @After
    fun tearDown() = db.close()

    private fun descriptions(list: List<TransactionWithCategory>) = list.map { it.transaction.description }

    @Test
    fun duplicateKeyIsIgnored() = runTest {
        val ids = db.transactionDao().insertAll(
            listOf(testTransaction(key = "same"), testTransaction(key = "same", amountCents = -5)),
        )
        assertEquals(-1L, ids[1])
        assertEquals(1, transactions.observe(TransactionFilter()).first().size)
    }

    @Test
    fun textFilterIsNormalizedAndMatchesPartially() = runTest {
        db.transactionDao().insertAll(
            listOf(
                testTransaction(description = "COMPRA 1111 PINGO DOCE M", merchant = "PINGO DOCE M"),
                testTransaction(description = "COMPRA 2222 OUTRA LOJA", merchant = "OUTRA LOJA"),
            ),
        )
        val found = transactions.observe(TransactionFilter(text = "pingo")).first()
        assertEquals(listOf("COMPRA 1111 PINGO DOCE M"), descriptions(found))
        assertEquals(1, transactions.observe(TransactionFilter(text = "  Pingo   dóce ")).first().size)
    }

    @Test
    fun likeWildcardsInUserTextAreLiteral() = runTest {
        db.transactionDao().insertAll(
            listOf(
                testTransaction(description = "COMPRA 100% LOJA"),
                testTransaction(description = "COMPRA 1000 LOJA"),
                testTransaction(description = "TRF A_B"),
                testTransaction(description = "TRF AXB"),
                testTransaction(description = "TRF C\\D"),
            ),
        )
        assertEquals(1, transactions.observe(TransactionFilter(text = "100%")).first().size)
        assertEquals(1, transactions.observe(TransactionFilter(text = "a_b")).first().size)
        assertEquals(1, transactions.observe(TransactionFilter(text = "c\\d")).first().size)
    }

    @Test
    fun searchIncludesCounterpartyAndNote() = runTest {
        val id = db.transactionDao().insertAll(
            listOf(testTransaction(description = "TRF P/ ALGUEM", counterparty = "Fulano de Tal")),
        ).single()
        assertEquals(1, transactions.observe(TransactionFilter(text = "fulano")).first().size)
        assertEquals(0, transactions.observe(TransactionFilter(text = "jantar")).first().size)
        transactions.setNote(id, "Jantar de anos")
        assertEquals(1, transactions.observe(TransactionFilter(text = "jantar")).first().size)
        assertEquals("Jantar de anos", db.transactionDao().get(id)?.note)
        transactions.setNote(id, null)
        assertEquals(0, transactions.observe(TransactionFilter(text = "jantar")).first().size)
    }

    @Test
    fun uncategorizedOnlyReturnsOnlyThoseWithoutCategory() = runTest {
        val cat = categories.create("Mercearia", "shopping_cart", 1, CategoryType.EXPENSE)
        db.transactionDao().insertAll(
            listOf(
                testTransaction(description = "A", categoryId = cat),
                testTransaction(description = "B"),
            ),
        )
        val found = transactions.observe(TransactionFilter(uncategorizedOnly = true)).first()
        assertEquals(listOf("B"), descriptions(found))
        assertNull(found.single().category)
        val byCat = transactions.observe(TransactionFilter(categoryId = cat)).first()
        assertEquals("Mercearia", byCat.single().category?.name)
        val uncategorizedId = found.single().transaction.id
        transactions.observeUncategorizedCount().test {
            assertEquals(1, awaitItem())
            transactions.setCategory(uncategorizedId, cat, manual = true)
            assertEquals(0, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertTrue(db.transactionDao().get(uncategorizedId)!!.categoryManual)
    }

    @Test
    fun clearingCategoryAlwaysClearsManual() = runTest {
        val cat = categories.create("Cat", "x", 0, CategoryType.EXPENSE)
        val id = db.transactionDao().insertAll(
            listOf(testTransaction(categoryId = cat, categoryManual = true)),
        ).single()
        transactions.setCategory(id, null, manual = true)
        val t = db.transactionDao().get(id)!!
        assertNull(t.categoryId)
        assertFalse(t.categoryManual)
    }

    @Test
    fun monthAndDirectionFiltersAndOrdering() = runTest {
        db.transactionDao().insertAll(
            listOf(
                testTransaction(description = "OUT1", bookingDate = LocalDate.of(2026, 11, 1)),
                testTransaction(
                    description = "IN1",
                    amountCents = 2_000,
                    bookingDate = LocalDate.of(2026, 11, 30),
                ),
                testTransaction(description = "OCT", bookingDate = LocalDate.of(2026, 10, 31)),
                testTransaction(description = "SEP", bookingDate = LocalDate.of(2026, 9, 2)),
            ),
        )
        val nov = YearMonth.of(2026, 11)
        assertEquals(listOf("IN1", "OUT1"), descriptions(transactions.observe(TransactionFilter(month = nov)).first()))
        assertEquals(listOf("IN1", "OUT1"), descriptions(transactions.observeMonth(nov).first()))
        assertEquals(
            listOf("OUT1", "OCT", "SEP"),
            descriptions(transactions.observe(TransactionFilter(direction = Direction.OUT)).first()),
        )
        assertEquals(
            listOf("IN1"),
            descriptions(transactions.observe(TransactionFilter(direction = Direction.IN)).first()),
        )
        assertEquals(
            listOf(YearMonth.of(2026, 9), YearMonth.of(2026, 10), nov),
            transactions.observeMonthsWithData().first(),
        )
    }

    @Test
    fun latestUsesOrderInDay() = runTest {
        db.transactionDao().insertAll(
            listOf(
                testTransaction(description = "FIRST", orderInDay = 0),
                testTransaction(description = "SECOND", orderInDay = 1),
                testTransaction(description = "OLDER", bookingDate = LocalDate.of(2026, 1, 1), orderInDay = 5),
            ),
        )
        assertEquals("SECOND", transactions.observeLatest().first()?.description)
        assertEquals(
            listOf("SECOND", "FIRST", "OLDER"),
            descriptions(transactions.observe(TransactionFilter()).first()),
        )
    }

    @Test
    fun latestIsNullWhenEmpty() = runTest {
        assertNull(transactions.observeLatest().first())
        assertEquals(emptyList(), transactions.observeMonthsWithData().first())
    }

    @Test
    fun deletingCategoryClearsTransactionsAndRules() = runTest {
        val cat = categories.create("Apagar", "delete", 2, CategoryType.EXPENSE)
        val other = categories.create("Fica", "check", 3, CategoryType.EXPENSE)
        val (a, b) = db.transactionDao().insertAll(
            listOf(
                testTransaction(description = "A", categoryId = cat, categoryManual = true),
                testTransaction(description = "B", categoryId = other, categoryManual = true),
            ),
        )
        rules.create("LOJA", RuleField.MERCHANT, null, cat, PRIORITY_LEARNED, RuleOrigin.LEARNED)
        rules.create("OUTRA", RuleField.MERCHANT, null, other, PRIORITY_LEARNED, RuleOrigin.MANUAL)
        assertEquals(CategoryUsage(transactions = 1, rules = 1), categories.usage(cat))

        categories.delete(cat)

        val ta = db.transactionDao().get(a)!!
        assertNull(ta.categoryId)
        assertFalse(ta.categoryManual)
        val tb = db.transactionDao().get(b)!!
        assertEquals(other, tb.categoryId)
        assertTrue(tb.categoryManual)
        assertEquals(listOf("OUTRA"), rules.specs().map { it.text })
        assertEquals(listOf("Fica"), categories.observeAll().first().map { it.name })
        assertEquals(CategoryUsage(0, 0), categories.usage(cat))
    }

    @Test
    fun categoriesCreateArchiveAndReorder() = runTest {
        val a = categories.create("A", "a", 0, CategoryType.EXPENSE)
        val b = categories.create("B", "b", 1, CategoryType.INCOME, isBetting = true)
        val c = categories.create("C", "c", 2, CategoryType.NEUTRAL)
        assertEquals(listOf("A", "B", "C"), categories.observeAll().first().map { it.name })

        categories.reorder(listOf(c, a, b))
        assertEquals(listOf("C", "A", "B"), categories.observeAll().first().map { it.name })

        val bEntity = categories.observeAll().first().first { it.id == b }
        assertTrue(bEntity.isBetting)
        categories.update(bEntity.copy(name = "B2", archived = true))
        assertEquals(listOf("C", "A"), categories.observeAll().first().map { it.name })
        assertEquals(
            listOf("C", "A", "B2"),
            categories.observeAll(includeArchived = true).first().map { it.name },
        )
    }

    @Test
    fun rulesObserveUpdateDeleteAndSpecs() = runTest {
        val cat = categories.create("Cat", "x", 0, CategoryType.EXPENSE)
        val id = rules.create("pingo doce", RuleField.MERCHANT, null, cat, 100, RuleOrigin.MANUAL)
        val all = rules.observeAll().first()
        assertEquals("PINGO DOCE", all.single().rule.text)
        assertEquals("Cat", all.single().category.name)

        rules.update(all.single().rule.copy(priority = PRIORITY_LEARNED))
        val spec = rules.specs().single()
        assertEquals(id, spec.id)
        assertEquals(PRIORITY_LEARNED, spec.priority)
        assertEquals(cat, spec.categoryId)

        rules.delete(id)
        assertEquals(emptyList(), rules.specs())
    }

    @Test
    fun setAutomaticCategoryNeverTouchesManualRows() = runTest {
        val a = categories.create("A", "category", 0, CategoryType.EXPENSE)
        val b = categories.create("B", "category", 1, CategoryType.EXPENSE)
        val dao = db.transactionDao()
        val (manual, auto) = dao.insertAll(
            listOf(
                testTransaction(key = "m", categoryId = a, categoryManual = true),
                testTransaction(key = "n", categoryId = a, categoryManual = false),
            ),
        )

        dao.setAutomaticCategory(manual, b)
        dao.setAutomaticCategory(auto, b)

        assertEquals(a, dao.get(manual)!!.categoryId)
        assertTrue(dao.get(manual)!!.categoryManual)
        assertEquals(b, dao.get(auto)!!.categoryId)
        assertFalse(dao.get(auto)!!.categoryManual)
    }
}
