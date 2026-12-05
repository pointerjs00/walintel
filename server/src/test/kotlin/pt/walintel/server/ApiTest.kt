package pt.walintel.server

import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import pt.walintel.core.wishlist.*
import pt.walintel.server.discover.FoundOffer
import pt.walintel.server.discover.OfferSource
import pt.walintel.server.read.FetchedPage
import pt.walintel.server.read.PageFetcher
import pt.walintel.server.read.ProductReader
import pt.walintel.server.read.StorePacer
import pt.walintel.server.store.MutableClock
import pt.walintel.server.store.WishlistStore
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ApiTest {
    private val dir: Path = Files.createTempDirectory("walintel-api")
    private val clock = MutableClock(Instant.parse("2026-12-01T10:00:00Z"))
    private val store = WishlistStore(dir.resolve("walintel.db"), clock)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val token = "token-de-teste"

    @AfterTest fun close() { scope.cancel(); store.close(); dir.toFile().deleteRecursively() }

    private val origin = "https://www.lojaexemplo.pt/p/teclado-exemplo-k1"

    private fun page(price: String) =
        """<html><head><script type="application/ld+json">{"@context":"https://schema.org","@type":"Product","name":"Teclado Exemplo K1",
        "gtin13":"4006381333931",
        "offers":{"@type":"Offer","price":"$price","priceCurrency":"EUR","availability":"https://schema.org/InStock"}}</script>
        </head><body>x</body></html>"""

    /** Só responde depois de [gate] abrir, para dar para ver a descoberta a correr. */
    private class GatedWeb(val gate: CompletableDeferred<Unit>, val pages: Map<String, String>) : PageFetcher {
        override suspend fun fetch(url: String): FetchedPage {
            gate.await()
            val html = pages[url] ?: return FetchedPage(url, 404, "")
            return FetchedPage(url, 200, html)
        }
    }

    private object NoBrowser : PageFetcher {
        override suspend fun fetch(url: String): FetchedPage = throw java.io.IOException("sem browser")
    }

    private fun api(
        gate: CompletableDeferred<Unit> = CompletableDeferred<Unit>().also { it.complete(Unit) },
        pages: Map<String, String> = mapOf(origin to page("100.00")),
        sources: List<OfferSource> = emptyList(),
        block: suspend ApplicationTestBuilder.(HttpClient) -> Unit,
    ) = testApplication {
        val reader = ProductReader(GatedWeb(gate, pages), NoBrowser, StorePacer(clock = { 0L }, random = Random(1), minGapMs = 0, maxGapMs = 0))
        val service = WishlistService(store, reader, sources, clock, scope)
        application { walintelApi(service, store, { token }, "9.9.9", clock, scope) }
        block(client)
    }

    private suspend fun HttpClient.call(
        method: String,
        path: String,
        body: String? = null,
        auth: String? = "Bearer $token",
    ): HttpResponse {
        val setup: io.ktor.client.request.HttpRequestBuilder.() -> Unit = {
            if (auth != null) header("Authorization", auth)
            if (body != null) {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }
        val url = "/api/v1$path"
        return when (method) {
            "GET" -> get(url, setup)
            "POST" -> post(url, setup)
            "PATCH" -> patch(url, setup)
            "PUT" -> put(url, setup)
            else -> delete(url, setup)
        }
    }

    private suspend fun HttpClient.newList(): ListDto {
        val r = call("POST", "/lists", ApiJson.encodeToString(NewListRequest("Casa", "home", 0)))
        assertEquals(HttpStatusCode.Created, r.status)
        return ApiJson.decodeFromString(r.bodyAsText())
    }

    private suspend fun HttpClient.wishlist(): WishlistDto = ApiJson.decodeFromString(call("GET", "/wishlist").bodyAsText())

    private suspend fun eventually(what: String, check: suspend () -> Boolean) {
        withContext(Dispatchers.Default) {
            repeat(100) { if (check()) return@withContext; delay(50) }
        }
        assertTrue(check(), what)
    }

    private suspend fun HttpClient.addProduct(listId: Long): ProductDto {
        val r = call("POST", "/products", ApiJson.encodeToString(AddProductRequest(listId, origin)))
        assertEquals(HttpStatusCode.Accepted, r.status)
        return ApiJson.decodeFromString(r.bodyAsText())
    }

    private suspend fun HttpClient.waitDone(productId: Long) =
        eventually("descoberta DONE") { wishlist().products.first { it.id == productId }.discovery == DiscoveryState.DONE }

    @Test
    fun infoNeedsNoToken() = api { c ->
        val r = c.call("GET", "/info", auth = null)
        assertEquals(HttpStatusCode.OK, r.status)
        val info = ApiJson.decodeFromString<InfoDto>(r.bodyAsText())
        assertEquals(API_VERSION, info.apiVersion)
        assertEquals(3, info.apiVersion)
        assertEquals("9.9.9", info.version)
    }

    @Test
    fun wishlistWithoutOrWithWrongTokenIs401() = api { c ->
        val none = c.call("GET", "/wishlist", auth = null)
        assertEquals(HttpStatusCode.Unauthorized, none.status)
        assertEquals("não autorizado", Json.parseToJsonElement(none.bodyAsText()).jsonObject["error"]!!.jsonPrimitive.content)
        assertEquals(HttpStatusCode.Unauthorized, c.call("GET", "/wishlist", auth = "Bearer errado").status)
        assertEquals(HttpStatusCode.Unauthorized, c.call("GET", "/events", auth = "Bearer errado").status)
        assertEquals(HttpStatusCode.OK, c.call("GET", "/wishlist").status)
    }

    @Test
    fun missingTokenFileGives401AndCreatesNothing() = testApplication {
        val reader = ProductReader(GatedWeb(CompletableDeferred<Unit>().also { it.complete(Unit) }, emptyMap()), NoBrowser, StorePacer())
        val service = WishlistService(store, reader, emptyList(), clock, scope)
        val tokenDir = Files.createTempDirectory("walintel-notoken")
        application {
            walintelApi(service, store, { pt.walintel.server.store.Token.read(tokenDir) }, "9.9.9", clock, scope)
        }
        val r = client.get("/api/v1/wishlist") { header("Authorization", "Bearer qualquer") }
        assertEquals(HttpStatusCode.Unauthorized, r.status)
        assertEquals(0, Files.list(tokenDir).use { it.count() })
        tokenDir.toFile().deleteRecursively()
    }

    @Test
    fun bodyWithoutContentTypeIsNot500() = api { c ->
        val list = c.newList()
        val noType = c.post("/api/v1/lists") {
            header("Authorization", "Bearer $token")
            setBody("""{"name":"X","icon":"home","color":0}""")
        }
        assertTrue(noType.status == HttpStatusCode.UnsupportedMediaType || noType.status == HttpStatusCode.BadRequest, "was ${noType.status}")
        assertEquals("pedido inválido", Json.parseToJsonElement(noType.bodyAsText()).jsonObject["error"]!!.jsonPrimitive.content)
        val wrong = c.patch("/api/v1/products/${list.id}") {
            header("Authorization", "Bearer $token")
            contentType(ContentType.Text.Plain)
            setBody("x")
        }
        assertTrue(wrong.status.value in 400..415 && wrong.status != HttpStatusCode.NotFound, "was ${wrong.status}")
    }

    @Test
    fun productShowsRunningThenDone() {
        val gate = CompletableDeferred<Unit>()
        api(gate) { c ->
            val list = c.newList()
            val p = c.addProduct(list.id)
            assertEquals(DiscoveryState.RUNNING, p.discovery)
            assertEquals(DiscoveryState.RUNNING, c.wishlist().products.single().discovery)
            gate.complete(Unit)
            c.waitDone(p.id)
            val w = c.wishlist()
            assertEquals("Teclado Exemplo K1", w.products.single().name)
            assertEquals(10_000L, w.offers.single().priceCents)
        }
    }

    @Test
    fun invalidUrlIs400AndUnknownListIs400() = api { c ->
        val list = c.newList()
        val bad = c.call("POST", "/products", ApiJson.encodeToString(AddProductRequest(list.id, "isto não é um link")))
        assertEquals(HttpStatusCode.BadRequest, bad.status)
        assertEquals("link inválido", Json.parseToJsonElement(bad.bodyAsText()).jsonObject["error"]!!.jsonPrimitive.content)
        val noList = c.call("POST", "/products", ApiJson.encodeToString(AddProductRequest(999, origin)))
        assertEquals(HttpStatusCode.BadRequest, noList.status)
        assertEquals("lista inexistente", Json.parseToJsonElement(noList.bodyAsText()).jsonObject["error"]!!.jsonPrimitive.content)
        assertTrue(c.wishlist().products.isEmpty())
        // JSON mal formado também é 400, nunca 500.
        assertEquals(HttpStatusCode.BadRequest, c.call("POST", "/lists", "{isto nao e json").status)
    }

    @Test
    fun deletingUnknownThingsIs404() = api { c ->
        assertEquals(HttpStatusCode.NotFound, c.call("DELETE", "/lists/12345").status)
        assertEquals(HttpStatusCode.NotFound, c.call("DELETE", "/products/12345").status)
        assertEquals(HttpStatusCode.NotFound, c.call("PATCH", "/products/12345", "{}").status)
        assertEquals(HttpStatusCode.NotFound, c.call("POST", "/offers/12345/confirm").status)
        assertEquals(HttpStatusCode.NotFound, c.call("GET", "/products/12345/history").status)
        val list = c.newList()
        assertEquals(HttpStatusCode.NoContent, c.call("DELETE", "/lists/${list.id}").status)
        assertTrue(c.wishlist().lists.isEmpty())
    }

    @Test
    fun clearTargetClearsAndTargetChangeFiresBelowTarget() = api { c ->
        val list = c.newList()
        val p = c.addProduct(list.id)
        c.waitDone(p.id)
        assertTrue(store.events(null).isEmpty())

        val set = c.call("PATCH", "/products/${p.id}", ApiJson.encodeToString(UpdateProductRequest(targetPriceCents = 12_000)))
        assertEquals(HttpStatusCode.OK, set.status)
        assertEquals(12_000L, ApiJson.decodeFromString<ProductDto>(set.bodyAsText()).targetPriceCents)
        // O preço actual (100,00) já está abaixo do alvo: avisa logo.
        assertEquals(listOf(EventType.BELOW_TARGET), store.events(null).map { it.type })

        val cleared = c.call("PATCH", "/products/${p.id}", """{"clearTarget":true}""")
        assertNull(ApiJson.decodeFromString<ProductDto>(cleared.bodyAsText()).targetPriceCents)
        assertNull(c.wishlist().products.single().targetPriceCents)
    }

    @Test
    fun eventsSinceReturnsOnlyNewOnes() = api { c ->
        val list = c.newList()
        val p = c.addProduct(list.id)
        c.waitDone(p.id)
        c.call("PATCH", "/products/${p.id}", ApiJson.encodeToString(UpdateProductRequest(targetPriceCents = 12_000)))
        val first = ApiJson.decodeFromString<List<EventDto>>(c.call("GET", "/events").bodyAsText())
        assertEquals(1, first.size)

        val none = ApiJson.decodeFromString<List<EventDto>>(c.call("GET", "/events?since=${first.last().id}").bodyAsText())
        assertTrue(none.isEmpty())

        val offerId = c.wishlist().offers.single().id
        val manual = c.call("PUT", "/offers/$offerId/manual", ApiJson.encodeToString(ManualPriceRequest(8_000)))
        assertEquals(HttpStatusCode.OK, manual.status)
        val offer = ApiJson.decodeFromString<OfferDto>(manual.bodyAsText())
        assertEquals(ReadMode.MANUAL, offer.mode)
        assertEquals(8_000L, offer.priceCents)

        val next = ApiJson.decodeFromString<List<EventDto>>(c.call("GET", "/events?since=${first.last().id}").bodyAsText())
        assertEquals(listOf(EventType.PRICE_DROP), next.map { it.type })
        assertEquals(HttpStatusCode.BadRequest, c.call("GET", "/events?since=abc").status)
        assertEquals(HttpStatusCode.BadRequest, c.call("PUT", "/offers/$offerId/manual", """{"priceCents":0}""").status)
    }

    @Test
    fun phoneReadEndpoint() = api { c ->
        val list = c.newList()
        val p = c.addProduct(list.id)
        c.waitDone(p.id)
        val offer = c.wishlist().offers.single()
        val path = "/offers/${offer.id}/phone-read"
        val ok = c.call("POST", path, ApiJson.encodeToString(PhoneReadRequest(offer.url, 8_000, name = "Teclado Exemplo K1")))
        assertEquals(HttpStatusCode.OK, ok.status)
        val dto = ApiJson.decodeFromString<OfferDto>(ok.bodyAsText())
        assertEquals(ReadMode.PHONE, dto.mode)
        assertEquals(8_000L, dto.priceCents)

        assertEquals(HttpStatusCode.NotFound, c.call("POST", "/offers/9999/phone-read", ApiJson.encodeToString(PhoneReadRequest(offer.url, 100))).status)
        val other = c.call("POST", path, ApiJson.encodeToString(PhoneReadRequest(offer.url, 7_000, gtin = "5901234123457")))
        assertEquals(HttpStatusCode.UnprocessableEntity, other.status)
        assertTrue(other.bodyAsText().contains("Esta página é de outro produto"))
        assertEquals(HttpStatusCode.BadRequest, c.call("POST", path, ApiJson.encodeToString(PhoneReadRequest(offer.url, 0))).status)
        assertEquals(HttpStatusCode.Unauthorized, c.call("POST", path, ApiJson.encodeToString(PhoneReadRequest(offer.url, 100)), auth = null).status)
    }

    @Test
    fun phoneOfferEndpoint() = api { c ->
        val list = c.newList()
        val p = c.addProduct(list.id)
        c.waitDone(p.id)
        val path = "/products/${p.id}/offers/phone"
        val url = "https://www.fnac.pt/teclado-exemplo-k1/a123"
        fun body(u: String, cents: Long, gtin: String? = null) = ApiJson.encodeToString(PhoneReadRequest(u, cents, name = "Teclado Exemplo K1", gtin = gtin))
        val created = c.call("POST", path, body(url, 8_000))
        assertEquals(HttpStatusCode.Created, created.status)
        val dto = ApiJson.decodeFromString<OfferDto>(created.bodyAsText())
        assertEquals(ReadMode.PHONE, dto.mode)
        assertEquals("FNAC", dto.store)
        val again = c.call("POST", path, body("$url?utm_source=x", 7_500))
        assertEquals(HttpStatusCode.OK, again.status)
        assertEquals(dto.id, ApiJson.decodeFromString<OfferDto>(again.bodyAsText()).id)
        assertEquals(2, c.wishlist().offers.size)

        val other = c.call("POST", path, body("https://www.worten.pt/produtos/x", 7_000, gtin = "5901234123457"))
        assertEquals(HttpStatusCode.UnprocessableEntity, other.status)
        assertTrue(other.bodyAsText().contains("Esta página é de outro produto"))
        c.call("POST", "/offers/${dto.id}/reject")
        val rej = c.call("POST", path, body(url, 7_000))
        assertEquals(HttpStatusCode.Conflict, rej.status)
        assertTrue(rej.bodyAsText().contains("Já disseste que esta oferta não é o mesmo produto"))
        assertEquals(HttpStatusCode.BadRequest, c.call("POST", path, body(url, 0)).status)
        assertEquals(HttpStatusCode.NotFound, c.call("POST", "/products/9999/offers/phone", body(url, 100)).status)
        assertEquals(HttpStatusCode.Unauthorized, c.call("POST", path, body(url, 100), auth = null).status)
    }

    @Test
    fun listsPatchHistoryHealthAndSearch() = api { c ->
        val list = c.newList()
        val patched = c.call("PATCH", "/lists/${list.id}", """{"name":"Quarto"}""")
        assertEquals("Quarto", ApiJson.decodeFromString<ListDto>(patched.bodyAsText()).name)
        val p = c.addProduct(list.id)
        c.waitDone(p.id)
        assertEquals(HttpStatusCode.OK, c.call("GET", "/products/${p.id}/history").status)
        val health = ApiJson.decodeFromString<List<StoreHealthDto>>(c.call("GET", "/health/stores").bodyAsText())
        assertEquals(1, health.size)
        assertEquals(HttpStatusCode.Accepted, c.call("POST", "/products/${p.id}/refresh").status)
        assertEquals("[]", c.call("GET", "/search?q=").bodyAsText())
        assertEquals("[]", c.call("GET", "/search?q=teclado").bodyAsText())
        assertEquals(HttpStatusCode.NoContent, c.call("DELETE", "/products/${p.id}").status)
    }

    @Test
    fun addingTheSameStoreTwiceIs409() = api { c ->
        val list = c.newList()
        val p = c.addProduct(list.id)
        c.waitDone(p.id)
        val dup = c.call("POST", "/products/${p.id}/offers", ApiJson.encodeToString(AddOfferRequest("$origin?utm_source=x")))
        assertEquals(HttpStatusCode.Conflict, dup.status)
    }

    @Test
    fun aPageThatCannotBeReadIsStillAddedWithItsError() = api { c ->
        val list = c.newList()
        val p = c.addProduct(list.id)
        c.waitDone(p.id)
        val r = c.call("POST", "/products/${p.id}/offers", ApiJson.encodeToString(AddOfferRequest("https://www.fnac.pt/a123/Teclado-Exemplo-K1")))
        assertEquals(HttpStatusCode.Created, r.status)
        val offer = ApiJson.decodeFromString<OfferDto>(r.bodyAsText())
        assertNull(offer.priceCents)
        assertTrue(offer.lastError != null)
        assertEquals(HttpStatusCode.BadRequest, c.call("POST", "/products/${p.id}/offers", ApiJson.encodeToString(AddOfferRequest("não é link"))).status)
    }

    private class FailingSource : OfferSource {
        override val name = "Loja Exemplo"
        override suspend fun search(query: String): List<SearchResultDto> = throw java.io.IOException("bloqueado")
        override suspend fun offersFor(ref: ProductInfo, sourceUrl: String?): List<FoundOffer> = emptyList()
    }

    @Test
    fun searchWhereEveryStoreFailedIs502WithText() = api(sources = listOf(FailingSource())) { c ->
        val r = c.call("GET", "/search?q=teclado")
        assertEquals(HttpStatusCode.BadGateway, r.status)
        assertEquals("Não consegui pesquisar nas lojas", Json.parseToJsonElement(r.bodyAsText()).jsonObject["error"]?.jsonPrimitive?.content)
    }
}
