package pt.walintel.importing

import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.categorizing.RuleLearner
import pt.walintel.core.importing.ImportError
import pt.walintel.core.importing.ImportException
import pt.walintel.core.testing.xlsxOf
import pt.walintel.data.RefundRepository
import pt.walintel.data.RuleRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.testImporter
import pt.walintel.data.testSeeder
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class StatementImporterTest {
    private lateinit var db: WalIntelDatabase
    private lateinit var importer: StatementImporter
    private val now = Instant.parse("2026-12-01T10:00:00Z")

    private val header = listOf(
        "Data Movimento", "Data Valor", "Descrição", "Valor", "Saldo após Movimento", "Tipo",
        "Nome do Ordenante", "NIB/IBAN/Conta do Ordenante", "Nome do Beneficiário",
        "Descritivo1", "Descritivo2", "Referência",
    )

    private fun line(date: String, desc: String, amount: String, balance: String): List<String?> =
        listOf(date, date, desc, amount, balance, null, null, null, null, null, null, null)

    private val r0 = line("30/11/2026", "COMPRA LIDL X 1/1", "-10,00 €", "1.158,00 €")
    private val r1 = line("29/11/2026", "COMPRA CONTINENTE BAIXA 123456/01", "-32,00 €", "1.168,00 €")
    private val r2 = line("28/11/2026", "IPS/R123-FULANO DE TAL", "50,00 €", "1.200,00 €")
    private val r3 = line("28/11/2026", "COMPRA UBER    EATS 123456/01", "-30,00 €", "1.150,00 €")

    private fun file(vararg rows: List<String?>) = xlsxOf(listOf(header) + rows)

    @Before
    fun setUp() = runTest {
        db = TestDatabase.create()
        testSeeder(db).seedIfEmpty()
        importer = testImporter(db, Clock.fixed(now, ZoneOffset.UTC))
    }

    @After
    fun tearDown() = db.close()

    private suspend fun all() = db.transactionDao().observe("", null, false, null, null, null, false, listOf(""), false).first()
    private suspend fun latestBalance() = db.transactionDao().observeLatest().first()!!.balanceAfterCents
    private suspend fun importCount() = db.importDao().observeAll().first().size

    @Test
    fun importsCategorizesAndRecordsTheImport() = runTest {
        val result = importer.import(file(r1, r2, r3), "extrato.xlsx")
        assertEquals(3, result.read)
        assertEquals(3, result.added)
        assertEquals(0, result.duplicates)
        assertEquals(2, result.categorized)
        assertEquals(1, result.uncategorized)
        assertTrue(result.invalid.isEmpty())
        assertEquals(LocalDate.of(2026, 11, 28), result.from)
        assertEquals(LocalDate.of(2026, 11, 29), result.to)
        assertEquals(116_800, latestBalance())

        val saved = db.importDao().observeAll().first().single()
        assertEquals(result.importId, saved.id)
        assertEquals("extrato.xlsx", saved.fileName)
        assertEquals(now.toEpochMilli(), saved.importedAt)
        assertEquals(3, saved.read)
        assertEquals(3, saved.added)
        assertTrue(all().all { it.transaction.importId == result.importId })
    }

    @Test
    fun sameFileAgainAddsNothing() = runTest {
        importer.import(file(r1, r2, r3), "a.xlsx")
        val again = importer.import(file(r1, r2, r3), "a.xlsx")
        assertEquals(0, again.added)
        assertEquals(3, again.duplicates)
        assertEquals(3, again.read)
        assertEquals(3, all().size)
    }

    @Test
    fun overlappingFilesAddOnlyTheNewRows() = runTest {
        importer.import(file(r1, r2, r3), "a.xlsx")
        val second = importer.import(file(r0, r1), "b.xlsx")
        assertEquals(1, second.added)
        assertEquals(1, second.duplicates)
        assertEquals(4, all().size)
        assertEquals(115_800, latestBalance())
    }

    @Test
    fun reimportingKeepsARefundLink() = runTest {
        importer.import(file(r1, r2, r3), "a.xlsx")
        val credit = all().single { it.transaction.amountCents == 5_000L }.transaction
        val expense = all().single { it.transaction.amountCents == -3_000L }.transaction
        val refunds = RefundRepository(db, RuleLearner(db, RuleRepository(db, TestClock)))
        refunds.link(credit.id, expense.id)

        suspend fun assertStillLinked() {
            assertEquals(mapOf(credit.id to expense.id), refunds.observeAll().first())
            val now = all().single { it.transaction.amountCents == 5_000L }.transaction
            assertEquals(credit.id, now.id)
            assertNotNull(now.categoryId)
            assertEquals(expense.categoryId, now.categoryId)
            assertTrue(now.categoryManual)
        }
        assertStillLinked()

        assertEquals(0, importer.import(file(r1, r2, r3), "a.xlsx").added)
        assertStillLinked()

        assertEquals(1, importer.import(file(r0, r1, r2), "b.xlsx").added)
        assertStillLinked()
    }

    @Test
    fun sameDayAcrossFilesFollowsTheBalanceChain() = runTest {
        importer.import(file(r2), "a.xlsx")
        importer.import(file(r3), "b.xlsx")
        assertEquals(120_000, latestBalance())
    }

    @Test
    fun sameDayAcrossFilesInReverseOrder() = runTest {
        importer.import(file(r3), "b.xlsx")
        importer.import(file(r2), "a.xlsx")
        assertEquals(120_000, latestBalance())
    }

    @Test
    fun withoutChainNewRowsFollowExistingOnesInSheetOrder() = runTest {
        // Unrelated balances: no chain, so the fallback (recency) order is used.
        val a = line("10/11/2026", "COMPRA LOJA A 1/1", "-1,00 €", "10,00 €")
        val b = line("10/11/2026", "COMPRA LOJA B 1/1", "-1,00 €", "20,00 €")
        val c = line("10/11/2026", "COMPRA LOJA C 1/1", "-1,00 €", "30,00 €")
        importer.import(file(b, a), "a.xlsx") // the sheet is newest first: b is newer than a
        importer.import(file(c), "b.xlsx")
        val ordered = all().map { it.transaction.balanceAfterCents to it.transaction.orderInDay }
        assertEquals(listOf(3_000L to 2, 2_000L to 1, 1_000L to 0), ordered)
    }

    @Test
    fun everyImportErrorWritesNothing() = runTest {
        val bad = line("29/11/2026", "COMPRA X", "abc", "1,00 €")
        val cases = mapOf(
            ImportError.NOT_XLSX to "olá".toByteArray(),
            ImportError.UNKNOWN_FORMAT to xlsxOf(listOf(listOf("Nome", "Idade"), listOf("A", "1"))),
            ImportError.EMPTY to xlsxOf(listOf(header)),
            ImportError.NOTHING_READABLE to file(bad, bad),
        )
        for ((error, bytes) in cases) {
            val e = assertFailsWith<ImportException> { importer.import(bytes, "x.xlsx") }
            assertEquals(error, e.error)
        }
        assertEquals(0, importCount())
        assertEquals(0, all().size)
    }

    @Test
    fun aFirstImportBeforeTheStartUpSeedingStillUsesTheDefaultRules() = runTest {
        // A fresh install: the start-up seeding has not run yet.
        val fresh = TestDatabase.create()
        try {
            val seeder = testSeeder(fresh)
            val result = testImporter(fresh, seeder = seeder).import(file(r1, r2, r3), "extrato.xlsx")
            // As with the defaults in place: Continente and Uber Eats are categorized.
            assertEquals(2, result.categorized)
            assertTrue(fresh.categoryDao().count() > 0)
        } finally {
            fresh.close()
        }
    }

    @Test
    fun anImportRacingTheStartUpSeedingStillUsesTheDefaultRules() = runTest {
        val fresh = TestDatabase.create()
        try {
            val seeder = testSeeder(fresh)
            val importer = testImporter(fresh, seeder = seeder)
            val (_, result) = listOf(
                async(Dispatchers.IO) { seeder.seedIfEmpty(); null },
                async(Dispatchers.IO) { importer.import(file(r1, r2, r3), "extrato.xlsx") },
            ).awaitAll()
            assertEquals(2, (result as ImportResult).categorized)
        } finally {
            fresh.close()
        }
    }
}
