package pt.walintel.wishlist.phone

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class PhonePageReaderTest {
    private fun page(price: String, availability: String = "InStock") = """
        <html><head><script type="application/ld+json">
        {"@context":"https://schema.org","@type":"Product","name":"Teclado Exemplo K1",
         "offers":{"@type":"Offer","price":"$price","priceCurrency":"EUR",
         "availability":"https://schema.org/$availability"}}
        </script></head><body>Loja Exemplo</body></html>
    """.trimIndent()

    private val url = "https://loja.exemplo/teclado-k1"

    @Test
    fun outOfStockWithPriceCountsAsRead() {
        val read = assertIs<PageRead.Read>(PhonePageReader.read(page("34.99", "OutOfStock"), url))
        assertEquals(3499L, read.request.priceCents)
        assertEquals(false, read.request.available)
        assertEquals(url, read.request.finalUrl)
    }

    @Test
    fun challengeWithoutPriceIsChallenge() {
        val html = "<html><head><title>Just a moment...</title></head><body>Loja</body></html>"
        assertEquals(PageRead.Challenge, PhonePageReader.read(html, url))
    }

    private val antiBot = """<script src="https://js.datadome.co/tags.js"></script>
        <iframe src="https://geo.captcha-delivery.com/captcha/?x=1"></iframe>"""

    @Test
    fun priceWinsOverAntiBotMarkers() {
        val html = page("34.99").replace("</head>", "$antiBot</head>")
        val read = assertIs<PageRead.Read>(PhonePageReader.read(html, url))
        assertEquals(3499L, read.request.priceCents)
    }

    @Test
    fun antiBotIframeWithoutPriceIsChallenge() {
        val html = "<html><head></head><body>$antiBot</body></html>"
        assertEquals(PageRead.Challenge, PhonePageReader.read(html, url))
    }

    @Test
    fun pageWithoutPriceIsNoPrice() {
        assertEquals(PageRead.NoPrice, PhonePageReader.read("<html><body>Loja Exemplo</body></html>", url))
    }

    @Test
    fun zeroPriceIsNoPrice() {
        assertEquals(PageRead.NoPrice, PhonePageReader.read(page("0"), url))
    }
}
