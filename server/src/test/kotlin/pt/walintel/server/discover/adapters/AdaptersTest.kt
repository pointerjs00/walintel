package pt.walintel.server.discover.adapters

import kotlinx.coroutines.runBlocking
import pt.walintel.core.wishlist.ProductInfo
import pt.walintel.core.wishlist.canonicalOfferUrl
import pt.walintel.core.wishlist.storeNameFor
import pt.walintel.server.discover.OfferSource
import pt.walintel.server.read.FetchedPage
import pt.walintel.server.read.PageFetcher
import pt.walintel.server.read.StorePacer
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AdaptersTest {
    private val NO_PACE = StorePacer(clock = { 0L }, minGapMs = 0, maxGapMs = 0)

    private fun fixture(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/adapters/$name")) { "falta $name" }
            .readBytes().toString(Charsets.UTF_8)

    private class Fake(val status: Int = 200, val html: (String) -> String) : PageFetcher {
        val urls = mutableListOf<String>()
        override suspend fun fetch(url: String): FetchedPage {
            urls += url
            return FetchedPage(url, status, html(url))
        }
    }

    private fun ref(gtin: String? = null, mpn: String? = null, name: String? = "Teclado Gaming Razer Huntsman") =
        ProductInfo(name, null, null, null, null, null, null, gtin, mpn)

    private data class Case(
        val file: String, val empty: String, val make: (PageFetcher) -> OfferSource,
        val url: String, val price: Long?, val searchUrl: String, val own: String,
    )

    private val cases = listOf(
        Case(
            "radiopopular", "radiopopular-empty.html", { RadioPopularAdapter(it, NO_PACE) },
            "https://www.radiopopular.pt/produto/teclado-gaming-razer-huntsm-mini-p-pt", 7999,
            "https://www.radiopopular.pt/pesquisa/teclado%20razer", "https://www.radiopopular.pt/produto/x",
        ),
        Case(
            "globaldata", "globaldata-empty.html", { GlobaldataAdapter(it, NO_PACE) },
            "https://www.globaldata.pt/teclado-razer-deathstalker-v2-rgb-us/RZ03-04500100-R3M1.html", 19990,
            "https://www.globaldata.pt/search?q=teclado%20razer", "https://www.globaldata.pt/x/y.html",
        ),
        Case(
            "pccomponentes", "pccomponentes-empty.html", { PcComponentesAdapter(it, NO_PACE) },
            "https://www.pccomponentes.pt/razer-blackwidow-v4-x-teclado-gaming-mecanico-com-razer-chroma-rgb-yellow-switch", 11999,
            "https://www.pccomponentes.pt/search?query=teclado%20razer", "https://www.pccomponentes.pt/x",
        ),
        Case(
            "worten", "worten-empty.html", { WortenAdapter(it, NO_PACE) },
            "https://www.worten.pt/produtos/teclado-gaming-razer-ornata-v3-x-rgb-membrana-portugues-preto-7571158", 3999,
            "https://www.worten.pt/search?query=teclado%20razer", "https://www.worten.pt/produtos/x-1",
        ),
        Case(
            "amazon", "amazon-empty.html", { AmazonEsAdapter(it, NO_PACE) },
            "https://www.amazon.es/dp/B097F5QSTB", null,
            "https://www.amazon.es/s?k=teclado+razer", "https://www.amazon.es/dp/B000000000",
        ),
    )

    @Test
    fun nameMatchesStoreNameOfItsProductUrls() {
        for (c in cases) {
            val a = c.make(Fake { "" })
            assertEquals(a.name, storeNameFor(c.url), c.file)
        }
    }

    @Test
    fun knownQueryGivesFirstProductUrlAndPrice() = runBlocking {
        for (c in cases) {
            val fake = Fake { fixture("${c.file}-search.html") }
            val a = c.make(fake)
            val found = a.offersFor(ref(), null)
            assertEquals(1, found.size, c.file)
            assertEquals(canonicalOfferUrl(c.url), found[0].url, c.file)
            assertEquals(c.price, found[0].priceCents, c.file)
            assertEquals(a.name, found[0].store, c.file)
            assertNull(found[0].shippingCents)
            assertEquals(listOf(c.searchUrl.replace("teclado%20razer", "Teclado%20Gaming%20Razer%20Huntsman").replace("teclado+razer", "Teclado+Gaming+Razer+Huntsman")), fake.urls, c.file)
        }
    }

    @Test
    fun searchReturnsSeveralResultsWithTitleAndImage() = runBlocking {
        for (c in cases) {
            val r = c.make(Fake { fixture("${c.file}-search.html") }).search("teclado razer")
            assertTrue(r.size >= 3, c.file)
            assertTrue(r.all { it.title.isNotBlank() && it.url.startsWith("https://") }, c.file)
            assertTrue(r[0].imageUrl?.startsWith("https://") == true, c.file)
        }
    }

    @Test
    fun emptyResultsGiveEmptyList() = runBlocking {
        for (c in cases) {
            val fake = Fake { fixture(c.empty) }
            val a = c.make(fake)
            assertEquals(emptyList(), a.search("zzqxv9981kkw"), c.file)
            assertEquals(emptyList(), a.offersFor(ref(gtin = "5099206012345", mpn = "ABC-1"), null), c.file)
        }
    }

    @Test
    fun ownStoreIsSkippedWithoutRequest() = runBlocking {
        for (c in cases) {
            val fake = Fake { fixture("${c.file}-search.html") }
            assertEquals(emptyList(), c.make(fake).offersFor(ref(), c.own), c.file)
            assertTrue(fake.urls.isEmpty(), c.file)
        }
    }

    @Test
    fun badStatusFails() {
        for (c in cases) {
            assertFailsWith<IOException>(c.file) {
                runBlocking { c.make(Fake(status = 403) { "" }).search("x") }
            }
        }
    }

    @Test
    fun amazonInterstitialFailsInsteadOfBeingEmpty() {
        assertFailsWith<IOException> {
            runBlocking { AmazonEsAdapter(Fake { fixture("amazon-challenge.html") }, NO_PACE).search("x") }
        }
    }

    @Test
    fun amazonSkipsPriceLessCardsPriceButKeepsOrderAndReadsPrice() = runBlocking {
        val r = AmazonEsAdapter(Fake { fixture("amazon-search.html") }, NO_PACE).search("teclado razer")
        assertEquals(listOf("B097F5QSTB", "B09X63H56X", "B0C6MTPKQ1"), r.map { it.url.substringAfterLast('/') })
        assertEquals(listOf(null, 4057L, 10165L), r.map { it.priceCents })
    }

    @Test
    fun pcComponentesIgnoresRefurbishedAndNonSearchCards() = runBlocking {
        val r = PcComponentesAdapter(Fake { fixture("pccomponentes-search.html") }, NO_PACE).search("teclado razer")
        assertTrue(r.none { it.title.contains("Recondicionado") })
        assertEquals(3, r.size)
    }

    @Test
    fun queriesGo13DigitGtinThenMpnThenName() {
        val q = SearchAdapter.queriesFor(ref(gtin = "08887910072622", mpn = "RZ03-1", name = "Teclado Exemplo K1"))
        assertEquals(listOf("8887910072622", "08887910072622", "RZ03-1", "Teclado Exemplo K1"), q.map { it.text })
        assertEquals(listOf(false, false, false, true), q.map { it.byName })
        assertEquals(listOf("Teclado Gaming Razer Huntsman"), SearchAdapter.queriesFor(ref()).map { it.text })
        assertEquals(listOf("RZ03-1"), SearchAdapter.queriesFor(ref(mpn = "RZ03-1", name = " ")).map { it.text })
    }

    @Test
    fun defaultSourcesOrderAndFetchers() {
        val http = Fake { "" }
        val browser = Fake { "" }
        val s = defaultSources(http, browser, NO_PACE)
        assertEquals(listOf("Globaldata", "PCComponentes", "Worten", "Rádio Popular", "Amazon.es"), s.map { it.name })
        runBlocking { s[2].search("x") }
        runBlocking { s[3].search("x") }
        assertEquals(2, browser.urls.size)
        assertTrue(http.urls.isEmpty())
    }

    @Test
    fun twoQueriesToTheSameStoreAreSpacedAtLeastTwoSeconds() = runTest {
        val starts = mutableListOf<Long>()
        val fetcher = object : PageFetcher {
            override suspend fun fetch(url: String): FetchedPage {
                starts += currentTime
                return FetchedPage(url, 200, fixture("globaldata-empty.html"))
            }
        }
        val a = GlobaldataAdapter(fetcher, StorePacer(clock = { currentTime }))
        assertEquals(emptyList(), a.offersFor(ref(gtin = "5099206012345", mpn = "ABC-1"), null))
        assertEquals(3, starts.size)
        for (i in 1 until starts.size) assertTrue(starts[i] - starts[i - 1] >= 2_000, "intervalo ${starts[i] - starts[i - 1]}")
    }

    @Test
    fun challengePageWith200FailsForHttpAdapters() {
        val page = "<html><head><title>Just a moment...</title></head><body>Checking your browser</body></html>"
        assertFailsWith<IOException> {
            runBlocking { GlobaldataAdapter(Fake { page }, NO_PACE).search("x") }
        }
    }

    @Test
    fun nameQueryWithUnrelatedFirstResultReturnsEmpty() = runBlocking {
        for (c in cases) {
            val a = c.make(Fake { fixture("${c.file}-search.html") })
            assertEquals(emptyList(), a.offersFor(ref(name = "Frigorifico Combinado Exemplo"), null), c.file)
            assertEquals(1, a.offersFor(ref(name = "Teclado Razer Exemplo"), null).size, c.file)
        }
    }

    @Test
    fun codeQueriesAreNotFilteredByName() = runBlocking {
        val a = RadioPopularAdapter(Fake { fixture("radiopopular-search.html") }, NO_PACE)
        assertEquals(1, a.offersFor(ref(gtin = "8887910072622", name = "Frigorifico Combinado Exemplo"), null).size)
    }

    @Test
    fun wortenMakesAtMostTwoQueriesGtin13ThenName() = runBlocking {
        val fake = Fake { fixture("worten-empty.html") }
        WortenAdapter(fake, NO_PACE).offersFor(ref(gtin = "08887910072622", mpn = "RZ03-1"), null)
        assertEquals(2, fake.urls.size)
        assertTrue(fake.urls[0].endsWith("query=8887910072622"))
        assertTrue(fake.urls[1].contains("Teclado%20Gaming"))
    }

    @Test
    fun radioPopularMakesAtMostTwoQueriesGtin13ThenName() = runBlocking {
        val fake = Fake { fixture("radiopopular-empty.html") }
        RadioPopularAdapter(fake, NO_PACE).offersFor(ref(gtin = "08887910072622", mpn = "RZ03-1"), null)
        assertEquals(
            listOf("https://www.radiopopular.pt/pesquisa/8887910072622", "https://www.radiopopular.pt/pesquisa/Teclado%20Gaming%20Razer%20Huntsman"),
            fake.urls,
        )
    }

    /** O DOM que o Chromium devolve hoje para `/pesquisa/teclado` (3 cartões, aparado). */
    @Test
    fun radioPopularReadsTheBrowserRenderedResults() = runBlocking {
        val r = RadioPopularAdapter(Fake { fixture("radiopopular-browser.html") }, NO_PACE).search("teclado")
        assertEquals(
            listOf(
                "https://www.radiopopular.pt/produto/teclado-ngs-funky-v3",
                "https://www.radiopopular.pt/produto/teclado-ewent-bluetooth-ew3119",
                "https://www.radiopopular.pt/produto/teclado-gaming-krom-kuma-rgb",
            ).sorted(),
            r.map { it.url }.sorted(),
        )
        assertEquals("TECLADO NGS FUNKY-V3", r.first { it.url.endsWith("funky-v3") }.title)
        assertEquals(799L, r.first { it.url.endsWith("funky-v3") }.priceCents)
        assertTrue(r.all { it.imageUrl?.startsWith("https://") == true && it.priceCents != null })
    }
}
