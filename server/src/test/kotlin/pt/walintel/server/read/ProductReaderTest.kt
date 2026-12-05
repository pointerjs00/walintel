package pt.walintel.server.read

import kotlinx.coroutines.test.runTest
import pt.walintel.core.wishlist.ReadMode
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ProductReaderTest {
    private val url = "https://www.lojaexemplo.pt/p/teclado-k1"

    private fun product(price: String) = """<html><head>
        <script type="application/ld+json">{"@context":"https://schema.org","@type":"Product","name":"Teclado Exemplo K1",
        "offers":{"@type":"Offer","price":"$price","priceCurrency":"EUR","availability":"https://schema.org/InStock"}}</script>
        </head><body>Teclado Exemplo K1</body></html>"""

    private val noPrice = "<html><head><title>Teclado Exemplo K1</title></head><body>Sem dados</body></html>"
    private val challenge = "<html><title>Just a moment...</title></html>"

    private class Fake(private val result: () -> FetchedPage) : PageFetcher {
        var calls = 0
        override suspend fun fetch(url: String): FetchedPage { calls++; return result() }
    }

    private fun page(status: Int, html: String) = FetchedPage("https://www.lojaexemplo.pt/p/teclado-k1", status, html)

    private fun reader(http: PageFetcher, browser: PageFetcher) =
        ProductReader(http, browser, StorePacer(clock = { 0L }, random = Random(1), minGapMs = 0, maxGapMs = 0))

    @Test
    fun httpWithPriceDoesNotCallBrowser() = runTest {
        val http = Fake { page(200, product("89.90")) }
        val browser = Fake { error("não devia ser chamado") }
        val r = reader(http, browser).read(url)
        val ok = assertIs<ReadResult.Ok>(r)
        assertEquals(ReadMode.HTTP, ok.mode)
        assertEquals(8990L, ok.info.priceCents)
        assertEquals(0, browser.calls)
    }

    @Test
    fun http403FallsBackToBrowser() = runTest {
        val r = reader(Fake { page(403, "") }, Fake { page(200, product("89.90")) }).read(url)
        assertEquals(ReadMode.BROWSER, assertIs<ReadResult.Ok>(r).mode)
    }

    @Test
    fun http200ChallengeFallsBackToBrowser() = runTest {
        val r = reader(Fake { page(200, challenge) }, Fake { page(200, product("12.00")) }).read(url)
        val ok = assertIs<ReadResult.Ok>(r)
        assertEquals(ReadMode.BROWSER, ok.mode)
        assertEquals(1200L, ok.info.priceCents)
    }

    @Test
    fun priceWithAntiBotTagIsOk() = runTest {
        val html = product("49.90").replace("</head>", """<script src="https://js.datadome.co/tags.js"></script></head>""")
        val browser = Fake { error("não devia ser chamado") }
        val r = reader(Fake { page(200, html) }, browser).read(url)
        assertEquals(4990L, assertIs<ReadResult.Ok>(r).info.priceCents)
        assertEquals(0, browser.calls)
    }

    @Test
    fun bothChallengeIsFailedNeverZeroPrice() = runTest {
        val r = reader(Fake { page(200, challenge) }, Fake { page(200, challenge) }).read(url)
        assertEquals(ReadResult.Failed("página de desafio", ReadMode.BROWSER), r)
    }

    @Test
    fun bothWithoutPriceIsFailed() = runTest {
        val r = reader(Fake { page(200, noPrice) }, Fake { page(200, noPrice) }).read(url)
        assertEquals(ReadResult.Failed("sem preço", ReadMode.BROWSER), r)
    }

    @Test
    fun browserBlockedReportsStatus() = runTest {
        val r = reader(Fake { page(403, "") }, Fake { page(403, "") }).read(url)
        assertEquals(ReadResult.Failed("bloqueado (403)", ReadMode.BROWSER), r)
    }

    @Test
    fun forceBrowserSkipsHttp() = runTest {
        val http = Fake { error("não devia ser chamado") }
        val r = reader(http, Fake { page(200, product("5.00")) }).read(url, forceBrowser = true)
        assertEquals(ReadMode.BROWSER, assertIs<ReadResult.Ok>(r).mode)
        assertEquals(0, http.calls)
    }

    @Test
    fun timeoutAndNetworkErrorReasons() = runTest {
        val timeout = reader(Fake { page(403, "") }, Fake { throw java.net.SocketTimeoutException("x") }).read(url)
        assertEquals(ReadResult.Failed("tempo esgotado", ReadMode.BROWSER), timeout)
        val net = reader(Fake { throw java.io.IOException("x") }, Fake { throw java.io.IOException("y") }).read(url)
        assertEquals(ReadResult.Failed("erro de rede", ReadMode.BROWSER), net)
        assertTrue(net is ReadResult.Failed)
    }
}
