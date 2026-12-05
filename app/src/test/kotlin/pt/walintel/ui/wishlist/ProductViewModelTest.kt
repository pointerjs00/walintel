package pt.walintel.ui.wishlist

import android.app.Application
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.analysis.AnalysisInputs
import pt.walintel.analysis.AnalysisRepository
import pt.walintel.analysis.SavingContext
import pt.walintel.core.statement.Account
import pt.walintel.core.tips.TipThresholds
import pt.walintel.core.wishlist.ProductStatus
import pt.walintel.data.ServerConfig
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.ImportEntity
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.db.WishListEntity
import pt.walintel.data.own
import pt.walintel.data.testTransaction
import pt.walintel.update.memorySettings
import pt.walintel.wishlist.PurchaseLinker
import pt.walintel.wishlist.WishlistApi
import pt.walintel.wishlist.WishlistRepository
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The product page's state (order, tip, failing reads) and what its writes send to the server. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ProductViewModelTest {
    private val server = MockWebServer()
    private val requests = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val bodies = java.util.concurrent.CopyOnWriteArrayList<String>()
    private lateinit var db: WalIntelDatabase
    private val store = ViewModelStore()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val day = 86_400_000L

    private fun json(code: Int, body: String) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private val boughtAt get() = Now - 2 * day

    private fun wishlistJson(status: String) = """
        {"lists":[{"id":1,"name":"Computador","icon":"favorite","color":1,"position":0}],
         "products":[${productJson(status)}],
         "offers":[{"id":1,"productId":1,"url":"https://www.loja-exemplo.pt/p/1","store":"Loja Exemplo","priceCents":9800,
           "previousPriceCents":null,"shippingCents":null,"currency":"EUR","available":true,"variant":null,
           "state":"CONFIRMED","source":"ORIGIN","mode":"HTTP","lastReadAt":1,"lastSuccessAt":1,"lastError":null}]}
    """.trimIndent()

    private fun productJson(status: String) = """
        {"id":1,"listId":1,"name":"Teclado Exemplo K1","brand":null,"ean":null,"mpn":null,"imageUrl":null,"notes":null,
         "priority":0,"targetPriceCents":null,"status":"$status","statusChangedAt":$boughtAt,"createdAt":1,"discovery":"DONE"}
    """.trimIndent()

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += "${request.method} ${request.path}"
                bodies += request.body.readUtf8()
                return when ("${request.method} ${request.path}") {
                    "PATCH /api/v1/products/1" -> json(200, productJson("BOUGHT"))
                    "GET /api/v1/wishlist" -> json(200, wishlistJson("BOUGHT"))
                    "GET /api/v1/products/1/history" ->
                        json(200, """{"points":[{"day":"2026-11-30","lowestCents":9999},{"day":"2026-12-01","lowestCents":9800}],"min90Cents":8999}""")
                    else -> json(404, """{"error":"não existe"}""")
                }
            }
        }
        server.start()
        db = TestDatabase.create()
    }

    @After
    fun tearDown() {
        scope.cancel()
        closeAfterViewModels(db, store)
        server.shutdown()
    }

    private fun viewModel(connected: Boolean = true): ProductViewModel {
        val settings = memorySettings()
        runBlocking { settings.setWishlistServer(ServerConfig(server.url("/").toString().trimEnd('/'), "codigo-de-teste")) }
        if (!connected) server.shutdown()
        val repository = WishlistRepository(WishlistApi(OkHttpClient()), db.wishlistDao(), settings, TestClock)
        val inputs = AnalysisInputs(emptyList(), emptyList(), emptyMap(), emptyMap(), emptyMap(), emptySet(), TipThresholds())
        val analysis = AnalysisRepository(flowOf(inputs), emptyFlow(), scope, Dispatchers.Default)
        return store.own(ProductViewModel(1, repository, PurchaseLinker(db, TestClock), analysis, TestClock))
    }

    private fun seed(status: ProductStatus) = runBlocking {
        val product = wishProduct(1, 1, "Teclado Exemplo K1", status).copy(statusChangedAt = boughtAt)
        db.wishlistDao().replaceAll(
            listOf(WishListEntity(1, "Computador", "favorite", 0, 0)),
            listOf(product),
            listOf(wishOffer(1, 1, "Loja Exemplo", 9_800)),
        )
    }

    @Test
    fun theTableIsSortedByEffectiveCostWithPricelessSoldOutAndFailingAfterIt() {
        val offers = listOf(
            wishOffer(1, 1, "Loja A Exemplo", 10_000, shippingCents = 600),
            wishOffer(2, 1, "Loja B Exemplo", 10_300),
            wishOffer(3, 1, "Loja C Exemplo", null),
            wishOffer(4, 1, "Loja D Exemplo", 5_000, available = false),
            wishOffer(5, 1, "Loja E Exemplo", 20_000).copy(lastError = "x", lastSuccessAt = Now - 3 * day),
            wishOffer(6, 1, "Loja F Exemplo", 9_000, state = pt.walintel.core.wishlist.OfferState.REJECTED),
        )
        val state = productUi(wishProduct(1, 1, "Teclado Exemplo K1"), offers, Now, ZoneOffset.UTC)
        // 103,00 € (price 103,00) before 106,00 € (100,00 + 6,00 portes): the dearer shipping loses.
        assertEquals(listOf("Loja B Exemplo", "Loja A Exemplo", "Loja C Exemplo", "Loja D Exemplo", "Loja E Exemplo"), state.offers.map { it.store })
        assertEquals(listOf(true, false, false, false, false), state.offers.map { it.cheapest })
        assertEquals(10_600L, state.offers[1].effectiveCents)
        assertEquals(LocalDate.of(2026, 11, 28), state.offers.last().failingSince)
    }

    @Test
    fun onlyProposedOffersAreProposalsAndTheyNeverCountAsTheCheapest() {
        val offers = listOf(
            wishOffer(1, 1, "Loja A Exemplo", 10_000),
            wishOffer(2, 1, "Loja B Exemplo", 3_000, state = pt.walintel.core.wishlist.OfferState.PROPOSED),
        )
        val state = productUi(wishProduct(1, 1, "Teclado Exemplo K1"), offers, Now, ZoneOffset.UTC)
        assertEquals(listOf("Loja B Exemplo"), state.proposals.map { it.store })
        assertEquals("Loja A Exemplo", state.cheapest?.store)
    }

    @Test
    fun theTipIsNineteenWeeksFor434And50WithSavingOf100() {
        val offers = listOf(wishOffer(1, 1, "Loja A Exemplo", 43_450))
        val product = wishProduct(1, 1, "Teclado Exemplo K1")
        val state = productUi(product, offers, Now, ZoneOffset.UTC, saving = SavingContext(10_000, "Supermercado", 3_000))
        assertEquals(19, state.tip?.weeks)
        assertEquals("Supermercado", state.tip?.categoryName)
        assertEquals(43_450 / 3_000.0, state.tip?.visits)
    }

    @Test
    fun noSavingMeansNoTip() {
        val offers = listOf(wishOffer(1, 1, "Loja A Exemplo", 43_450))
        val product = wishProduct(1, 1, "Teclado Exemplo K1")
        assertNull(productUi(product, offers, Now, ZoneOffset.UTC, saving = SavingContext(0, "Supermercado", 3_000)).tip)
        assertNull(productUi(product, offers, Now, ZoneOffset.UTC, saving = SavingContext(-500, null, null)).tip)
        assertNull(productUi(product, offers, Now, ZoneOffset.UTC, saving = null).tip)
        // And none for a product no longer wanted.
        val bought = product.copy(status = ProductStatus.BOUGHT)
        assertNull(productUi(bought, offers, Now, ZoneOffset.UTC, saving = SavingContext(10_000, null, null)).tip)
    }

    @Test
    fun aStaleFailingCheapestOfferIsNotTheHeadlineNorTheHighlightNorTheTipPrice() {
        val offers = listOf(
            wishOffer(1, 1, "Loja A Exemplo", 30_000),
            wishOffer(2, 1, "Loja B Exemplo", 4_000).copy(lastError = "x", lastSuccessAt = Now - 3 * day),
        )
        val product = wishProduct(1, 1, "Teclado Exemplo K1")
        val state = productUi(product, offers, Now, ZoneOffset.UTC, saving = SavingContext(10_000, null, null))
        assertEquals("Loja A Exemplo", state.cheapest?.store)
        assertEquals(listOf(true, false), state.offers.map { it.cheapest })
        // 300,00 € at 100,00 €/month: 14 weeks, not 2 (40,00 €).
        assertEquals(14, state.tip?.weeks)
    }

    @Test
    fun theLinkedPurchaseShowsOnlyWhileTheProductIsBought() {
        val purchase = PurchaseUi(7, 9_800, LocalDate.of(2026, 11, 30))
        val offers = listOf(wishOffer(1, 1, "Loja A Exemplo", 9_800))
        val product = wishProduct(1, 1, "Teclado Exemplo K1", ProductStatus.BOUGHT)
        assertEquals(purchase, productUi(product, offers, Now, ZoneOffset.UTC, purchase = purchase).purchase)
        for (status in listOf(ProductStatus.WANT, ProductStatus.GAVE_UP)) {
            assertNull(productUi(product.copy(status = status), offers, Now, ZoneOffset.UTC, purchase = purchase).purchase)
        }
    }

    /** «Procurar no telemóvel»: the search stores the product has no offer in yet. */
    @Test
    fun theStoresToSearchAreThoseWithoutAnOffer() {
        seed(ProductStatus.WANT)
        val vm = viewModel()
        val state = runBlocking { withTimeout(10_000) { vm.uiState.first { it.loaded } } }
        assertEquals(listOf("Worten", "FNAC", "Darty", "PCDiga"), state.searchStores)
        runBlocking {
            db.wishlistDao().replaceAll(
                listOf(WishListEntity(1, "Computador", "favorite", 0, 0)),
                listOf(wishProduct(1, 1, "Teclado Exemplo K1", ProductStatus.WANT)),
                listOf("Worten", "FNAC", "Darty", "PCDiga").mapIndexed { i, s -> wishOffer(i + 1L, 1, s, 9_800) },
            )
        }
        val after = runBlocking { withTimeout(10_000) { vm.uiState.first { it.loaded && it.searchStores.isEmpty() } } }
        assertTrue(after.searchStores.isEmpty())
    }

    @Test
    fun theHistoryComesFromTheServerWhenConnected() {
        seed(ProductStatus.WANT)
        val state = runBlocking { withTimeout(10_000) { viewModel().uiState.first { it.history is HistoryUi.Loaded } } }
        val history = state.history as HistoryUi.Loaded
        assertEquals(8_999L, history.min90Cents)
        assertEquals(LocalDate.of(2026, 12, 1) to 9_800L, history.points.last())
        assertNull(state.problem)
    }

    @Test
    fun withoutAConnectionTheHistoryIsUnavailableAndTheCopyStays() {
        seed(ProductStatus.WANT)
        val state = runBlocking {
            withTimeout(10_000) { viewModel(connected = false).uiState.first { it.history == HistoryUi.Unavailable } }
        }
        assertEquals("Teclado Exemplo K1", state.name)
        assertEquals(1, state.offers.size)
    }

    @Test
    fun markingAsBoughtTellsTheServerThenLinksTheDebit() {
        seed(ProductStatus.WANT)
        runBlocking {
            db.importDao().insert(
                ImportEntity(
                    fileName = "extrato.xlsx", importedAt = 1, read = 1, added = 1, duplicates = 0, invalid = 0,
                    fromDate = LocalDate.of(2026, 11, 30), toDate = LocalDate.of(2026, 11, 30), account = Account.CHECKING,
                ),
            )
            db.transactionDao().insertAll(
                listOf(
                    testTransaction(
                        description = "COMPRA LOJA EXEMPLO", amountCents = -9_800, bookingDate = LocalDate.of(2026, 11, 30),
                        merchant = "LOJA EXEMPLO",
                    ).copy(id = 7),
                ),
            )
        }
        val vm = viewModel()
        runBlocking { vm.markBoughtNow() }

        val patch = requests.indexOf("PATCH /api/v1/products/1")
        assertTrue(patch >= 0, requests.toString())
        assertTrue(bodies[patch].contains("\"status\":\"BOUGHT\""), bodies[patch])
        val state = runBlocking { withTimeout(10_000) { vm.uiState.first { it.purchase != null } } }
        assertEquals(ProductStatus.BOUGHT, state.status)
        assertEquals(PurchaseUi(7, 9_800, LocalDate.of(2026, 11, 30)), state.purchase)
    }

    @Test
    fun aServerAnswerIsShownAsANoticeOnce() {
        seed(ProductStatus.WANT)
        val vm = viewModel()
        vm.actions.confirm(2)
        // The action runs on the main looper; let it go on until the server's answer is in.
        val state = runBlocking {
            withTimeout(10_000) {
                var s = vm.uiState.first()
                while (s.notice == null) {
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                    kotlinx.coroutines.delay(20)
                    s = vm.uiState.first()
                }
                s
            }
        }
        assertEquals("não existe", state.notice?.text)
        vm.actions.noticeShown()
        assertNull(runBlocking { vm.uiState.first() }.notice)
    }

    @Test
    fun aStoreLinkTheServerRefusesIsTheSheetsToShowNotANotice() {
        seed(ProductStatus.WANT)
        val vm = viewModel()
        val result = runBlocking { vm.actions.addOffer("https://loja-exemplo.pt/p/2") }
        assertEquals("não existe", result.exceptionOrNull()?.message)
        assertNull(runBlocking { vm.uiState.first() }.notice)
    }
}
