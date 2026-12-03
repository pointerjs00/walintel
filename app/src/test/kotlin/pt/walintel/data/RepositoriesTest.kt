package pt.walintel.data

import android.app.Application
import android.database.sqlite.SQLiteConstraintException
import app.cash.turbine.test
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.categorizing.RuleLearner
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.rules.PRIORITY_LEARNED
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.statement.Account
import pt.walintel.data.db.PersonEntity
import pt.walintel.data.db.PersonRuleEntity
import pt.walintel.data.db.TransactionWithCategory
import pt.walintel.data.db.WalIntelDatabase
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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

    /** CHECK (no person), CARD (no person), MAE1 (Mãe), INES (Inês Exemplo). */
    private suspend fun insertAccountsAndPeople(): Pair<Long, Long> {
        val mae = db.personDao().insert(PersonEntity(name = "Mãe"))
        val ines = db.personDao().insert(PersonEntity(name = "INÊS EXEMPLO"))
        db.transactionDao().insertAll(
            listOf(
                testTransaction(description = "CHECK", orderInDay = 0),
                testTransaction(description = "CARD", orderInDay = 1).copy(account = Account.MEAL_CARD),
                testTransaction(description = "MAE1", orderInDay = 2).copy(personId = mae, personShareCents = 400),
                testTransaction(description = "INES", orderInDay = 3, amountCents = 500).copy(personId = ines),
            ),
        )
        return mae to ines
    }

    @Test
    fun accountFilter() = runTest {
        insertAccountsAndPeople()
        assertEquals(listOf("CARD"), descriptions(transactions.observe(TransactionFilter(account = Account.MEAL_CARD)).first()))
        assertEquals(
            listOf("INES", "MAE1", "CHECK"),
            descriptions(transactions.observe(TransactionFilter(account = Account.CHECKING)).first()),
        )
        assertEquals(4, transactions.observe(TransactionFilter()).first().size)
    }

    @Test
    fun personFilter() = runTest {
        val (mae, ines) = insertAccountsAndPeople()
        assertEquals(listOf("MAE1"), descriptions(transactions.observe(TransactionFilter(personId = mae)).first()))
        assertEquals(listOf("INES"), descriptions(transactions.observe(TransactionFilter(personId = ines)).first()))
    }

    @Test
    fun noPersonFilter() = runTest {
        insertAccountsAndPeople()
        assertEquals(
            listOf("CARD", "CHECK"),
            descriptions(transactions.observe(TransactionFilter(noPerson = true)).first()),
        )
    }

    @Test
    fun deletingAPersonClearsTheirMovementsAndRules() = runTest {
        val (mae, _) = insertAccountsAndPeople()
        db.personRuleDao().upsert(PersonRuleEntity("C:FULANO DE TAL", mae))
        db.personDao().delete(mae)
        assertTrue(transactions.observe(TransactionFilter()).first().none { it.transaction.personId == mae })
        assertTrue(db.personRuleDao().getAll().isEmpty())
    }

    @Test
    fun personNamesAreUniqueIgnoringCase() = runTest {
        // NOCASE folds ASCII letters only (not «ã»/«Ã»): see the report of Task 3.
        db.personDao().insert(PersonEntity(name = "Ines Exemplo"))
        assertFailsWith<SQLiteConstraintException> { db.personDao().insert(PersonEntity(name = "INES EXEMPLO")) }
    }

    private fun people() = PersonRepository(db, RuleLearner(db, rules))

    @Test
    fun peopleCreateObserveAndDeleteOnlyWithoutMovements() = runTest {
        val people = people()
        val mae = people.create("  Mãe ")
        val ines = people.create("INÊS EXEMPLO")
        assertEquals(listOf("INÊS EXEMPLO", "Mãe"), people.observeAll().first().map { it.name })
        // The same name again is the same person.
        assertEquals(mae, people.create("Mãe"))
        assertFailsWith<IllegalArgumentException> { people.create("  ") }

        val (tx) = db.transactionDao().insertAll(listOf(testTransaction(description = "COMPRA")))
        people.assign(listOf(tx), mae)
        assertFalse(people.delete(mae))
        assertTrue(people.delete(ines))
        assertEquals(listOf("Mãe"), people.observeAll().first().map { it.name })

        people.assign(listOf(tx), null)
        assertTrue(people.delete(mae))
        assertEquals(emptyList(), people.observeAll().first())
    }

    @Test
    fun assignSetsTheWholeAmountAndSetShareChangesIt() = runTest {
        val people = people()
        val mae = people.create("Mãe")
        val (a, b) = db.transactionDao().insertAll(
            listOf(testTransaction(description = "A", amountCents = -5_000), testTransaction(description = "B")),
        )
        people.assign(listOf(a, b), mae)
        people.setShare(a, 3_000)
        people.assign(listOf(a, b), mae)
        val tx = db.transactionDao().get(a)!!
        assertEquals(mae, tx.personId)
        // Assigning always starts from the whole amount.
        assertNull(tx.personShareCents)

        people.setShare(a, 3_000)
        assertEquals(3_000, db.transactionDao().get(a)!!.personShareCents)
        assertNull(db.transactionDao().get(b)!!.personShareCents)
        people.setShare(a, null)
        assertNull(db.transactionDao().get(a)!!.personShareCents)

        people.assign(listOf(a), null)
        assertNull(db.transactionDao().get(a)!!.personId)
        assertEquals(mae, db.transactionDao().get(b)!!.personId)
    }

    @Test
    fun addRuleRemembersTheCounterparty() = runTest {
        val people = people()
        val mae = people.create("Mãe")
        val ines = people.create("INÊS EXEMPLO")
        people.addRule("C:FULANO DE TAL", mae)
        people.addRule("C:FULANO DE TAL", ines)
        assertEquals(listOf(PersonRuleEntity("C:FULANO DE TAL", ines)), db.personRuleDao().getAll())
    }

    @Test
    fun assignUnlinksRefund() = runTest {
        val learner = RuleLearner(db, rules)
        val refunds = RefundRepository(db, learner)
        val people = PersonRepository(db, learner)
        val groceries = categories.create("Supermercado", "cart", 0, CategoryType.EXPENSE)
        val (expense, credit) = db.transactionDao().insertAll(
            listOf(
                testTransaction(description = "COMPRA", amountCents = -3_000, categoryId = groceries, categoryManual = true),
                testTransaction(description = "TRF IPS/R2-INES EXEMPLO", amountCents = 1_500, counterparty = "INES EXEMPLO"),
            ),
        )
        refunds.link(credit, expense)
        assertEquals(mapOf(credit to expense), refunds.observeAll().first())
        assertEquals(groceries, db.transactionDao().get(credit)!!.categoryId)

        val ines = people.create("INÊS EXEMPLO")
        people.assign(listOf(credit), ines)

        assertEquals(emptyMap(), refunds.observeAll().first())
        val paid = db.transactionDao().get(credit)!!
        assertEquals(ines, paid.personId)
        // Handed back to the rules, as unlinking does.
        assertNull(paid.categoryId)
        assertFalse(paid.categoryManual)
    }

    @Test
    fun aPaymentFromSomeoneCannotBeLinkedAsARefund() = runTest {
        val learner = RuleLearner(db, rules)
        val refunds = RefundRepository(db, learner)
        val people = PersonRepository(db, learner)
        val (expense, credit) = db.transactionDao().insertAll(
            listOf(
                testTransaction(description = "COMPRA", amountCents = -3_000),
                testTransaction(description = "TRF IPS/R2-MAE", amountCents = 1_500, counterparty = "MAE"),
            ),
        )
        people.assign(listOf(credit), people.create("Mãe"))
        assertFailsWith<IllegalArgumentException> { refunds.link(credit, expense) }
        assertEquals(emptyMap(), refunds.observeAll().first())
    }

    @Test
    fun aPurchaseOfSomeoneCannotGetARefund() = runTest {
        val learner = RuleLearner(db, rules)
        val refunds = RefundRepository(db, learner)
        val people = PersonRepository(db, learner)
        val (expense, credit) = db.transactionDao().insertAll(
            listOf(
                testTransaction(description = "COMPRA", amountCents = -3_000),
                testTransaction(description = "TRF IPS/R2-SICRANO", amountCents = 1_000, counterparty = "SICRANO"),
            ),
        )
        people.assign(listOf(expense), people.create("Tia"))
        // Only part of it is theirs: still not a purchase a refund may lower.
        people.setShare(expense, 1_000)
        assertFailsWith<IllegalArgumentException> { refunds.link(credit, expense) }
        assertEquals(emptyMap(), refunds.observeAll().first())
    }

    @Test
    fun setShareOnlyOnAPurchaseOfSomeoneWithoutRefunds() = runTest {
        val learner = RuleLearner(db, rules)
        val refunds = RefundRepository(db, learner)
        val people = PersonRepository(db, learner)
        val (nobodys, payment, refunded, credit) = db.transactionDao().insertAll(
            listOf(
                testTransaction(description = "COMPRA A", amountCents = -3_000),
                testTransaction(description = "TRF IPS/R2-TIA", amountCents = 1_500, counterparty = "TIA"),
                testTransaction(description = "COMPRA B", amountCents = -4_000),
                testTransaction(description = "TRF IPS/R2-SICRANO", amountCents = 1_000, counterparty = "SICRANO"),
            ),
        )
        val tia = people.create("Tia")
        people.assign(listOf(payment), tia)
        // A purchase of nobody, and a payment, have no share.
        assertFailsWith<IllegalArgumentException> { people.setShare(nobodys, 1_000) }
        assertFailsWith<IllegalArgumentException> { people.setShare(payment, 1_000) }
        assertNull(db.transactionDao().get(nobodys)!!.personShareCents)
        assertNull(db.transactionDao().get(payment)!!.personShareCents)

        // A purchase of someone that still has a refund linked (stored before links were refused):
        // changing the share would count the refund twice.
        refunds.link(credit, refunded)
        db.transactionDao().setPerson(listOf(refunded), tia)
        assertFailsWith<IllegalArgumentException> { people.setShare(refunded, 1_000) }
        assertNull(db.transactionDao().get(refunded)!!.personShareCents)
    }

    @Test
    fun movementsOfSomeoneAreNeverUncategorized() = runTest {
        val people = people()
        val (purchase, payment, _) = db.transactionDao().insertAll(
            listOf(
                testTransaction(description = "COMPRA A", amountCents = -3_000),
                testTransaction(description = "TRF IPS/R2-TIA", amountCents = 1_500, counterparty = "TIA"),
                testTransaction(description = "COMPRA B", amountCents = -2_000),
            ),
        )
        people.assign(listOf(purchase, payment), people.create("Tia"))
        assertEquals(listOf("COMPRA B"), descriptions(transactions.observe(TransactionFilter(uncategorizedOnly = true)).first()))
        assertEquals(1, transactions.observeUncategorizedCount().first())
    }

    @Test
    fun assigningAnExpenseUnlinksItsRefunds() = runTest {
        val learner = RuleLearner(db, rules)
        val refunds = RefundRepository(db, learner)
        val people = PersonRepository(db, learner)
        val groceries = categories.create("Supermercado", "cart", 0, CategoryType.EXPENSE)
        val (expense, credit, other) = db.transactionDao().insertAll(
            listOf(
                testTransaction(description = "COMPRA", amountCents = -3_000, categoryId = groceries, categoryManual = true),
                testTransaction(description = "TRF IPS/R2-SICRANO", amountCents = 1_000, counterparty = "SICRANO"),
                testTransaction(description = "OUTRA COMPRA", amountCents = -2_000, categoryId = groceries, categoryManual = true),
            ),
        )
        refunds.link(credit, expense)

        people.assign(listOf(expense, other), people.create("Mãe"))

        assertEquals(emptyMap(), refunds.observeAll().first())
        val unlinked = db.transactionDao().get(credit)!!
        assertNull(unlinked.categoryId)
        assertFalse(unlinked.categoryManual)
        assertNull(unlinked.personId)
        // The expense keeps its category.
        assertEquals(groceries, db.transactionDao().get(expense)!!.categoryId)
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
