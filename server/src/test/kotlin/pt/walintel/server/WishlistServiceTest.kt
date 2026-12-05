package pt.walintel.server

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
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
import java.time.Duration
import java.time.Instant
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class WishlistServiceTest {
    private val dir: Path = Files.createTempDirectory("walintel-service")
    private val clock = MutableClock(Instant.parse("2026-12-01T10:00:00Z"))
    private val store = WishlistStore(dir.resolve("walintel.db"), clock)

    @AfterTest fun close() { store.close(); dir.toFile().deleteRecursively() }

    private val gtinA = "4006381333931"
    private val gtinB = "5901234123457"

    private fun page(price: String, gtin: String? = null, name: String = "Teclado Exemplo K1", stock: String = "InStock") =
        """<html><head><script type="application/ld+json">{"@context":"https://schema.org","@type":"Product","name":"$name",
        ${if (gtin != null) "\"gtin13\":\"$gtin\"," else ""}
        "offers":{"@type":"Offer","price":"$price","priceCurrency":"EUR","availability":"https://schema.org/$stock"}}</script>
        </head><body>x</body></html>"""

    /** Páginas por URL exacto; sem entrada devolve 404. [redirects]: URL pedido -> URL final. */
    private class Web : PageFetcher {
        val pages = HashMap<String, String>()
        val redirects = HashMap<String, String>()
        val fetched = mutableListOf<String>()
        override suspend fun fetch(url: String): FetchedPage {
            fetched += url
            val final = redirects[url] ?: url
            val html = pages[final] ?: return FetchedPage(final, 404, "")
            return FetchedPage(final, 200, html)
        }
    }

    private object NoBrowser : PageFetcher {
        override suspend fun fetch(url: String): FetchedPage = throw java.io.IOException("sem browser")
    }

    private class FakeSource(
        override val name: String,
        var offers: List<FoundOffer> = emptyList(),
        var results: List<SearchResultDto> = emptyList(),
        var fail: Boolean = false,
        var hang: Boolean = false,
        var searchDelayMs: Long = 0,
        var searchHang: Boolean = false,
    ) : OfferSource {
        var offerCalls = 0
        var lastRef: ProductInfo? = null
        override suspend fun search(query: String): List<SearchResultDto> {
            if (searchHang) awaitCancellation()
            if (searchDelayMs > 0) delay(searchDelayMs)
            if (fail) error("falhou")
            return results
        }
        override suspend fun offersFor(ref: ProductInfo, sourceUrl: String?): List<FoundOffer> {
            offerCalls++
            lastRef = ref
            if (hang) awaitCancellation()
            if (fail) error("falhou")
            return offers
        }
    }

    private val web = Web()
    private val reader = ProductReader(web, NoBrowser, StorePacer(clock = { 0L }, random = Random(1), minGapMs = 0, maxGapMs = 0))
    private val origin = "https://www.lojaexemplo.pt/p/teclado-exemplo-k1"

    private fun TestScope.service(vararg sources: OfferSource) =
        WishlistService(store, reader, sources.toList(), clock, this, Dispatchers.Unconfined)

    private fun listId() = store.createList(NewListRequest("Casa", "home", 0)).id
    private fun offers(productId: Long) = store.snapshot().offers.filter { it.productId == productId }
    private fun product(id: Long) = store.snapshot().products.first { it.id == id }

    @Test
    fun addProductReturnsAtOnceWithProvisionalNameAndRunning() = runTest {
        web.pages[origin] = page("100.00", gtinA)
        val s = service()
        val p = s.addProduct(AddProductRequest(listId(), origin))
        assertEquals(DiscoveryState.RUNNING, p.discovery)
        assertEquals("Teclado exemplo k1", p.name)
        advanceUntilIdle()
        assertEquals(DiscoveryState.DONE, product(p.id).discovery)
        assertEquals(normalizeGtin(gtinA), normalizeGtin(product(p.id).ean))
        assertEquals("Teclado Exemplo K1", product(p.id).name)
    }

    @Test
    fun discoveryClassifiesOffersByMatch() = runTest {
        web.pages[origin] = page("100.00", gtinA)
        web.pages["https://www.outraloja.pt/a"] = page("95.00", gtinA)
        web.pages["https://www.outraloja.pt/b"] = page("50.00", gtinB)
        web.pages["https://www.outraloja.pt/c"] = page("60.00")
        val src = FakeSource(
            "Outra Loja",
            listOf(
                FoundOffer("Outra Loja", "https://www.outraloja.pt/a", null, null),
                FoundOffer("Outra Loja", "https://www.outraloja.pt/b", null, null),
                FoundOffer("Outra Loja", "https://www.outraloja.pt/c", null, null),
            ),
        )
        val p = service(src).addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        val os = offers(p.id)
        assertEquals(3, os.size)
        assertEquals(OfferState.CONFIRMED, os.first { it.url == origin }.state)
        assertEquals(OfferState.CONFIRMED, os.first { it.url.endsWith("/a") }.state)
        val c = os.first { it.url.endsWith("/c") }
        assertEquals(OfferState.PROPOSED, c.state)
        assertTrue(os.none { it.url.endsWith("/b") })
        val ev = store.events(null).filter { it.type == EventType.OFFER_PROPOSED }
        assertEquals(1, ev.size)
        assertEquals(c.id, ev[0].offerId)
        assertEquals(DiscoveryState.DONE, product(p.id).discovery)
    }

    @Test
    fun sameUrlWithUtmIsNotDuplicated() = runTest {
        web.pages[origin] = page("100.00", gtinA)
        val src = FakeSource("Outra Loja", listOf(FoundOffer("Lojaexemplo", "$origin?utm_source=x", null, null)))
        val p = service(src).addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        assertEquals(1, offers(p.id).size)
    }

    @Test
    fun sourceOfOriginStoreIsSkipped() = runTest {
        web.pages[origin] = page("100.00", gtinA)
        val same = FakeSource("Lojaexemplo")
        val other = FakeSource("Outra Loja")
        service(same, other).addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        assertEquals(0, same.offerCalls)
        assertEquals(1, other.offerCalls)
        assertEquals(normalizeGtin(gtinA), normalizeGtin(other.lastRef?.gtin))
    }

    @Test
    fun originAndDiscoveryFailedMeansFailedButProductStays() = runTest {
        val p = service(FakeSource("Outra Loja")).addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        assertEquals(DiscoveryState.FAILED, product(p.id).discovery)
        assertEquals(1, store.snapshot().products.size)
    }

    @Test
    fun throwingSourceNeverLeavesProductRunning() = runTest {
        web.pages[origin] = page("100.00", gtinA)
        val p = service(FakeSource("Outra Loja", fail = true)).addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        assertEquals(DiscoveryState.DONE, product(p.id).discovery)
        val q = service(FakeSource("Outra Loja", fail = true)).addProduct(AddProductRequest(listId(), "https://www.nada.pt/p/x-y"))
        advanceUntilIdle()
        assertEquals(DiscoveryState.FAILED, product(q.id).discovery)
    }

    @Test
    fun priceDropEventCarriesStoreAndPrice() = runTest {
        web.pages[origin] = page("100.00", gtinA)
        val s = service()
        val p = s.addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        assertTrue(store.events(null).isEmpty())
        web.pages[origin] = page("97.00", gtinA)
        clock.plus(Duration.ofHours(7))
        s.refreshDue()
        val ev = store.events(null).single()
        assertEquals(EventType.PRICE_DROP, ev.type)
        assertEquals("Lojaexemplo", ev.store)
        assertEquals(9700L, ev.priceCents)
        assertEquals(p.id, ev.productId)
    }

    @Test
    fun refreshDueSkipsFreshOffersAndBoughtProducts() = runTest {
        web.pages[origin] = page("100.00", gtinA)
        val s = service()
        val p = s.addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        val n = web.fetched.size
        clock.plus(Duration.ofHours(1))
        s.refreshDue()
        assertEquals(n, web.fetched.size)
        store.updateProduct(p.id, UpdateProductRequest(status = ProductStatus.BOUGHT))
        clock.plus(Duration.ofHours(7))
        s.refreshDue()
        assertEquals(n, web.fetched.size)
    }

    // ---------- leitura no telemóvel ----------

    /** Produto com [gtinA] e preço 39,99; a oferta falha depois (a loja passa a bloquear o servidor). */
    private suspend fun TestScope.failingOffer(): Triple<WishlistService, ProductDto, OfferDto> {
        web.pages[origin] = page("39.99", gtinA)
        val s = service()
        val p = s.addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        web.pages.remove(origin)
        clock.plus(Duration.ofHours(7))
        s.refreshDue()
        val o = offers(p.id).single()
        assertTrue(o.lastError != null)
        return Triple(s, p, o)
    }

    @Test
    fun phoneReadRecordsPriceModeHistoryAndDropEvent() = runTest {
        val (s, p, o) = failingOffer()
        clock.plus(Duration.ofHours(1))
        val before = store.priceTimes(o.id).size
        val r = assertIs<PhoneReadResult.Recorded>(
            s.recordPhoneRead(o.id, PhoneReadRequest(o.url, 3499, name = "Teclado Exemplo K1", gtin = gtinA)),
        )
        assertEquals(ReadMode.PHONE, r.offer.mode)
        assertEquals(3499L, r.offer.priceCents)
        assertEquals(null, r.offer.lastError)
        assertEquals(before + 1, store.priceTimes(o.id).size)
        assertEquals(o.url, offers(p.id).single().url)
        assertEquals(listOf(EventType.PRICE_DROP), store.events(null).map { it.type })
    }

    @Test
    fun phoneReadOfAnotherProductIsRejectedAndNothingChanges() = runTest {
        val (s, p, o) = failingOffer()
        val before = offers(p.id).single()
        assertIs<PhoneReadResult.DifferentProduct>(s.recordPhoneRead(o.id, PhoneReadRequest(o.url, 3499, gtin = gtinB)))
        assertEquals(before, offers(p.id).single())
        assertTrue(store.events(null).none { it.type == EventType.PRICE_DROP })
    }

    @Test
    fun phoneReadWithoutCodesIsRecorded() = runTest {
        val (s, _, o) = failingOffer()
        val r = s.recordPhoneRead(o.id, PhoneReadRequest(o.url, 3499, name = "Teclado Exemplo K1"))
        assertIs<PhoneReadResult.Recorded>(r)
    }

    @Test
    fun phoneReadRejectsNonPositivePriceAndUnknownOffer() = runTest {
        val (s, _, o) = failingOffer()
        assertFailsWith<IllegalArgumentException> { s.recordPhoneRead(o.id, PhoneReadRequest(o.url, 0)) }
        assertFailsWith<NoSuchElementException> { s.recordPhoneRead(9999, PhoneReadRequest(o.url, 100)) }
    }

    private val fnacUrl = "https://www.fnac.pt/teclado-exemplo-k1/a123"

    private suspend fun TestScope.productWithOrigin(): Pair<WishlistService, ProductDto> {
        web.pages[origin] = page("39.99", gtinA)
        val s = service()
        val p = s.addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        return s to p
    }

    @Test
    fun addPhoneOfferCreatesConfirmedPhoneOfferWithPricePoint() = runTest {
        val (s, p) = productWithOrigin()
        val r = assertIs<PhoneOfferResult.Created>(
            s.addPhoneOffer(p.id, PhoneReadRequest(fnacUrl, 3499, name = "Teclado Exemplo K1", gtin = gtinA)),
        )
        assertEquals(OfferState.CONFIRMED, r.offer.state)
        assertEquals(ReadMode.PHONE, r.offer.mode)
        assertEquals("FNAC", r.offer.store)
        assertEquals(3499L, r.offer.priceCents)
        assertEquals(1, store.priceTimes(r.offer.id).size)
        assertEquals(2, offers(p.id).size)
    }

    @Test
    fun addPhoneOfferOfAnotherProductCreatesNothing() = runTest {
        val (s, p) = productWithOrigin()
        assertIs<PhoneOfferResult.DifferentProduct>(s.addPhoneOffer(p.id, PhoneReadRequest(fnacUrl, 3499, gtin = gtinB)))
        assertEquals(1, offers(p.id).size)
    }

    @Test
    fun addPhoneOfferForExistingCanonicalUrlRecordsReadWithoutDuplicating() = runTest {
        val (s, p) = productWithOrigin()
        val own = s.addPhoneOffer(p.id, PhoneReadRequest(fnacUrl, 3499, name = "Teclado Exemplo K1")) as PhoneOfferResult.Created
        clock.plus(Duration.ofHours(1))
        val r = assertIs<PhoneOfferResult.Updated>(
            s.addPhoneOffer(p.id, PhoneReadRequest("$fnacUrl?utm_source=x", 3299, name = "Teclado Exemplo K1")),
        )
        assertEquals(own.offer.id, r.offer.id)
        assertEquals(3299L, r.offer.priceCents)
        assertEquals(ReadMode.PHONE, r.offer.mode)
        assertEquals(2, offers(p.id).size)
    }

    @Test
    fun addPhoneOfferConfirmsAnExistingProposedOffer() = runTest {
        val (s, p) = productWithOrigin()
        val proposed = store.upsertOffer(p.id, fnacUrl, "FNAC", pt.walintel.core.wishlist.OfferSource.ADAPTER, OfferState.PROPOSED)!!
        val r = assertIs<PhoneOfferResult.Updated>(
            s.addPhoneOffer(p.id, PhoneReadRequest(fnacUrl, 1999, name = "Teclado Exemplo K1")),
        )
        assertEquals(proposed.id, r.offer.id)
        assertEquals(OfferState.CONFIRMED, r.offer.state)
        val confirmed = offers(p.id).filter { it.state == OfferState.CONFIRMED && it.priceCents != null }
        assertEquals(proposed.id, confirmed.minByOrNull { it.priceCents!! }!!.id)
        assertEquals(1999L, store.watch(p.id).referenceCents)
    }

    @Test
    fun addPhoneOfferForRejectedOfferIsRejected() = runTest {
        val (s, p) = productWithOrigin()
        val o = (s.addPhoneOffer(p.id, PhoneReadRequest(fnacUrl, 3499)) as PhoneOfferResult.Created).offer
        s.reject(o.id)
        assertIs<PhoneOfferResult.Rejected>(s.addPhoneOffer(p.id, PhoneReadRequest(fnacUrl, 3000)))
        assertEquals(3499L, offers(p.id).first { it.id == o.id }.priceCents)
    }

    @Test
    fun addPhoneOfferValidatesPriceUrlAndProduct() = runTest {
        val (s, p) = productWithOrigin()
        assertFailsWith<IllegalArgumentException> { s.addPhoneOffer(p.id, PhoneReadRequest(fnacUrl, 0)) }
        assertFailsWith<IllegalArgumentException> { s.addPhoneOffer(p.id, PhoneReadRequest("não é um link", 100)) }
        assertFailsWith<NoSuchElementException> { s.addPhoneOffer(9999, PhoneReadRequest(fnacUrl, 100)) }
    }

    @Test
    fun refreshProductDoesNotReadAnOfferCreatedFromThePhone() = runTest {
        val (s, p) = productWithOrigin()
        s.addPhoneOffer(p.id, PhoneReadRequest(fnacUrl, 3499, name = "Teclado Exemplo K1"))
        web.pages[fnacUrl] = page("20.00", gtinA)
        s.refreshProduct(p.id)
        assertTrue(fnacUrl !in web.fetched)
        assertEquals(3499L, offers(p.id).first { it.url == fnacUrl }.priceCents)
    }

    /** Uma oferta criada no telemóvel nunca foi tentada pelo servidor: a próxima ronda sonda-a uma vez. */
    @Test
    fun anOfferCreatedFromThePhoneIsProbedOnceAndAFailureKeepsPhoneAndPrice() = runTest {
        val (s, p) = productWithOrigin()
        s.addPhoneOffer(p.id, PhoneReadRequest(fnacUrl, 3499, name = "Teclado Exemplo K1"))
        val before = offers(p.id).first { it.url == fnacUrl }
        // Sem página: a loja bloqueia o servidor.
        s.refreshDue()
        assertEquals(1, web.fetched.count { it == fnacUrl })
        val after = offers(p.id).first { it.url == fnacUrl }
        assertEquals(before, after)
        assertEquals(ReadMode.PHONE, after.mode)
        assertEquals(3499L, after.priceCents)
        // Só uma: a sonda seguinte é daqui a uma semana.
        clock.plus(Duration.ofDays(1))
        s.refreshDue()
        assertEquals(1, web.fetched.count { it == fnacUrl })
    }

    @Test
    fun anOfferCreatedFromThePhoneWhoseProbeWorksIsReadByTheServer() = runTest {
        val (s, p) = productWithOrigin()
        s.addPhoneOffer(p.id, PhoneReadRequest(fnacUrl, 3499, name = "Teclado Exemplo K1"))
        web.pages[fnacUrl] = page("20.00", gtinA)
        s.refreshDue()
        assertEquals(1, web.fetched.count { it == fnacUrl })
        val after = offers(p.id).first { it.url == fnacUrl }
        assertEquals(ReadMode.HTTP, after.mode)
        assertEquals(2000L, after.priceCents)
    }

    @Test
    fun phoneOffersAreNotReadByTheServerWithinAWeek() = runTest {
        val (s, p, o) = failingOffer()
        s.recordPhoneRead(o.id, PhoneReadRequest(o.url, 3499, name = "Teclado Exemplo K1"))
        web.pages[origin] = page("20.00", gtinA)
        val n = web.fetched.size
        s.refreshProduct(p.id)
        clock.plus(Duration.ofDays(2))
        s.refreshDue()
        assertEquals(n, web.fetched.size)
        assertEquals(3499L, offers(p.id).single().priceCents)
    }

    @Test
    fun phoneOfferIsProbedAfterAWeekAndASuccessLeavesPhone() = runTest {
        val (s, p, o) = failingOffer()
        s.recordPhoneRead(o.id, PhoneReadRequest(o.url, 3499, name = "Teclado Exemplo K1"))
        web.pages[origin] = page("20.00", gtinA)
        val n = web.fetched.size
        clock.plus(Duration.ofDays(6))
        s.refreshDue()
        assertEquals(n, web.fetched.size)
        clock.plus(Duration.ofDays(1) + Duration.ofHours(1))
        s.refreshDue()
        assertEquals(n + 1, web.fetched.size)
        val after = offers(p.id).single()
        assertEquals(ReadMode.HTTP, after.mode)
        assertEquals(2000L, after.priceCents)
    }

    @Test
    fun failedProbeKeepsPhoneAndPriceAndRaisesNoStoreFailing() = runTest {
        val s = service()
        val l = listId()
        val urls = (1..3).map { "https://www.lojaexemplo.pt/p/produto-$it" }
        urls.forEach { web.pages[it] = page("39.99", gtinA) }
        val ids = urls.map { u ->
            val p = s.addProduct(AddProductRequest(l, u))
            advanceUntilIdle()
            p.id
        }
        ids.forEach { id ->
            val o = offers(id).single()
            s.recordPhoneRead(o.id, PhoneReadRequest(o.url, 3499, name = "Teclado Exemplo K1"))
        }
        val before = ids.map { offers(it).single() }
        urls.forEach { web.pages.remove(it) }
        val n = web.fetched.size
        clock.plus(Duration.ofDays(8))
        s.refreshDue()
        assertEquals(n + 3, web.fetched.size)
        assertEquals(before, ids.map { offers(it).single() })
        assertTrue(before.all { it.mode == ReadMode.PHONE && it.priceCents == 3499L && it.lastError == null })
        assertTrue(store.events(null).none { it.type == EventType.STORE_FAILING })
    }

    @Test
    fun storeFailingEventOncePerFailurePeriod() = runTest {
        val s = service()
        val l = listId()
        val urls = (1..4).map { "https://www.lojaexemplo.pt/p/produto-$it" }
        val ids = urls.map { u ->
            val p = s.addProduct(AddProductRequest(l, u))
            advanceUntilIdle()
            clock.plus(Duration.ofMinutes(1))
            p.id
        }
        val failing = { store.events(null).filter { it.type == EventType.STORE_FAILING } }
        assertEquals(1, failing().size)
        assertEquals("Lojaexemplo", failing()[0].store)

        urls.forEach { web.pages[it] = page("10.00", gtinA) }
        s.refreshProduct(ids[0])
        clock.plus(Duration.ofMinutes(1))
        urls.forEach { web.pages.remove(it) }
        for (i in 0..2) {
            s.refreshProduct(ids[i])
            clock.plus(Duration.ofMinutes(1))
        }
        assertEquals(2, failing().size)
    }

    @Test
    fun rediscoverDueNeverRecreatesRejected() = runTest {
        web.pages[origin] = page("100.00", gtinA)
        web.pages["https://www.outraloja.pt/c"] = page("60.00")
        val src = FakeSource("Outra Loja", listOf(FoundOffer("Outra Loja", "https://www.outraloja.pt/c", null, null)))
        val s = service(src)
        val p = s.addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        val c = offers(p.id).first { it.url.endsWith("/c") }
        s.reject(c.id)
        clock.plus(Duration.ofDays(8))
        s.rediscoverDue()
        assertEquals(2, src.offerCalls)
        val again = offers(p.id).filter { it.url.endsWith("/c") }
        assertEquals(1, again.size)
        assertEquals(OfferState.REJECTED, again[0].state)
        assertEquals(1, store.events(null).count { it.type == EventType.OFFER_PROPOSED })
        assertEquals(DiscoveryState.DONE, product(p.id).discovery)
    }

    @Test
    fun confirmChangesOfferState() = runTest {
        web.pages[origin] = page("100.00", gtinA)
        web.pages["https://www.outraloja.pt/c"] = page("60.00")
        val src = FakeSource("Outra Loja", listOf(FoundOffer("Outra Loja", "https://www.outraloja.pt/c", null, null)))
        val s = service(src)
        val p = s.addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        val c = offers(p.id).first { it.url.endsWith("/c") }
        s.confirm(c.id)
        assertEquals(OfferState.CONFIRMED, offers(p.id).first { it.id == c.id }.state)
    }

    @Test
    fun addOfferToProductWithoutCodesIsConfirmed() = runTest {
        web.pages[origin] = page("100.00")
        web.pages["https://www.outraloja.pt/c"] = page("60.00")
        val s = service()
        val p = s.addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        val o = assertIs<AddOfferResult.Added>(s.addOffer(p.id, "https://www.outraloja.pt/c")).offer
        assertEquals(OfferState.CONFIRMED, o.state)
        assertEquals(6000L, offers(p.id).first { it.id == o.id }.priceCents)
    }

    @Test
    fun addOfferOfABlockedPageIsStoredWithTheErrorAndNoPrice() = runTest {
        web.pages[origin] = page("100.00", gtinA)
        val s = service()
        val p = s.addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        // Sem página (404 no HTTP, sem browser): não se lê, mas a loja fica no produto.
        val o = assertIs<AddOfferResult.Added>(s.addOffer(p.id, "https://www.fnac.pt/a123/Teclado-Exemplo-K1")).offer
        assertEquals(OfferState.CONFIRMED, o.state)
        assertEquals(pt.walintel.core.wishlist.OfferSource.ORIGIN, o.source)
        assertEquals(ReadMode.HTTP, o.mode)
        assertEquals(null, o.priceCents)
        assertTrue(o.lastError != null)
        assertEquals(2, offers(p.id).size)
        // E o mesmo link outra vez é repetido, não uma segunda linha.
        assertEquals(AddOfferResult.Duplicate, s.addOffer(p.id, "https://www.fnac.pt/a123/Teclado-Exemplo-K1"))
    }

    @Test
    fun addOfferOfDifferentProductIsNotStored() = runTest {
        web.pages[origin] = page("100.00", gtinA)
        web.pages["https://www.outraloja.pt/b"] = page("50.00", gtinB)
        val s = service()
        val p = s.addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        assertEquals(AddOfferResult.DifferentProduct, s.addOffer(p.id, "https://www.outraloja.pt/b"))
        assertEquals(1, offers(p.id).size)
    }

    @Test
    fun searchMergesSourcesIgnoringFailuresUpToTen() = runTest {
        fun r(prefix: String, n: Int) = (1..n).map { SearchResultDto("$prefix$it", null, null, "https://x.pt/$prefix$it") }
        val s = service(FakeSource("A", results = r("a", 6)), FakeSource("B", fail = true), FakeSource("C", results = r("c", 6)))
        val res = s.search("teclado")
        assertEquals(listOf("a1", "a2", "a3", "a4", "a5", "a6", "c1", "c2", "c3", "c4"), res.map { it.title })
    }

    @Test
    fun searchAsksAllSourcesAtOnce() = runTest {
        val s = service(
            FakeSource("A", results = listOf(SearchResultDto("a", null, null, "https://x.pt/a")), searchDelayMs = 30_000),
            FakeSource("B", results = listOf(SearchResultDto("b", null, null, "https://x.pt/b")), searchDelayMs = 20_000),
        )
        assertEquals(listOf("a", "b"), s.search("teclado").map { it.title })
        assertEquals(30_000L, currentTime)
    }

    @Test
    fun searchGivesWhatCameBackWithin45Seconds() = runTest {
        val slow = FakeSource("A", searchHang = true)
        val s = service(slow, FakeSource("B", results = listOf(SearchResultDto("b", null, null, "https://x.pt/b"))))
        assertEquals(listOf("b"), s.search("teclado").map { it.title })
        assertEquals(45_000L, currentTime)
    }

    @Test
    fun searchFailsWhenNoStoreAnswered() = runTest {
        val s = service(FakeSource("A", fail = true), FakeSource("B", searchHang = true))
        val e = assertFailsWith<SearchFailedException> { s.search("teclado") }
        assertEquals("Não consegui pesquisar nas lojas", e.message)
        // Uma loja que respondeu sem resultados não é uma falha.
        assertEquals(emptyList(), service(FakeSource("A", fail = true), FakeSource("C")).search("teclado"))
    }

    @Test
    fun aShareLinkIsStoredWithTheStoreItRedirectsTo() = runTest {
        val share = "https://lojaex.eu/d/abc123"
        web.redirects[share] = "$origin?ref=app"
        web.pages["$origin?ref=app"] = page("100.00", gtinA)
        val s = service()
        val p = s.addProduct(AddProductRequest(listId(), share))
        advanceUntilIdle()
        val o = offers(p.id).single()
        assertEquals(canonicalOfferUrl("$origin?ref=app"), o.url)
        assertEquals("Lojaexemplo", o.store)
        // Outra partilha da mesma página não cria uma segunda linha.
        web.redirects["https://lojaex.eu/d/xyz789"] = origin
        web.pages[origin] = page("100.00", gtinA)
        assertEquals(AddOfferResult.Duplicate, s.addOffer(p.id, "https://lojaex.eu/d/xyz789"))
        assertEquals(1, offers(p.id).size)
    }

    @Test
    fun aDiscoveredOfferIsStoredWithItsFinalAddressAndNotTwice() = runTest {
        web.pages[origin] = page("100.00", gtinA)
        web.redirects["https://outraloja.pt/r/1"] = "https://www.outraloja.pt/p/teclado-k1"
        web.redirects["https://outraloja.pt/r/2"] = "https://www.outraloja.pt/p/teclado-k1"
        web.pages["https://www.outraloja.pt/p/teclado-k1"] = page("95.00", gtinA)
        val src = FakeSource(
            "Outra Loja",
            listOf(
                FoundOffer("Outra Loja", "https://outraloja.pt/r/1", null, null),
                FoundOffer("Outra Loja", "https://outraloja.pt/r/2", null, null),
            ),
        )
        val p = service(src).addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        val found = offers(p.id).filter { it.url != origin }
        assertEquals(listOf(canonicalOfferUrl("https://www.outraloja.pt/p/teclado-k1")), found.map { it.url })
        assertEquals("Outraloja", found.single().store)
    }

    @Test
    fun aStoreBackFromAnOutageAtTheSamePriceRaisesNoAlert() = runTest {
        web.pages[origin] = page("100.00", gtinA)
        web.pages["https://www.outraloja.pt/a"] = page("120.00", gtinA)
        val src = FakeSource("Outra Loja", listOf(FoundOffer("Outra Loja", "https://www.outraloja.pt/a", null, null)))
        val s = service(src)
        val p = s.addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        // O alvo diz logo que já está abaixo (uma vez).
        s.updateProduct(p.id, UpdateProductRequest(targetPriceCents = 11_000))
        assertEquals(listOf(EventType.BELOW_TARGET), store.events(null).map { it.type })
        // A mais barata deixa de responder mais de um dia: a referência passa à outra (120 €).
        web.pages.remove(origin)
        repeat(4) {
            clock.plus(Duration.ofHours(7))
            s.refreshDue()
        }
        assertEquals(12_000L, store.watch(p.id).referenceCents)
        // Volta ao preço que tinha: nada de «baixou» nem «abaixo do alvo».
        web.pages[origin] = page("100.00", gtinA)
        clock.plus(Duration.ofHours(7))
        s.refreshDue()
        val types = { store.events(null).map { it.type } }
        assertEquals(listOf(EventType.BELOW_TARGET), types())
        assertEquals(10_000L, store.watch(p.id).referenceCents)
        // Uma descida a sério continua a avisar.
        web.pages[origin] = page("90.00", gtinA)
        clock.plus(Duration.ofHours(7))
        s.refreshDue()
        assertEquals(listOf(EventType.PRICE_DROP), types().filter { it == EventType.PRICE_DROP })
    }

    @Test
    fun backInStockAtTheSamePriceIsOnlyBackInStock() = runTest {
        web.pages[origin] = page("100.00", gtinA)
        web.pages["https://www.outraloja.pt/a"] = page("120.00", gtinA)
        val src = FakeSource("Outra Loja", listOf(FoundOffer("Outra Loja", "https://www.outraloja.pt/a", null, null)))
        val s = service(src)
        val p = s.addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        // A mais barata esgota: a outra (120 €) passa a ser a referência; depois esgota também.
        web.pages[origin] = page("100.00", gtinA, stock = "OutOfStock")
        clock.plus(Duration.ofHours(7))
        s.refreshDue()
        assertEquals(12_000L, store.watch(p.id).referenceCents)
        web.pages["https://www.outraloja.pt/a"] = page("120.00", gtinA, stock = "OutOfStock")
        clock.plus(Duration.ofHours(7))
        s.refreshDue()
        // A primeira volta a ter stock, ao mesmo preço.
        web.pages[origin] = page("100.00", gtinA)
        clock.plus(Duration.ofHours(7))
        s.refreshDue()
        assertEquals(listOf(EventType.BACK_IN_STOCK), store.events(null).map { it.type })
    }

    @Test
    fun aStaleFailingCheapestOfferIsNeverTheWatchReference() = runTest {
        web.pages[origin] = page("100.00", gtinA)
        web.pages["https://www.outraloja.pt/a"] = page("120.00", gtinA)
        val src = FakeSource("Outra Loja", listOf(FoundOffer("Outra Loja", "https://www.outraloja.pt/a", null, null)))
        val s = service(src)
        val p = s.addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        assertEquals(10_000L, store.watch(p.id).referenceCents)
        // The cheapest store stops answering: still trusted for a day, then the other one is the reference.
        web.pages.remove(origin)
        clock.plus(Duration.ofHours(7))
        s.refreshDue()
        assertEquals(10_000L, store.watch(p.id).referenceCents)
        repeat(3) {
            clock.plus(Duration.ofHours(7))
            s.refreshDue()
        }
        assertEquals(12_000L, store.watch(p.id).referenceCents)
    }

    @Test
    fun noAlertsRightAfterAddingProduct() = runTest {
        web.pages[origin] = page("100.00", gtinA, stock = "OutOfStock")
        web.pages["https://www.outraloja.pt/a"] = page("80.00", gtinA)
        web.pages["https://www.outraloja.pt/c"] = page("90.00")
        val src = FakeSource(
            "Outra Loja",
            listOf(
                FoundOffer("Outra Loja", "https://www.outraloja.pt/a", null, null),
                FoundOffer("Outra Loja", "https://www.outraloja.pt/c", null, null),
            ),
        )
        val p = service(src).addProduct(AddProductRequest(listId(), origin))
        store.updateProduct(p.id, UpdateProductRequest(targetPriceCents = 9000))
        advanceUntilIdle()
        val types = store.events(null).map { it.type }
        assertEquals(0, types.count { it == EventType.PRICE_DROP })
        assertEquals(0, types.count { it == EventType.BACK_IN_STOCK })
        assertEquals(0, types.count { it == EventType.BELOW_TARGET })
        assertEquals(1, types.count { it == EventType.OFFER_PROPOSED })
        assertEquals(8000L, store.watch(p.id).referenceCents)
    }

    @Test
    fun storeFailingOnlyOnceInLongOutageAndAgainAfterRecovery() = runTest {
        val s = service()
        val l = listId()
        val urls = (1..3).map { "https://www.lojaexemplo.pt/p/produto-$it" }
        val ids = urls.map { u -> s.addProduct(AddProductRequest(l, u)).id.also { advanceUntilIdle(); clock.plus(Duration.ofSeconds(1)) } }
        repeat(250) { i ->
            s.refreshProduct(ids[i % 3])
            clock.plus(Duration.ofSeconds(1))
        }
        val failing = { store.events(null, Int.MAX_VALUE).filter { it.type == EventType.STORE_FAILING } }
        assertEquals(1, failing().size)
        urls.forEach { web.pages[it] = page("10.00", gtinA) }
        s.refreshProduct(ids[0])
        clock.plus(Duration.ofSeconds(1))
        urls.forEach { web.pages.remove(it) }
        repeat(6) { i ->
            s.refreshProduct(ids[i % 3])
            clock.plus(Duration.ofSeconds(1))
        }
        assertEquals(2, failing().size)
    }

    @Test
    fun junkUrlsAreRejected() = runTest {
        val s = service()
        val l = listId()
        for (bad in listOf("isto não é um link", "ftp://www.lojaexemplo.pt/x", "https:///x", "")) {
            val e = assertFailsWith<IllegalArgumentException> { s.addProduct(AddProductRequest(l, bad)) }
            assertEquals("link inválido", e.message)
        }
        assertTrue(store.snapshot().products.isEmpty())
        web.pages[origin] = page("100.00", gtinA)
        val p = s.addProduct(AddProductRequest(l, origin))
        advanceUntilIdle()
        assertFailsWith<IllegalArgumentException> { s.addOffer(p.id, "isto não é um link") }
    }

    @Test
    fun duplicateOfferIsReported() = runTest {
        web.pages[origin] = page("100.00", gtinA)
        val s = service()
        val p = s.addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        assertEquals(AddOfferResult.Duplicate, s.addOffer(p.id, "$origin?utm_source=x"))
    }

    @Test
    fun cancellingScopeMidDiscoveryDoesNotLeaveRunning() = runTest {
        web.pages[origin] = page("100.00", gtinA)
        val myScope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        val s = WishlistService(store, reader, listOf(FakeSource("Outra Loja", hang = true)), clock, myScope, Dispatchers.Unconfined)
        val p = s.addProduct(AddProductRequest(listId(), origin))
        advanceUntilIdle()
        assertEquals(DiscoveryState.RUNNING, product(p.id).discovery)
        myScope.cancel()
        advanceUntilIdle()
        assertTrue(product(p.id).discovery != DiscoveryState.RUNNING)
    }
}
