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
import pt.walintel.core.analysis.counterpartyKey
import pt.walintel.core.rules.MEAL_ALLOWANCE_KEY
import pt.walintel.core.statement.Account
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.testing.xlsxOf
import pt.walintel.core.xls.TestXls
import pt.walintel.data.RefundRepository
import pt.walintel.data.RuleRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.db.PersonEntity
import pt.walintel.data.db.PersonRuleEntity
import pt.walintel.data.db.TransactionEntity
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
import kotlin.test.assertNull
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

    private suspend fun all() = db.transactionDao()
        .observe("", null, false, null, null, null, false, listOf(""), false, null, null, false).first()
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
            ImportError.NOT_SPREADSHEET to "olá".toByteArray(),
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

    // --- Meal card (.xls, newest first, no balance column) ---

    private val cardHeader: List<Any?> = listOf("Data Operação", "Data Valor", "Descrição", "Montante")

    private fun card(date: String, desc: String, amount: String): List<Any?> = listOf(date, date, desc, amount)

    private fun cardFile(vararg rows: List<Any?>): ByteArray =
        TestXls.build(listOf(listOf<Any?>("Cartão refeição"), cardHeader) + rows.toList())

    private val c4 = card("05-11-2026", "PASTELARIA EXEMPLO", "-3,00 EUR")
    private val c3 = card("03-11-2026", "CAFE EXEMPLO", "-2,00 EUR")
    private val c2 = card("03-11-2026", "CANTINA EXEMPLO", "-6,00 EUR")
    private val c1 = card("02-11-2026", "CARREGAMENTO", "100,00 EUR")
    private val c0 = card("01-11-2026", "CARREGAMENTO", "50,00 EUR")

    /** The card's movements, oldest first. */
    private suspend fun cardRows() = db.transactionDao().mealCardOrdered()

    private fun List<TransactionEntity>.shape() = map { Triple(it.description, it.orderInDay, it.balanceAfterCents) }

    /** What importing the whole file (newest first) at once stores, on a fresh database. */
    private suspend fun wholeFileShape(vararg rows: List<Any?>): List<Triple<String, Int, Long>> {
        val fresh = TestDatabase.create()
        try {
            testSeeder(fresh).seedIfEmpty()
            testImporter(fresh).import(cardFile(*rows), "completo.xls")
            return fresh.transactionDao().mealCardOrdered().shape()
        } finally {
            fresh.close()
        }
    }

    @Test
    fun importsCardFile() = runTest {
        val result = importer.import(cardFile(c4, c3, c2, c1, c0), "cartao.xls")
        assertEquals(Account.MEAL_CARD, result.account)
        assertEquals(5, result.added)
        assertEquals(0, result.duplicates)

        val rows = cardRows()
        assertTrue(rows.all { it.account == Account.MEAL_CARD })
        assertEquals(
            listOf("CARREGAMENTO", "CARREGAMENTO", "CANTINA EXEMPLO", "CAFE EXEMPLO", "PASTELARIA EXEMPLO"),
            rows.map { it.description },
        )
        assertEquals(listOf(5_000L, 15_000L, 14_400L, 14_200L, 13_900L), rows.map { it.balanceAfterCents })
        // Same day: the file's order reversed (the file is newest first).
        assertEquals(listOf(0, 1), rows.filter { it.bookingDate == LocalDate.of(2026, 11, 3) }.map { it.orderInDay })

        val loads = rows.filter { it.kind == TransactionKind.MEAL_CARD_LOAD }
        assertEquals(2, loads.size)
        val subsidy = db.categoryDao().observeAll(includeArchived = true).first().single { it.key == MEAL_ALLOWANCE_KEY }
        assertEquals("Subsídio de refeição", subsidy.name)
        assertTrue(loads.all { it.categoryId == subsidy.id && !it.categoryManual })
        assertTrue(result.categorized >= 2)

        assertEquals(Account.MEAL_CARD, db.importDao().observeAll().first().single().account)
    }

    @Test
    fun reimportingCardAddsNothing() = runTest {
        importer.import(cardFile(c4, c3, c2, c1, c0), "cartao.xls")
        val before = cardRows().shape()
        val again = importer.import(cardFile(c4, c3, c2, c1, c0), "cartao.xls")
        assertEquals(0, again.added)
        assertEquals(5, again.duplicates)
        assertEquals(before, cardRows().shape())
    }

    @Test
    fun overlappingNewerCardFileAddsOnlyNewRows() = runTest {
        importer.import(cardFile(c2, c1, c0), "antigo.xls")
        val newer = importer.import(cardFile(c4, c3, c2), "novo.xls")
        assertEquals(2, newer.added)
        assertEquals(1, newer.duplicates)
        assertEquals(wholeFileShape(c4, c3, c2, c1, c0), cardRows().shape())
    }

    @Test
    fun olderCardFileFillsGapAndRecomputesBalances() = runTest {
        importer.import(cardFile(c4), "novo.xls")
        importer.import(cardFile(c0), "mais-antigo.xls")
        assertEquals(listOf(5_000L, 4_700L), cardRows().map { it.balanceAfterCents })

        val gap = importer.import(cardFile(c3, c2, c1), "meio.xls")
        assertEquals(3, gap.added)
        assertEquals(wholeFileShape(c4, c3, c2, c1, c0), cardRows().shape())
    }

    @Test
    fun negativeRunningBalanceIsStoredAnyway() = runTest {
        // Only purchases: the running sum goes below zero; the warning is the screen's job.
        importer.import(cardFile(c4, c3), "so-compras.xls")
        assertEquals(listOf(-200L, -500L), cardRows().map { it.balanceAfterCents })
    }

    @Test
    fun twoIdenticalPurchasesSameDayStayTwo() = runTest {
        val first = importer.import(cardFile(c2, c2, c1), "cartao.xls")
        assertEquals(3, first.added)
        val cantinas = cardRows().filter { it.description == "CANTINA EXEMPLO" }
        assertEquals(2, cantinas.size)
        assertEquals(listOf(0, 1), cantinas.map { it.orderInDay })
        assertEquals(listOf(9_400L, 8_800L), cantinas.map { it.balanceAfterCents })
        assertEquals(0, importer.import(cardFile(c2, c2, c1), "cartao.xls").added)
        // A newer file with a third identical purchase on that day adds just that one.
        assertEquals(1, importer.import(cardFile(c2, c2, c2, c1), "mais.xls").added)
        assertEquals(3, cardRows().count { it.description == "CANTINA EXEMPLO" })
    }

    @Test
    fun checkingImportUnchanged() = runTest {
        // Card movements on the same day as checking ones.
        val cardA = card("28-11-2026", "CANTINA EXEMPLO", "-6,00 EUR")
        val cardB = card("28-11-2026", "CARREGAMENTO", "100,00 EUR")
        importer.import(cardFile(cardA, cardB), "cartao.xls")
        val cardBefore = cardRows().shape()

        val result = importer.import(file(r1, r2, r3), "extrato.xlsx")
        assertEquals(Account.CHECKING, result.account)
        assertEquals(3, result.added)
        assertEquals(2, result.categorized)

        suspend fun checking() = all().map { it.transaction }.filter { it.account == Account.CHECKING }
            .sortedWith(compareBy({ it.bookingDate }, { it.orderInDay }))
        val stored = checking()
        // The balance chain orders the 28th (Uber Eats, then the transfer), ignoring the card.
        assertEquals(listOf(-3_000L to 0, 5_000L to 1, -3_200L to 0), stored.map { it.amountCents to it.orderInDay })
        assertEquals(listOf(115_000L, 120_000L, 116_800L), stored.map { it.balanceAfterCents })
        assertEquals(cardBefore, cardRows().shape())
        assertEquals(
            listOf(Account.CHECKING, Account.MEAL_CARD),
            db.importDao().observeAll().first().map { it.account },
        )

        // And a card import never touches the checking balances or order.
        importer.import(cardFile(card("29-11-2026", "CAFE EXEMPLO", "-2,00 EUR"), cardA, cardB), "cartao2.xls")
        assertEquals(stored, checking())
    }

    @Test
    fun personRuleTagsNewCredit() = runTest {
        val mae = db.personDao().insert(PersonEntity(name = "Mãe"))
        db.personRuleDao().upsert(PersonRuleEntity(counterpartyKey("FULANO DE TAL"), mae))

        importer.import(file(r1, r2, r3), "extrato.xlsx")

        val rows = all().map { it.transaction }
        val credit = rows.single { it.amountCents == 5_000L }
        assertEquals("FULANO DE TAL", credit.counterparty)
        assertEquals(mae, credit.personId)
        assertNull(credit.personShareCents)
        assertTrue(rows.filter { it.amountCents < 0 }.all { it.personId == null })
    }

    @Test
    fun paymentsTaggedByAPersonRuleAreNotLeftToClassify() = runTest {
        val tia = db.personDao().insert(PersonEntity(name = "Tia"))
        db.personRuleDao().upsert(PersonRuleEntity(counterpartyKey("FULANO DE TAL"), tia))

        val result = importer.import(file(r1, r2, r3), "extrato.xlsx")

        assertEquals(3, result.added)
        assertEquals(2, result.categorized)
        // The transfer is the Tia's payment: already handled, nothing left to classify.
        assertEquals(0, result.uncategorized)
    }

    @Test
    fun personRulesNeverTagASalary() = runTest {
        val tia = db.personDao().insert(PersonEntity(name = "Tia"))
        db.personRuleDao().upsert(PersonRuleEntity(counterpartyKey("EMPRESA FICTICIA"), tia))
        val salary = line("27/11/2026", "ORDENADO - EMPRESA FICTICIA", "1.000,00 €", "1.180,00 €")

        importer.import(file(r1, r2, r3, salary), "extrato.xlsx")

        val stored = all().map { it.transaction }.single { it.amountCents == 100_000L }
        assertEquals(TransactionKind.SALARY, stored.kind)
        assertEquals("EMPRESA FICTICIA", stored.counterparty)
        assertNull(stored.personId)
    }

    @Test
    fun aNewDebitOfAProductBoughtRecentlyIsLinkedToIt() = runTest {
        val day = 86_400_000L
        db.wishlistDao().replaceAll(
            listOf(pt.walintel.data.db.WishListEntity(1, "Computador", "favorite", 0, 0)),
            listOf(
                pt.walintel.data.db.WishProductEntity(
                    1, 1, "Teclado Exemplo K1", null, null, null, null, null, 0, null,
                    pt.walintel.core.wishlist.ProductStatus.BOUGHT, now.toEpochMilli() - 2 * day, now.toEpochMilli() - 9 * day,
                    pt.walintel.core.wishlist.DiscoveryState.DONE,
                ),
            ),
            listOf(
                pt.walintel.data.db.WishOfferEntity(
                    1, 1, "https://www.loja-exemplo.pt/p/1", "Loja Exemplo", 9_800, null, null, "EUR", true, null,
                    pt.walintel.core.wishlist.OfferState.CONFIRMED, pt.walintel.core.wishlist.OfferSource.ORIGIN,
                    pt.walintel.core.wishlist.ReadMode.HTTP, 1, 1, null,
                ),
            ),
        )
        assertTrue(db.wishlistDao().purchaseLinks().isEmpty())

        importer.import(file(line("30/11/2026", "COMPRA LOJA EXEMPLO 123456/01", "-98,00 €", "1.102,00 €")), "extrato.xlsx")

        val link = db.wishlistDao().purchaseLinks().single()
        assertEquals(1L, link.productId)
        assertEquals(-9_800L, db.transactionDao().get(link.transactionId)!!.amountCents)
    }
}
