package pt.walintel.ui.wishlist

import android.app.Application
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
import pt.walintel.core.wishlist.ReadMode
import pt.walintel.data.ServerConfig
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.db.WishListEntity
import pt.walintel.data.own
import pt.walintel.update.memorySettings
import pt.walintel.wishlist.WishlistApi
import pt.walintel.wishlist.WishlistRepository
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the add flow sends to the server, in order. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class WishlistViewModelTest {
    private val server = MockWebServer()
    private val requests = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val bodies = java.util.concurrent.CopyOnWriteArrayList<String>()
    private lateinit var db: WalIntelDatabase
    private val store = ViewModelStore()
    private val token = "codigo-de-teste"

    private fun json(code: Int, body: String) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += "${request.method} ${request.path}"
                bodies += request.body.readUtf8()
                return when ("${request.method} ${request.path}") {
                    "POST /api/v1/lists" -> json(201, """{"id":7,"name":"Wishlist","icon":"favorite","color":1,"position":0}""")
                    "POST /api/v1/products" -> json(
                        202,
                        """{"id":9,"listId":7,"name":"Teclado Exemplo K1","brand":null,"ean":null,"mpn":null,"imageUrl":null,
                        "notes":null,"priority":0,"targetPriceCents":null,"status":"WANT","statusChangedAt":1,"createdAt":1,"discovery":"RUNNING"}""",
                    )
                    "GET /api/v1/wishlist" -> json(200, """{"lists":[],"products":[],"offers":[]}""")
                    else -> json(404, """{"error":"não existe"}""")
                }
            }
        }
        server.start()
        db = TestDatabase.create()
    }

    @After
    fun tearDown() {
        closeAfterViewModels(db, store)
        server.shutdown()
    }

    private fun viewModel(): WishlistViewModel {
        val settings = memorySettings()
        runBlocking { settings.setWishlistServer(ServerConfig(server.url("/").toString().trimEnd('/'), token)) }
        val repository = WishlistRepository(WishlistApi(OkHttpClient()), db.wishlistDao(), settings, TestClock)
        return store.own(WishlistViewModel(repository, TestClock))
    }

    @Test
    fun addingWithNoListMakesTheFirstOneThenAddsTheLinkToIt() {
        val result = runBlocking { viewModel().addProduct(null, "https://loja-exemplo.pt/p/1") }
        assertTrue(result.isSuccess)
        val writes = requests.filter { it.startsWith("POST") }
        assertEquals(listOf("POST /api/v1/lists", "POST /api/v1/products"), writes)
        val list = bodies[requests.indexOf("POST /api/v1/lists")]
        assertTrue(list.contains("\"name\":\"Wishlist\"") && list.contains("\"icon\":\"favorite\""), list)
        val product = bodies[requests.indexOf("POST /api/v1/products")]
        assertTrue(product.contains("\"listId\":7") && product.contains("https://loja-exemplo.pt/p/1"), product)
    }

    @Test
    fun aRetryReusesTheWishlistListAFailedAttemptMade() {
        // The list exists in the copy (made by an earlier attempt whose add failed).
        runBlocking {
            db.wishlistDao().replaceAll(listOf(WishListEntity(7, "Wishlist", "favorite", 1, 0)), emptyList(), emptyList())
        }
        val result = runBlocking { viewModel().addProduct(null, "https://loja-exemplo.pt/p/1") }
        assertTrue(result.isSuccess)
        assertEquals(listOf("POST /api/v1/products"), requests.filter { it.startsWith("POST") })
        val product = bodies[requests.indexOf("POST /api/v1/products")]
        assertTrue(product.contains("\"listId\":7"), product)
    }

    @Test
    fun theStateListsTheOffersWaitingForAPhoneRead() {
        runBlocking {
            db.wishlistDao().replaceAll(
                listOf(WishListEntity(1, "Computador", "favorite", 1, 0)),
                listOf(wishProduct(1, 1, "Teclado Exemplo K1")),
                listOf(
                    wishOffer(1, 1, "Loja Exemplo", 12_999, readAt = Now - 2 * 86_400_000L).copy(lastError = "sem preço"),
                    wishOffer(2, 1, "Outra Loja Exemplo", 13_500),
                ),
            )
        }
        val vm = viewModel()
        // The state is shared on the main dispatcher, so the main looper is pumped while waiting.
        val latest = java.util.concurrent.atomic.AtomicReference(WishlistUiState())
        val job = kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.Default) { vm.state.collect { latest.set(it) } }
        val deadline = System.currentTimeMillis() + 5_000
        while (latest.get().phoneDueIds.isEmpty() && System.currentTimeMillis() < deadline) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        job.cancel()
        assertEquals(listOf(1L), latest.get().phoneDueIds)
    }

    @Test
    fun aSharedLinkIsMatchedToAnExistingOffer() {
        runBlocking {
            db.wishlistDao().replaceAll(
                listOf(WishListEntity(1, "Computador", "favorite", 1, 0)),
                listOf(wishProduct(1, 1, "Teclado Exemplo K1")),
                listOf(wishOffer(4, 1, "Loja Exemplo", 12_999)),
            )
        }
        val vm = viewModel()
        // Read well by the server: the link opens the product, it is not turned into a phone offer.
        assertEquals(SharedLink.Product(1L), runBlocking { vm.sharedLink("https://loja-exemplo.pt/p/4") })
        assertEquals(null, runBlocking { vm.sharedLink("https://loja-exemplo.pt/p/outro") })
    }

    @Test
    fun aSharedLinkGoesToTheUpdateScreenOnlyWhenTheOfferNeedsThePhone() {
        runBlocking {
            db.wishlistDao().replaceAll(
                listOf(WishListEntity(1, "Computador", "favorite", 1, 0)),
                listOf(wishProduct(1, 1, "Teclado Exemplo K1"), wishProduct(2, 1, "Rato Exemplo M2")),
                listOf(
                    wishOffer(4, 1, "Loja Exemplo", 12_999).copy(mode = ReadMode.PHONE),
                    wishOffer(5, 2, "Outra Loja Exemplo", 5_999).copy(lastError = "403"),
                    wishOffer(6, 2, "Terceira Loja Exemplo", 6_499),
                ),
            )
        }
        val vm = viewModel()
        assertEquals(SharedLink.PhoneRead(4L), runBlocking { vm.sharedLink("https://loja-exemplo.pt/p/4") })
        assertEquals(SharedLink.PhoneRead(5L), runBlocking { vm.sharedLink("https://loja-exemplo.pt/p/5") })
        assertEquals(SharedLink.Product(2L), runBlocking { vm.sharedLink("https://loja-exemplo.pt/p/6") })
    }

    @Test
    fun addingToAListMakesNoNewList() {
        runBlocking { viewModel().addProduct(3, "https://loja-exemplo.pt/p/1") }
        assertEquals(listOf("POST /api/v1/products"), requests.filter { it.startsWith("POST") })
    }
}
