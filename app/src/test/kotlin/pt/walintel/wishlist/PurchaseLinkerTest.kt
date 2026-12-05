package pt.walintel.wishlist

import android.app.Application
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.core.statement.Account
import pt.walintel.core.wishlist.DiscoveryState
import pt.walintel.core.wishlist.OfferSource
import pt.walintel.core.wishlist.OfferState
import pt.walintel.core.wishlist.ProductStatus
import pt.walintel.core.wishlist.ReadMode
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.db.ImportEntity
import pt.walintel.data.db.PurchaseLinkEntity
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.db.WishListEntity
import pt.walintel.data.db.WishOfferEntity
import pt.walintel.data.db.WishProductEntity
import pt.walintel.data.testTransaction
import java.time.Duration
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PurchaseLinkerTest {
    private lateinit var db: WalIntelDatabase
    private val day = Duration.ofDays(1).toMillis()
    private val today: LocalDate = LocalDate.of(2026, 12, 1)

    @Before
    fun setUp() = runTest {
        db = TestDatabase.create()
        db.importDao().insert(
            ImportEntity(
                fileName = "extrato.xlsx", importedAt = 1, read = 1, added = 1, duplicates = 0, invalid = 0,
                fromDate = today, toDate = today, account = Account.CHECKING,
            ),
        )
    }

    @After
    fun tearDown() = db.close()

    private fun product(id: Long, status: ProductStatus, changedDaysAgo: Long) = WishProductEntity(
        id, 1, "Teclado Exemplo K$id", null, null, null, null, null, 0, null, status,
        TestClock.millis() - changedDaysAgo * day, TestClock.millis() - 30 * day, DiscoveryState.DONE,
    )

    private fun offer(id: Long, productId: Long, store: String, url: String, price: Long?, state: OfferState = OfferState.CONFIRMED) =
        WishOfferEntity(
            id, productId, url, store, price, null, null, "EUR", true, null, state, OfferSource.ORIGIN, ReadMode.HTTP,
            1, 1, null,
        )

    private suspend fun copy(products: List<WishProductEntity>, offers: List<WishOfferEntity>) =
        db.wishlistDao().replaceAll(listOf(WishListEntity(1, "Computador", "favorite", 0, 0)), products, offers)

    private suspend fun debit(id: Long, date: LocalDate, merchant: String, cents: Long) {
        db.transactionDao().insertAll(
            listOf(
                testTransaction(
                    description = "COMPRA $merchant", amountCents = cents, bookingDate = date, merchant = merchant,
                ).copy(id = id),
            ),
        )
    }

    private fun linker() = PurchaseLinker(db, TestClock)

    private suspend fun links() = db.wishlistDao().observePurchaseLinks().first()

    @Test
    fun aNewDebitOfTheRightStoreAndPriceIsLinked() = runTest {
        copy(
            listOf(product(1, ProductStatus.BOUGHT, changedDaysAgo = 2)),
            listOf(
                offer(1, 1, "Loja Exemplo", "https://www.loja-exemplo.pt/p/1", 9_800),
                offer(2, 1, "Outra Loja Exemplo", "https://outra-loja-exemplo.pt/p/1", 11_000),
            ),
        )
        debit(10, today.minusDays(1), "LOJA EXEMPLO", -9_800)
        debit(11, today.minusDays(1), "SUPERMERCADO FICTICIO", -9_800)

        linker().run()

        assertEquals(listOf(PurchaseLinkEntity(1, 10)), links())
    }

    @Test
    fun aProductBoughtTwentyDaysAgoIsLinkedWhenItsStatementIsImportedNow() = runTest {
        copy(
            listOf(product(1, ProductStatus.BOUGHT, changedDaysAgo = 20)),
            listOf(offer(1, 1, "Loja Exemplo", "https://www.loja-exemplo.pt/p/1", 9_800)),
        )
        // Paid two days before marking it as bought.
        debit(10, today.minusDays(22), "LOJA EXEMPLO", -9_800)

        linker().run()

        assertEquals(listOf(PurchaseLinkEntity(1, 10)), links())
    }

    @Test
    fun aProductBoughtMoreThanNinetyDaysAgoIsNotLookedFor() = runTest {
        copy(
            listOf(product(1, ProductStatus.BOUGHT, changedDaysAgo = 91)),
            listOf(offer(1, 1, "Loja Exemplo", "https://www.loja-exemplo.pt/p/1", 9_800)),
        )
        debit(10, today.minusDays(90), "LOJA EXEMPLO", -9_800)

        linker().run()

        assertEquals(emptyList(), links())
    }

    @Test
    fun anExistingLinkIsNeverChanged() = runTest {
        copy(
            listOf(product(1, ProductStatus.BOUGHT, changedDaysAgo = 2)),
            listOf(offer(1, 1, "Loja Exemplo", "https://www.loja-exemplo.pt/p/1", 9_800)),
        )
        debit(10, today.minusDays(1), "OUTRO COMERCIO FICTICIO", -500)
        debit(11, today.minusDays(1), "LOJA EXEMPLO", -9_800)
        db.wishlistDao().upsertPurchaseLink(PurchaseLinkEntity(1, 10))

        linker().run()

        assertEquals(listOf(PurchaseLinkEntity(1, 10)), links())
    }

    @Test
    fun aDebitAlreadyLinkedToAnotherProductIsNotTaken() = runTest {
        copy(
            listOf(product(1, ProductStatus.BOUGHT, changedDaysAgo = 2), product(2, ProductStatus.BOUGHT, changedDaysAgo = 2)),
            listOf(
                offer(1, 1, "Loja Exemplo", "https://www.loja-exemplo.pt/p/1", 9_800),
                offer(2, 2, "Loja Exemplo", "https://www.loja-exemplo.pt/p/2", 9_800),
            ),
        )
        debit(10, today.minusDays(1), "LOJA EXEMPLO", -9_800)

        linker().run()

        assertEquals(1, links().size)
    }

    @Test
    fun aProductStillWantedIsNotLinked() = runTest {
        copy(
            listOf(product(1, ProductStatus.WANT, changedDaysAgo = 2)),
            listOf(offer(1, 1, "Loja Exemplo", "https://www.loja-exemplo.pt/p/1", 9_800)),
        )
        debit(10, today.minusDays(1), "LOJA EXEMPLO", -9_800)

        linker().run()

        assertEquals(emptyList(), links())
    }

    @Test
    fun observeGivesTheLinkedMovement() = runTest {
        copy(
            listOf(product(1, ProductStatus.BOUGHT, changedDaysAgo = 2)),
            listOf(offer(1, 1, "Loja Exemplo", "https://www.loja-exemplo.pt/p/1", 9_800)),
        )
        debit(10, today.minusDays(1), "LOJA EXEMPLO", -9_800)
        val linker = linker()
        assertNull(linker.observe(1).first())

        linker.run()

        assertEquals(10L, linker.observe(1).first()?.id)
    }
}
