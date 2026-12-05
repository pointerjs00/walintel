package pt.walintel.data

import android.app.Application
import android.content.Context
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.core.analysis.RecurringState
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.statement.Account
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.db.WalIntelDatabase
import java.io.File
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The installed 0.1.x app has real data in version 1: the update must keep every category, rule,
 * import and movement (manual flags included) and only add the new, empty tables.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val file: File = context.getDatabasePath(DB)

    // The file-and-driver helper: the name-based one rejects the Windows path it builds itself
    // ("configured to open a database named … but C:\…\migration-test.db was requested").
    @get:Rule
    val helper = MigrationTestHelper(
        instrumentation = InstrumentationRegistry.getInstrumentation(),
        file = file,
        driver = AndroidSQLiteDriver(),
        databaseClass = WalIntelDatabase::class,
    )
    private var room: WalIntelDatabase? = null

    @After
    fun tearDown() {
        room?.close()
        context.deleteDatabase(DB)
    }

    @Test
    fun version1DataSurvivesTheMigrationTo2AndTheNewTablesStartEmpty() = runTest {
        val day = LocalDate.of(2026, 10, 15).toEpochDay()
        helper.createDatabase(1).apply {
            execSQL(
                "INSERT INTO categories (id, name, icon, colorIndex, type, sortOrder, isBetting, archived) " +
                    "VALUES (1, 'Supermercado', 'cart', 2, 'EXPENSE', 0, 0, 0), " +
                    "(2, 'Apostas', 'casino', 5, 'EXPENSE', 1, 1, 1)",
            )
            execSQL(
                "INSERT INTO rules (id, text, field, kind, categoryId, priority, origin, createdAt) " +
                    "VALUES (7, 'LOJA FICTICIA', 'MERCHANT', NULL, 1, 50, 'LEARNED', 1700000000000)",
            )
            execSQL(
                "INSERT INTO imports (id, fileName, importedAt, read, added, duplicates, invalid, fromDate, toDate) " +
                    "VALUES (3, 'extrato.xlsx', 1700000001000, 3, 3, 0, 0, $day, ${day + 2})",
            )
            insertTx(id = 10, day = day, description = "COMPRA LOJA FICTICIA", amount = -1250, categoryId = 1, manual = false)
            insertTx(id = 11, day = day + 1, description = "COMPRA APOSTA FICTICIA", amount = -500, categoryId = 2, manual = true)
            insertTx(id = 12, day = day + 2, description = "TRF IPS/R1-FULANO DE TAL", amount = 2000, categoryId = null, manual = false)
            close()
        }

        // Validates the migrated schema against the exported 2.json.
        helper.runMigrationsAndValidate(2).apply {
            for (table in listOf("budgets", "refund_links", "recurring_states", "dismissed_tips")) {
                prepare("SELECT COUNT(*) FROM $table").use { st ->
                    assertTrue(st.step())
                    assertEquals(0L, st.getLong(0), table)
                }
            }
            close()
        }

        val db = WalIntelDatabase.open(context, DB).also { room = it }

        val categories = db.categoryDao().observeAll(includeArchived = true).first()
        assertEquals(listOf(1L, 2L), categories.map { it.id })
        assertEquals("Supermercado", categories[0].name)
        assertEquals(CategoryType.EXPENSE, categories[0].type)
        assertTrue(categories[1].isBetting)
        assertTrue(categories[1].archived)

        val rule = db.ruleDao().getAll().single()
        assertEquals(7L, rule.id)
        assertEquals("LOJA FICTICIA", rule.text)
        assertEquals(RuleField.MERCHANT, rule.field)
        assertNull(rule.kind)
        assertEquals(RuleOrigin.LEARNED, rule.origin)
        assertEquals(1_700_000_000_000, rule.createdAt)

        val import = db.importDao().observeAll().first().single()
        assertEquals("extrato.xlsx", import.fileName)
        assertEquals(LocalDate.ofEpochDay(day), import.fromDate)
        assertEquals(LocalDate.ofEpochDay(day + 2), import.toDate)

        val txs = db.transactionDao().between(LocalDate.ofEpochDay(day), LocalDate.ofEpochDay(day + 2))
        assertEquals(listOf(10L, 11L, 12L), txs.map { it.id })
        assertEquals(listOf(-1250L, -500L, 2000L), txs.map { it.amountCents })
        assertEquals(listOf<Long?>(1, 2, null), txs.map { it.categoryId })
        assertEquals(listOf(false, true, false), txs.map { it.categoryManual })
        assertEquals(TransactionKind.PURCHASE, txs[0].kind)
        assertEquals("FULANO DE TAL", txs[2].counterparty)

        assertTrue(db.budgetDao().observeAll().first().isEmpty())
        assertTrue(db.refundLinkDao().observeAll().first().isEmpty())
        assertTrue(db.recurringStateDao().observeAll().first().isEmpty())
        assertTrue(db.dismissedTipDao().observeAll().first().isEmpty())
        assertFalse(db.transactionDao().nonManual().isEmpty())
    }

    /**
     * The phone's path: a version 1 file left by 0.1.x, opened straight by the app's own builder
     * (no test helper in between), which migrates it on first use.
     */
    @Test
    fun theAppsOwnBuilderOpensAVersion1FileAndKeepsItsData() = runTest {
        val day = LocalDate.of(2026, 10, 15).toEpochDay()
        helper.createDatabase(1).apply {
            execSQL(
                "INSERT INTO categories (id, name, icon, colorIndex, type, sortOrder, isBetting, archived) " +
                    "VALUES (1, 'Supermercado', 'cart', 2, 'EXPENSE', 0, 0, 0)",
            )
            execSQL(
                "INSERT INTO rules (id, text, field, kind, categoryId, priority, origin, createdAt) " +
                    "VALUES (7, 'LOJA FICTICIA', 'MERCHANT', NULL, 1, 50, 'LEARNED', 1700000000000)",
            )
            execSQL(
                "INSERT INTO imports (id, fileName, importedAt, read, added, duplicates, invalid, fromDate, toDate) " +
                    "VALUES (3, 'extrato.xlsx', 1700000001000, 2, 2, 0, 0, $day, ${day + 1})",
            )
            insertTx(id = 10, day = day, description = "COMPRA LOJA FICTICIA", amount = -1250, categoryId = 1, manual = true)
            insertTx(id = 11, day = day + 1, description = "TRF IPS/R1-FULANO DE TAL", amount = 2000, categoryId = null, manual = false)
            close()
        }
        assertTrue(file.exists())

        val db = WalIntelDatabase.open(context, DB).also { room = it }

        assertEquals(listOf("Supermercado"), db.categoryDao().observeAll(includeArchived = true).first().map { it.name })
        assertEquals("LOJA FICTICIA", db.ruleDao().getAll().single().text)
        assertEquals("extrato.xlsx", db.importDao().observeAll().first().single().fileName)
        val txs = db.transactionDao().between(LocalDate.ofEpochDay(day), LocalDate.ofEpochDay(day + 1))
        assertEquals(listOf(10L, 11L), txs.map { it.id })
        assertEquals(listOf(-1250L, 2000L), txs.map { it.amountCents })
        assertEquals(listOf(true, false), txs.map { it.categoryManual })
        // The version 2 tables exist and start empty.
        assertTrue(db.budgetDao().observeAll().first().isEmpty())
        assertTrue(db.dismissedTipDao().observeAll().first().isEmpty())
        db.openHelper.readableDatabase.query("PRAGMA user_version").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(4, c.getInt(0))
        }
    }

    /**
     * The installed 0.2.x app has real data in version 2: the update keeps every category, rule,
     * import, movement, refund link, budget, fixed-cost answer and dismissed tip; the movements and
     * imports become CHECKING with no person, and the new tables start empty.
     */
    @Test
    fun migrates2To3KeepsEverything() = runTest {
        val day = LocalDate.of(2026, 10, 15).toEpochDay()
        helper.createDatabase(2).apply {
            execSQL(
                "INSERT INTO categories (id, name, icon, colorIndex, type, sortOrder, isBetting, archived) " +
                    "VALUES (1, 'Supermercado', 'cart', 2, 'EXPENSE', 0, 0, 0), " +
                    "(2, 'Apostas', 'casino', 5, 'EXPENSE', 1, 1, 1)",
            )
            execSQL(
                "INSERT INTO rules (id, text, field, kind, categoryId, priority, origin, createdAt) " +
                    "VALUES (7, 'LOJA FICTICIA', 'MERCHANT', NULL, 1, 50, 'LEARNED', 1700000000000)",
            )
            execSQL(
                "INSERT INTO imports (id, fileName, importedAt, read, added, duplicates, invalid, fromDate, toDate) " +
                    "VALUES (3, 'extrato.xlsx', 1700000001000, 3, 3, 0, 0, $day, ${day + 2})",
            )
            insertTx(id = 10, day = day, description = "COMPRA LOJA FICTICIA", amount = -1250, categoryId = 1, manual = false)
            insertTx(id = 11, day = day + 1, description = "COMPRA APOSTA FICTICIA", amount = -500, categoryId = 2, manual = true)
            insertTx(id = 12, day = day + 2, description = "TRF IPS/R1-FULANO DE TAL", amount = 2000, categoryId = 1, manual = true)
            execSQL("INSERT INTO refund_links (creditId, expenseId) VALUES (12, 10)")
            execSQL("INSERT INTO budgets (categoryId, limitCents) VALUES (1, 30000)")
            execSQL("INSERT INTO recurring_states (`key`, state) VALUES ('M:LOJA FICTICIA', 'CONFIRMED')")
            execSQL("INSERT INTO dismissed_tips (`key`, dismissedAt) VALUES ('tip-1', 1700000002000)")
            close()
        }

        // Validates the migrated schema against the exported 3.json.
        helper.runMigrationsAndValidate(3).apply {
            for (table in listOf("people", "person_rules")) {
                prepare("SELECT COUNT(*) FROM $table").use { st ->
                    assertTrue(st.step())
                    assertEquals(0L, st.getLong(0), table)
                }
            }
            prepare("PRAGMA foreign_key_check").use { st -> assertFalse(st.step(), "foreign key violations") }
            close()
        }

        val db = WalIntelDatabase.open(context, DB).also { room = it }

        val categories = db.categoryDao().observeAll(includeArchived = true).first()
        assertEquals(listOf(1L, 2L), categories.map { it.id })
        assertEquals(listOf("Supermercado", "Apostas"), categories.map { it.name })
        assertTrue(categories[1].isBetting && categories[1].archived)
        assertTrue(categories.all { it.key == null })

        val rule = db.ruleDao().getAll().single()
        assertEquals(7L to "LOJA FICTICIA", rule.id to rule.text)
        assertEquals(RuleOrigin.LEARNED, rule.origin)

        val import = db.importDao().observeAll().first().single()
        assertEquals("extrato.xlsx", import.fileName)
        assertEquals(Account.CHECKING, import.account)

        val txs = db.transactionDao().between(LocalDate.ofEpochDay(day), LocalDate.ofEpochDay(day + 2))
        assertEquals(listOf(10L, 11L, 12L), txs.map { it.id })
        assertEquals(listOf(-1250L, -500L, 2000L), txs.map { it.amountCents })
        assertEquals(listOf<Long?>(1, 2, 1), txs.map { it.categoryId })
        assertEquals(listOf(false, true, true), txs.map { it.categoryManual })
        assertEquals(listOf("key-10", "key-11", "key-12"), txs.map { it.key })
        assertEquals("FULANO DE TAL", txs[2].counterparty)
        assertTrue(txs.all { it.account == Account.CHECKING })
        assertTrue(txs.all { it.personId == null && it.personShareCents == null })

        assertEquals(mapOf(12L to 10L), db.refundLinkDao().observeAll().first().associate { it.creditId to it.expenseId })
        assertEquals(30_000L, db.budgetDao().observeAll().first().single().limitCents)
        assertEquals(RecurringState.CONFIRMED, db.recurringStateDao().observeAll().first().single().state)
        assertEquals("tip-1", db.dismissedTipDao().observeAll().first().single().key)
        assertTrue(db.personDao().getAll().isEmpty())
        assertTrue(db.personRuleDao().getAll().isEmpty())
    }

    /**
     * The installed 0.5.x app has real data in version 3: the update keeps it all and only adds the
     * four empty wishlist tables (the purchase link's foreign key to movements included).
     */
    @Test
    fun migrates3To4KeepsEverythingAndAddsTheWishlistTables() = runTest {
        val day = LocalDate.of(2026, 10, 15).toEpochDay()
        helper.createDatabase(3).apply {
            execSQL(
                "INSERT INTO categories (id, name, icon, colorIndex, type, sortOrder, isBetting, archived, `key`) " +
                    "VALUES (1, 'Supermercado', 'cart', 2, 'EXPENSE', 0, 0, 0, NULL)",
            )
            execSQL("INSERT INTO people (id, name) VALUES (1, 'Mãe')")
            execSQL(
                "INSERT INTO imports (id, fileName, importedAt, read, added, duplicates, invalid, fromDate, toDate, account) " +
                    "VALUES (3, 'extrato.xlsx', 1700000001000, 2, 2, 0, 0, $day, ${day + 1}, 'CHECKING')",
            )
            insertTx(id = 10, day = day, description = "COMPRA LOJA FICTICIA", amount = -1250, categoryId = 1, manual = true)
            insertTx(id = 11, day = day + 1, description = "COMPRA TECLADO EXEMPLO", amount = -4990, categoryId = null, manual = false)
            execSQL("INSERT INTO budgets (categoryId, limitCents) VALUES (1, 30000)")
            close()
        }

        // Validates the migrated schema against the exported 4.json.
        helper.runMigrationsAndValidate(4).apply {
            for (table in listOf("wish_lists", "wish_products", "wish_offers", "wish_purchase_links")) {
                prepare("SELECT COUNT(*) FROM $table").use { st ->
                    assertTrue(st.step())
                    assertEquals(0L, st.getLong(0), table)
                }
            }
            prepare("PRAGMA foreign_key_check").use { st -> assertFalse(st.step(), "foreign key violations") }
            close()
        }

        val db = WalIntelDatabase.open(context, DB).also { room = it }
        assertEquals(listOf("Supermercado"), db.categoryDao().observeAll(includeArchived = true).first().map { it.name })
        assertEquals(listOf("Mãe"), db.personDao().getAll().map { it.name })
        assertEquals("extrato.xlsx", db.importDao().observeAll().first().single().fileName)
        val txs = db.transactionDao().between(LocalDate.ofEpochDay(day), LocalDate.ofEpochDay(day + 1))
        assertEquals(listOf(10L, 11L), txs.map { it.id })
        assertEquals(listOf(-1250L, -4990L), txs.map { it.amountCents })
        assertEquals(listOf(true, false), txs.map { it.categoryManual })
        assertEquals(30_000L, db.budgetDao().observeAll().first().single().limitCents)

        // The new tables work: a link goes with its movement.
        val dao = db.wishlistDao()
        dao.upsertPurchaseLink(pt.walintel.data.db.PurchaseLinkEntity(productId = 5, transactionId = 11))
        assertEquals(listOf(5L), dao.observePurchaseLinks().first().map { it.productId })
        db.openHelper.writableDatabase.execSQL("DELETE FROM transactions WHERE id = 11")
        assertTrue(dao.observePurchaseLinks().first().isEmpty())
    }

    private fun SQLiteConnection.insertTx(
        id: Long,
        day: Long,
        description: String,
        amount: Long,
        categoryId: Long?,
        manual: Boolean,
    ) {
        prepare(
            "INSERT INTO transactions (id, bookingDate, valueDate, description, amountCents, balanceAfterCents, " +
                "kind, merchant, counterparty, code, categoryId, categoryManual, note, ordererName, ordererAccount, " +
                "beneficiaryName, descriptor1, descriptor2, reference, key, orderInDay, importId, searchText) " +
                "VALUES (?, ?, ?, ?, ?, 10000, ?, ?, ?, NULL, ?, ?, NULL, NULL, NULL, NULL, NULL, NULL, NULL, ?, 0, 3, ?)",
        ).use { st ->
            val values = listOf(
                id, day, day, description, amount,
                if (amount > 0) "TRANSFER_IN" else "PURCHASE",
                if (amount > 0) "FULANO DE TAL" else description.removePrefix("COMPRA "),
                if (amount > 0) "FULANO DE TAL" else null,
                categoryId, if (manual) 1L else 0L,
                "key-$id", description,
            )
            values.forEachIndexed { i, v ->
                when (v) {
                    null -> st.bindNull(i + 1)
                    is Long -> st.bindLong(i + 1, v)
                    else -> st.bindText(i + 1, v.toString())
                }
            }
            st.step()
        }
    }

    private companion object {
        const val DB = "migration-test.db"
    }
}
