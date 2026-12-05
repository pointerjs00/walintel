package pt.walintel.server.read

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HttpFetcherTest {
    private val server = MockWebServer().apply { start() }
    private val fetcher = HttpFetcher(OkHttpClient())

    @AfterTest
    fun tearDown() = server.shutdown()

    @Test
    fun sendsAcceptLanguageAndUserAgent() = runBlocking {
        server.enqueue(MockResponse().setBody("ok"))
        val p = fetcher.fetch(server.url("/p").toString())
        assertEquals(200, p.status)
        val req = server.takeRequest()
        assertEquals("pt-PT,pt;q=0.9", req.getHeader("Accept-Language"))
        assertTrue(req.getHeader("User-Agent")!!.contains("Chrome"))
    }

    @Test
    fun followsRedirect() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(301).setHeader("Location", server.url("/destino").toString()))
        server.enqueue(MockResponse().setBody("destino"))
        val p = fetcher.fetch(server.url("/origem").toString())
        assertEquals("destino", p.html)
        assertTrue(p.finalUrl.endsWith("/destino"))
    }

    @Test
    fun truncatesBodyToTwoMegabytes() = runBlocking {
        val three = Buffer().write(ByteArray(3 * 1024 * 1024) { 'a'.code.toByte() })
        server.enqueue(MockResponse().setBody(three))
        val p = fetcher.fetch(server.url("/grande").toString())
        assertEquals(2 * 1024 * 1024, p.html.length)
    }

    @Test
    fun decodesUtf8WhenNoCharsetHeader() = runBlocking {
        server.enqueue(MockResponse().setBody(Buffer().write("Teclado Ação".toByteArray(Charsets.UTF_8))))
        assertEquals("Teclado Ação", fetcher.fetch(server.url("/u").toString()).html)
    }

    @Test
    fun decodesWithDeclaredCharset() = runBlocking {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/html; charset=ISO-8859-1")
                .setBody(Buffer().write("Teclado Ação".toByteArray(Charsets.ISO_8859_1))),
        )
        assertEquals("Teclado Ação", fetcher.fetch(server.url("/l").toString()).html)
    }
}
