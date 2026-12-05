package pt.walintel.wishlist

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test
import pt.walintel.core.wishlist.*
import pt.walintel.data.ServerConfig
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WishlistApiTest {
    private val server = MockWebServer()
    private val api = WishlistApi(
        OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build(),
    )
    private lateinit var config: ServerConfig

    @Before
    fun setUp() {
        server.start()
        config = ServerConfig(server.url("/").toString().trimEnd('/'), "codigo-exemplo")
    }

    @After
    fun tearDown() = server.shutdown()

    private fun json(code: Int, body: String) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private val emptyWishlist = """{"lists":[],"products":[],"offers":[]}"""

    private val offer = """{"id":4,"productId":2,"url":"https://loja.exemplo/k1","store":"Loja Exemplo","priceCents":4990,
        "previousPriceCents":null,"shippingCents":null,"currency":"EUR","available":true,"variant":null,
        "state":"CONFIRMED","source":"ORIGIN","mode":"HTTP","lastReadAt":1,"lastSuccessAt":1,"lastError":null,"novo":1}"""

    @Test
    fun theBearerTokenIsSentOnEveryRouteButInfo() = runTest {
        server.enqueue(json(200, emptyWishlist))
        server.enqueue(json(200, """{"version":"0.6.0","apiVersion":3}"""))
        api.wishlist(config)
        api.info(config)
        val first = server.takeRequest()
        assertEquals("/api/v1/wishlist", first.path)
        assertEquals("Bearer codigo-exemplo", first.getHeader("Authorization"))
        val second = server.takeRequest()
        assertEquals("/api/v1/info", second.path)
        assertNull(second.getHeader("Authorization"))
    }

    @Test
    fun aWishlistIsDecodedIgnoringUnknownFields() = runTest {
        server.enqueue(
            json(
                200,
                """{"lists":[{"id":1,"name":"Casa","icon":"home","color":3,"position":0,"extra":true}],"products":[],"offers":[$offer]}""",
            ),
        )
        val w = api.wishlist(config)
        assertEquals("Casa", w.lists.single().name)
        assertEquals(4990L, w.offers.single().priceCents)
    }

    @Test
    fun a401IsUnauthorized() = runTest {
        server.enqueue(json(401, """{"error":"não autorizado"}"""))
        assertFailsWith<ApiError.Unauthorized> { api.wishlist(config) }
    }

    @Test
    fun aRefusedConnectionIsUnreachable() = runTest {
        server.shutdown()
        assertFailsWith<ApiError.Unreachable> { api.wishlist(config) }
    }

    @Test
    fun aDifferentApiVersionIsIncompatible() = runTest {
        server.enqueue(json(200, """{"version":"0.9.0","apiVersion":4}"""))
        val e = assertFailsWith<ApiError.Incompatible> { api.info(config) }
        assertEquals("0.9.0", e.serverVersion)
    }

    @Test
    fun anUnreadableAnswerIsIncompatible() = runTest {
        server.enqueue(json(200, """{"lists":"?"}"""))
        assertFailsWith<ApiError.Incompatible> { api.wishlist(config) }
    }

    @Test
    fun otherErrorsCarryTheServersText() = runTest {
        server.enqueue(json(409, """{"error":"Esta loja já está neste produto"}"""))
        val e = assertFailsWith<ApiError.Http> { api.addOffer(config, 2, "https://loja.exemplo/k1") }
        assertEquals(409, e.code)
        assertEquals("Esta loja já está neste produto", e.message)
        val sent = server.takeRequest()
        assertEquals("POST", sent.method)
        assertEquals("/api/v1/products/2/offers", sent.path)
        assertTrue(sent.getHeader("Content-Type")!!.startsWith("application/json"))
        assertTrue(sent.body.readUtf8().contains("https://loja.exemplo/k1"))
    }

    @Test
    fun successCodes201202And204AreAccepted() = runTest {
        server.enqueue(json(201, """{"id":1,"name":"Casa","icon":"home","color":3,"position":0}"""))
        server.enqueue(json(201, offer))
        server.enqueue(MockResponse().setResponseCode(202))
        server.enqueue(MockResponse().setResponseCode(204))
        assertEquals(1L, api.createList(config, NewListRequest("Casa", "home", 3)).id)
        assertEquals(4L, api.addOffer(config, 2, "https://loja.exemplo/k1").id)
        api.refresh(config, 2)
        api.deleteProduct(config, 2)
        server.takeRequest()
        server.takeRequest()
        val refresh = server.takeRequest()
        assertEquals("POST", refresh.method)
        assertEquals("/api/v1/products/2/refresh", refresh.path)
        val delete = server.takeRequest()
        assertEquals("DELETE", delete.method)
        assertEquals("/api/v1/products/2", delete.path)
    }

    @Test
    fun aProductIsCreatedFrom202AndQueriesAreEncoded() = runTest {
        server.enqueue(
            json(
                202,
                """{"id":2,"listId":1,"name":"Teclado Exemplo K1","brand":null,"ean":null,"mpn":null,"imageUrl":null,
                "notes":null,"priority":0,"targetPriceCents":null,"status":"WANT","statusChangedAt":1,"createdAt":1,
                "discovery":"RUNNING"}""",
            ),
        )
        server.enqueue(json(200, """[{"title":"Teclado Exemplo K1","imageUrl":null,"priceCents":4990,"url":"https://loja.exemplo/k1"}]"""))
        val product = api.addProduct(config, AddProductRequest(1, "https://loja.exemplo/k1"))
        assertEquals(DiscoveryState.RUNNING, product.discovery)
        assertEquals(1, api.search(config, "teclado k1 & co").size)
        server.takeRequest()
        assertEquals("/api/v1/search?q=teclado%20k1%20%26%20co", server.takeRequest().path)
    }

    @Test
    fun phoneReadPostsTheReadAndDecodesTheOffer() = runTest {
        server.enqueue(json(200, offer))
        val result = api.phoneRead(
            config, 4,
            PhoneReadRequest("https://www.lojaexemplo.pt/teclado-k1", 4990, currency = "EUR", available = true, name = "Teclado Exemplo K1"),
        )
        assertEquals(4990L, result.priceCents)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/offers/4/phone-read", request.path)
        assertEquals("Bearer codigo-exemplo", request.getHeader("Authorization"))
        val body = WishlistJson.decodeFromString<PhoneReadRequest>(request.body.readUtf8())
        assertEquals("https://www.lojaexemplo.pt/teclado-k1", body.finalUrl)
        assertEquals(4990L, body.priceCents)
        assertEquals("Teclado Exemplo K1", body.name)
    }

    @Test
    fun phoneRead422IsAnHttpErrorWithTheServersText() = runTest {
        server.enqueue(json(422, """{"error":"Esta página é de outro produto"}"""))
        val e = assertFailsWith<ApiError.Http> { api.phoneRead(config, 4, PhoneReadRequest("https://www.lojaexemplo.pt/x", 100)) }
        assertEquals(422, e.code)
        assertEquals("Esta página é de outro produto", e.message)
    }

    @Test
    fun addPhoneOfferPosts201And200AsAnOffer() = runTest {
        server.enqueue(json(201, offer))
        server.enqueue(json(200, offer))
        val request = PhoneReadRequest("https://www.lojaexemplo.pt/teclado-k1", 4990, name = "Teclado Exemplo K1")
        assertEquals(4L, api.addPhoneOffer(config, 2, request).id)
        assertEquals(4L, api.addPhoneOffer(config, 2, request).id)
        val sent = server.takeRequest()
        assertEquals("POST", sent.method)
        assertEquals("/api/v1/products/2/offers/phone", sent.path)
        assertEquals("Bearer codigo-exemplo", sent.getHeader("Authorization"))
        assertEquals(4990L, WishlistJson.decodeFromString<PhoneReadRequest>(sent.body.readUtf8()).priceCents)
    }

    @Test
    fun addPhoneOffer422And409AreHttpErrorsWithTheServersText() = runTest {
        server.enqueue(json(422, """{"error":"Esta página é de outro produto"}"""))
        server.enqueue(json(409, """{"error":"Já disseste que esta oferta não é o mesmo produto"}"""))
        val request = PhoneReadRequest("https://www.lojaexemplo.pt/x", 100)
        val e = assertFailsWith<ApiError.Http> { api.addPhoneOffer(config, 2, request) }
        assertEquals(422, e.code)
        assertEquals("Esta página é de outro produto", e.message)
        val c = assertFailsWith<ApiError.Http> { api.addPhoneOffer(config, 2, request) }
        assertEquals(409, c.code)
        assertEquals("Já disseste que esta oferta não é o mesmo produto", c.message)
    }
}
