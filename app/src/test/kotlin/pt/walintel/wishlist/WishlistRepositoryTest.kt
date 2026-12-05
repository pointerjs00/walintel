package pt.walintel.wishlist

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.walintel.core.wishlist.NewListRequest
import pt.walintel.core.wishlist.PhoneReadRequest
import pt.walintel.core.wishlist.phoneSearchQuery
import pt.walintel.data.ServerConfig
import pt.walintel.data.SettingsRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.db.WalIntelDatabase
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class WishlistRepositoryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private lateinit var db: WalIntelDatabase

    @Before
    fun setUp() {
        server.start()
        db = TestDatabase.create()
    }

    @After
    fun tearDown() {
        db.close()
        server.shutdown()
    }

    private fun TestScope.settings() =
        SettingsRepository(PreferenceDataStoreFactory.create(scope = backgroundScope) { File(tmp.root, "settings.preferences_pb") })

    private fun TestScope.repository(settings: SettingsRepository = settings()) = WishlistRepository(
        WishlistApi(OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build()),
        db.wishlistDao(),
        settings,
        TestClock,
    )

    private fun config() = ServerConfig(server.url("/").toString().trimEnd('/'), "codigo-exemplo")

    private fun json(code: Int, body: String) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun product(id: Int, name: String) =
        """{"id":$id,"listId":1,"name":"$name","brand":null,"ean":null,"mpn":null,"imageUrl":null,"notes":null,"priority":0,
        "targetPriceCents":null,"status":"WANT","statusChangedAt":1,"createdAt":1,"discovery":"DONE"}"""

    private fun offer(id: Int, productId: Int, price: Long) =
        """{"id":$id,"productId":$productId,"url":"https://loja.exemplo/$id","store":"Loja Exemplo","priceCents":$price,
        "previousPriceCents":null,"shippingCents":null,"currency":"EUR","available":true,"variant":null,
        "state":"CONFIRMED","source":"ORIGIN","mode":"HTTP","lastReadAt":1,"lastSuccessAt":1,"lastError":null}"""

    private fun wishlist(vararg products: Pair<Int, String>, offerPrice: Long = 4990) =
        """{"lists":[{"id":1,"name":"Casa","icon":"home","color":3,"position":0}],
        "products":[${products.joinToString(",") { product(it.first, it.second) }}],
        "offers":[${products.joinToString(",") { offer(it.first * 10, it.first, offerPrice) }}]}"""

    @Test
    fun withoutAServerTheStateIsNotConfigured() = runTest {
        val repo = repository()
        val state = repo.state.first()
        assertFalse(state.configured)
        assertTrue(state.lists.isEmpty())
        assertNull(state.problem)
        assertTrue(repo.sync().isSuccess)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun readsAndWritesWithoutAServerFailWithNotConfiguredAndSetNoProblem() = runTest {
        val repo = repository()
        assertIs<ApiError.NotConfigured>(repo.history(1).exceptionOrNull())
        assertIs<ApiError.NotConfigured>(repo.createList(NewListRequest("Casa", "home", 3)).exceptionOrNull())
        assertIs<ApiError.NotConfigured>(repo.refresh(1).exceptionOrNull())
        assertNull(repo.state.first().problem)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun syncReplacesEverything() = runTest {
        val settings = settings()
        settings.setWishlistServer(config())
        val repo = repository(settings)
        server.enqueue(json(200, wishlist(1 to "Teclado Exemplo K1", 2 to "Rato Exemplo R2")))
        assertTrue(repo.sync().isSuccess)
        assertEquals(listOf("Teclado Exemplo K1", "Rato Exemplo R2"), repo.state.first().products.map { it.name })

        server.enqueue(json(200, wishlist(2 to "Rato Exemplo R2", offerPrice = 3500)))
        assertTrue(repo.sync().isSuccess)
        val state = repo.state.first()
        assertTrue(state.configured)
        assertEquals(listOf(2L), state.products.map { it.id })
        assertEquals(listOf(3500L), state.offers.map { it.priceCents })
        assertEquals(TestClock.millis(), state.syncedAt)
        assertNull(state.problem)
        assertEquals("Bearer codigo-exemplo", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun aNetworkFailureKeepsTheCopyAndReportsUnreachable() = runTest {
        val settings = settings()
        settings.setWishlistServer(config())
        val repo = repository(settings)
        server.enqueue(json(200, wishlist(1 to "Teclado Exemplo K1")))
        repo.sync()

        server.shutdown()
        val result = repo.sync()
        assertIs<ApiError.Unreachable>(result.exceptionOrNull())
        val state = repo.state.first()
        assertIs<ApiError.Unreachable>(state.problem)
        assertEquals(listOf("Teclado Exemplo K1"), state.products.map { it.name })
        assertEquals(TestClock.millis(), state.syncedAt)
    }

    @Test
    fun aWrongTokenKeepsTheCopyAndReportsUnauthorizedUntilTheNextGoodSync() = runTest {
        val settings = settings()
        settings.setWishlistServer(config())
        val repo = repository(settings)
        server.enqueue(json(200, wishlist(1 to "Teclado Exemplo K1")))
        repo.sync()
        server.enqueue(json(401, """{"error":"não autorizado"}"""))
        assertIs<ApiError.Unauthorized>(repo.sync().exceptionOrNull())
        assertIs<ApiError.Unauthorized>(repo.state.first().problem)
        assertEquals(1, repo.state.first().products.size)

        server.enqueue(json(200, wishlist(1 to "Teclado Exemplo K1")))
        repo.sync()
        assertNull(repo.state.first().problem)
    }

    @Test
    fun aWriteGoesToTheServerThenSyncs() = runTest {
        val settings = settings()
        settings.setWishlistServer(config())
        val repo = repository(settings)
        server.enqueue(json(201, """{"id":1,"name":"Casa","icon":"home","color":3,"position":0}"""))
        server.enqueue(json(200, wishlist()))
        val list = repo.createList(NewListRequest("Casa", "home", 3)).getOrThrow()
        assertEquals(1L, list.id)
        assertEquals("POST", server.takeRequest().method)
        assertEquals("/api/v1/wishlist", server.takeRequest().path)
        assertEquals(listOf("Casa"), repo.state.first().lists.map { it.name })
    }

    @Test
    fun aRejectedWriteKeepsTheServersTextAndIsNotAConnectionProblem() = runTest {
        val settings = settings()
        settings.setWishlistServer(config())
        val repo = repository(settings)
        server.enqueue(json(409, """{"error":"Esta loja já está neste produto"}"""))
        val e = repo.addOffer(1, "https://loja.exemplo/1").exceptionOrNull()
        assertIs<ApiError.Http>(e)
        assertEquals("Esta loja já está neste produto", e.message)
        assertNull(repo.state.first().problem)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aSlowSearchOrStoreLinkFailsAloneAndIsNotAConnectionProblem() = runTest {
        val settings = settings()
        settings.setWishlistServer(config())
        val repo = WishlistRepository(
            WishlistApi(OkHttpClient.Builder().readTimeout(1, TimeUnit.SECONDS).build(), WishlistJson, slowCallMillis = 4_000),
            db.wishlistDao(),
            settings,
            TestClock,
        )
        // A search may take longer than an ordinary call.
        server.enqueue(json(200, "[]").setHeadersDelay(2, TimeUnit.SECONDS))
        assertEquals(emptyList(), repo.search("teclado").getOrThrow())
        // No answer within its own time: only this call fails, the state stays.
        server.enqueue(json(200, "[]").setHeadersDelay(6, TimeUnit.SECONDS))
        assertIs<ApiError.Slow>(repo.search("teclado").exceptionOrNull())
        server.enqueue(json(200, "{}").setHeadersDelay(6, TimeUnit.SECONDS))
        assertIs<ApiError.Slow>(repo.addOffer(1, "https://loja.exemplo/1").exceptionOrNull())
        assertNull(repo.state.first().problem)
        // The same wait on an ordinary call is the connection's problem.
        server.enqueue(json(200, "{}").setHeadersDelay(2, TimeUnit.SECONDS))
        assertIs<ApiError.Unreachable>(repo.history(1).exceptionOrNull())
        assertIs<ApiError.Unreachable>(repo.state.first().problem)
    }

    @Test
    fun aSearchNoStoreAnsweredShowsTheServersText() = runTest {
        val settings = settings()
        settings.setWishlistServer(config())
        val repo = repository(settings)
        server.enqueue(json(502, """{"error":"Não consegui pesquisar nas lojas"}"""))
        val e = repo.search("teclado").exceptionOrNull()
        assertIs<ApiError.Http>(e)
        assertEquals("Não consegui pesquisar nas lojas", e.message)
        assertNull(repo.state.first().problem)
    }

    @Test
    fun testConnectionChecksTheVersionThenTheToken() = runTest {
        val repo = repository()
        server.enqueue(json(200, """{"version":"0.6.0","apiVersion":3}"""))
        server.enqueue(json(200, wishlist()))
        assertEquals("0.6.0", repo.testConnection(config()).getOrThrow().version)

        server.enqueue(json(200, """{"version":"0.6.0","apiVersion":3}"""))
        server.enqueue(json(401, """{"error":"não autorizado"}"""))
        assertIs<ApiError.Unauthorized>(repo.testConnection(config()).exceptionOrNull())

        server.enqueue(json(200, """{"version":"1.0.0","apiVersion":4}"""))
        assertIs<ApiError.Incompatible>(repo.testConnection(config()).exceptionOrNull())
        assertEquals(5, server.requestCount)
    }

    @Test
    fun checkServerAsksTheSavedServersVersion() = runTest {
        val settings = settings()
        val repo = repository(settings)
        assertIs<ApiError.NotConfigured>(repo.checkServer().exceptionOrNull())
        assertEquals(0, server.requestCount)

        settings.setWishlistServer(config())
        server.enqueue(json(200, """{"version":"0.7.0","apiVersion":3}"""))
        assertEquals("0.7.0", repo.checkServer().getOrThrow().version)
        server.enqueue(json(200, """{"version":"0.6.0","apiVersion":1}"""))
        assertIs<ApiError.Incompatible>(repo.checkServer().exceptionOrNull())
    }

    private val info = """{"version":"0.6.0","apiVersion":3}"""

    @Test
    fun connectSavesAndSyncsOnlyWhenTheTestPasses() = runTest {
        val settings = settings()
        val repo = repository(settings)
        server.enqueue(json(200, info))
        server.enqueue(json(401, """{"error":"não autorizado"}"""))
        assertIs<ApiError.Unauthorized>(repo.connect(config()).exceptionOrNull())
        assertNull(settings.wishlistServer.first())
        assertEquals(2, server.requestCount)

        server.enqueue(json(200, info))
        server.enqueue(json(200, wishlist(1 to "Teclado Exemplo K1")))
        server.enqueue(json(200, wishlist(1 to "Teclado Exemplo K1")))
        assertEquals("0.6.0", repo.connect(config()).getOrThrow().version)
        assertEquals(config(), settings.wishlistServer.first())
        assertEquals(listOf("Teclado Exemplo K1"), repo.state.first().products.map { it.name })
    }

    @Test
    fun connectingToAnotherServerStartsFromAnEmptyCopy() = runTest {
        val settings = settings()
        settings.setWishlistServer(config())
        val repo = repository(settings)
        server.enqueue(json(200, wishlist(1 to "Teclado Exemplo K1")))
        repo.sync()
        settings.setWishlistEventCursor(7)

        val other = ServerConfig(config().url + "/outro", "codigo-exemplo")
        server.enqueue(json(200, info))
        server.enqueue(json(200, wishlist()))
        server.enqueue(json(500, """{"error":"falhou"}"""))
        assertTrue(repo.connect(other).isSuccess)
        val state = repo.state.first()
        assertTrue(state.products.isEmpty())
        assertNull(state.syncedAt)
        assertNull(settings.wishlistEventCursor.first())
        assertEquals(other, settings.wishlistServer.first())
    }

    @Test
    fun connectingToTheSameServerKeepsTheCopyAndTheCursor() = runTest {
        val settings = settings()
        settings.setWishlistServer(config())
        val repo = repository(settings)
        server.enqueue(json(200, wishlist(1 to "Teclado Exemplo K1")))
        repo.sync()
        settings.setWishlistEventCursor(7)

        server.enqueue(json(200, info))
        server.enqueue(json(200, wishlist(1 to "Teclado Exemplo K1")))
        server.enqueue(json(500, """{"error":"falhou"}"""))
        assertTrue(repo.connect(ServerConfig(config().url, "outro-codigo")).isSuccess)
        assertEquals(7L, settings.wishlistEventCursor.first())
        assertEquals(1, repo.state.first().products.size)
        assertEquals("outro-codigo", settings.wishlistServer.first()?.token)
    }

    @Test
    fun disconnectResetsTheWidgetToZero() = runTest {
        val settings = settings()
        settings.setWishlistServer(config())
        val told = mutableListOf<Int>()
        val repo = WishlistRepository(
            WishlistApi(OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build()),
            db.wishlistDao(),
            settings,
            TestClock,
            onPhoneDue = { told += it },
        )
        repo.disconnect()
        assertEquals(listOf(0), told)
    }

    @Test
    fun disconnectForgetsTheServerTheCopyTheCursorAndTheSyncTime() = runTest {
        val settings = settings()
        settings.setWishlistServer(config())
        val repo = repository(settings)
        server.enqueue(json(200, wishlist(1 to "Teclado Exemplo K1")))
        repo.sync()
        settings.setWishlistEventCursor(7)
        server.shutdown()
        repo.sync()

        repo.disconnect()
        val state = repo.state.first()
        assertFalse(state.configured)
        assertTrue(state.lists.isEmpty() && state.products.isEmpty() && state.offers.isEmpty())
        assertNull(state.syncedAt)
        assertNull(state.problem)
        assertNull(settings.wishlistServer.first())
        assertNull(settings.wishlistEventCursor.first())
    }

    // ---------- phone reads ----------

    private val day = 24 * 3_600_000L

    private fun phoneProduct(id: Int, name: String, status: String = "WANT") =
        """{"id":$id,"listId":1,"name":"$name","brand":null,"ean":null,"mpn":null,"imageUrl":null,"notes":null,"priority":0,
        "targetPriceCents":null,"status":"$status","statusChangedAt":1,"createdAt":1,"discovery":"DONE"}"""

    private fun phoneOffer(
        id: Int, productId: Int, store: String, url: String, mode: String, lastSuccessAt: Long?,
        state: String = "CONFIRMED", lastError: String? = null, price: Long = 4990,
    ) = """{"id":$id,"productId":$productId,"url":"$url","store":"$store","priceCents":$price,
        "previousPriceCents":null,"shippingCents":null,"currency":"EUR","available":true,"variant":null,
        "state":"$state","source":"ORIGIN","mode":"$mode","lastReadAt":1,"lastSuccessAt":${lastSuccessAt ?: "null"},
        "lastError":${lastError?.let { "\"$it\"" } ?: "null"}}"""

    private suspend fun TestScope.phoneRepo(): WishlistRepository {
        val settings = settings()
        settings.setWishlistServer(config())
        val repo = repository(settings)
        val now = TestClock.millis()
        // 10: PHONE, expired; 11: PHONE, fresh; 12: HTTP failing; 13: rejected; 14: HTTP fine
        val offers = listOf(
            phoneOffer(10, 1, "Zeta Loja", "https://www.lojaexemplo.pt/teclado-k1", "PHONE", now - 4 * day),
            phoneOffer(11, 1, "Alfa Loja", "https://alfa.exemplo/k1", "PHONE", now - day),
            phoneOffer(12, 2, "Alfa Loja", "https://alfa.exemplo/r2", "HTTP", now - 2 * day, lastError = "bloqueado"),
            phoneOffer(13, 2, "Beta Loja", "https://beta.exemplo/r2", "PHONE", null, state = "REJECTED"),
            phoneOffer(14, 2, "Beta Loja", "https://beta.exemplo/r3", "HTTP", now - day),
        )
        server.enqueue(
            json(
                200,
                """{"lists":[{"id":1,"name":"Casa","icon":"home","color":3,"position":0}],
                "products":[${phoneProduct(1, "Teclado Exemplo K1")},${phoneProduct(2, "Rato Exemplo R2")}],
                "offers":[${offers.joinToString(",")}]}""",
            ),
        )
        repo.sync()
        return repo
    }

    @Test
    fun phoneReadWritesTheReturnedOfferToTheCopy() = runTest {
        val repo = phoneRepo()
        val now = TestClock.millis()
        server.enqueue(json(200, phoneOffer(10, 1, "Zeta Loja", "https://www.lojaexemplo.pt/teclado-k1", "PHONE", now, price = 3990)))
        server.enqueue(json(500, """{"error":"x"}"""))
        val result = repo.phoneRead(10, PhoneReadRequest("https://www.lojaexemplo.pt/teclado-k1", 3990))
        assertTrue(result.isSuccess)
        server.takeRequest()
        assertEquals("/api/v1/offers/10/phone-read", server.takeRequest().path)
        val copy = db.wishlistDao().offersOf(1).first { it.id == 10L }
        assertEquals(3990L, copy.priceCents)
        assertEquals(now, copy.lastSuccessAt)
    }

    @Test
    fun observePhoneDueListsOnlyTheDueOnesByStoreThenProduct() = runTest {
        val repo = phoneRepo()
        val due = repo.observePhoneDue { TestClock.millis() }.first()
        assertEquals(listOf(12L, 10L), due.map { it.offerId })
        assertEquals(listOf("Alfa Loja", "Zeta Loja"), due.map { it.store })
        assertEquals("Teclado Exemplo K1", due.last().productName)
        assertEquals(1L, due.last().productId)
        assertEquals("https://www.lojaexemplo.pt/teclado-k1", due.last().url)
    }

    @Test
    fun phoneTargetsEmptyMeansAllDueAndSkipsRejectedOrMissing() = runTest {
        val repo = phoneRepo()
        assertEquals(listOf(12L, 10L), repo.phoneTargets(emptyList()).map { it.offerId })
        assertEquals(listOf(11L), repo.phoneTargets(listOf(11, 13, 99)).map { it.offerId })
    }

    @Test
    fun offerForUrlMatchesTheCanonicalUrlOfANonRejectedOffer() = runTest {
        val repo = phoneRepo()
        assertEquals(10L, repo.offerForUrl("https://www.lojaexemplo.pt/teclado-k1?utm_source=x")?.id)
        assertNull(repo.offerForUrl("https://beta.exemplo/r2"))
        assertNull(repo.offerForUrl("https://www.lojaexemplo.pt/outro"))
    }

    @Test
    fun theSettingsForThePhoneReminder() = runTest {
        val settings = settings()
        assertTrue(settings.wishlistPhoneReminder.first())
        settings.setWishlistPhoneReminder(false)
        assertFalse(settings.wishlistPhoneReminder.first())
        assertNull(settings.wishlistPhoneRemindedAt.first())
        settings.setWishlistPhoneRemindedAt(123L)
        assertEquals(123L, settings.wishlistPhoneRemindedAt.first())
    }

    private suspend fun TestScope.searchRepo(vararg stores: Pair<String, String>): WishlistRepository {
        val settings = settings()
        settings.setWishlistServer(config())
        val repo = repository(settings)
        val offers = stores.mapIndexed { i, (store, state) ->
            phoneOffer(20 + i, 1, store, "https://exemplo.pt/$i", "HTTP", 1, state = state)
        }
        server.enqueue(
            json(
                200,
                """{"lists":[{"id":1,"name":"Casa","icon":"home","color":3,"position":0}],
                "products":[${phoneProduct(1, "Teclado Exemplo K1")}],"offers":[${offers.joinToString(",")}]}""",
            ),
        )
        repo.sync()
        return repo
    }

    @Test
    fun addPhoneOfferWritesTheOfferToTheCopy() = runTest {
        val repo = searchRepo()
        val now = TestClock.millis()
        server.enqueue(json(201, phoneOffer(30, 1, "Darty", "https://www.darty.pt/k1", "PHONE", now, price = 3990)))
        server.enqueue(json(500, """{"error":"x"}"""))
        val result = repo.addPhoneOffer(1, PhoneReadRequest("https://www.darty.pt/k1", 3990))
        assertTrue(result.isSuccess)
        server.takeRequest()
        assertEquals("/api/v1/products/1/offers/phone", server.takeRequest().path)
        val copy = db.wishlistDao().offersOf(1).first { it.id == 30L }
        assertEquals(3990L, copy.priceCents)
    }

    @Test
    fun phoneSearchTargetListsStoresWithoutALiveOffer() = runTest {
        val repo = searchRepo("FNAC" to "CONFIRMED", "Worten" to "REJECTED")
        val target = repo.phoneSearchTarget(1)!!
        assertEquals(listOf("Worten", "Darty", "PCDiga"), target.stores)
        assertEquals("Teclado Exemplo K1", target.productName)
        assertEquals(phoneSearchQuery("Teclado Exemplo K1", null), target.query)
        assertEquals(1L, target.productId)
        assertEquals(listOf("Worten", "Darty", "PCDiga"), repo.observePhoneSearchStores(1).first())
    }

    @Test
    fun phoneSearchTargetIsEmptyWithAllFourAndNullWithoutTheProduct() = runTest {
        val repo = searchRepo("Worten" to "CONFIRMED", "FNAC" to "PROPOSED", "Darty" to "CONFIRMED", "PCDiga" to "CONFIRMED")
        assertEquals(emptyList(), repo.phoneSearchTarget(1)!!.stores)
        assertEquals(emptyList(), repo.observePhoneSearchStores(1).first())
        assertNull(repo.phoneSearchTarget(99))
    }
}
