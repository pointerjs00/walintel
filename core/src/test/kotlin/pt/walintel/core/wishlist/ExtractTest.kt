package pt.walintel.core.wishlist

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExtractTest {
    private fun page(name: String): String =
        File("src/test/resources/lojas/$name").readText(Charsets.UTF_8)

    private fun extract(name: String, url: String) = extractProduct(page(name), url)

    @Test
    fun pcdigaGraphite() {
        val p = extract("pcdiga-mxkeys-s-graphite.html", "https://www.pcdiga.com/x")
        assertEquals("Teclado Logitech MX Keys S Bluetooth PT Graphite", p.name)
        assertEquals("Logitech", p.brand)
        assertEquals(8990L, p.priceCents)
        assertEquals("EUR", p.currency)
        assertEquals(true, p.available)
        assertEquals("05099206112308", p.gtin)
        assertEquals("920-011579", p.mpn)
    }

    @Test
    fun pcdigaPaleGray() {
        val p = extract("pcdiga-mxkeys-s-palegray.html", "https://www.pcdiga.com/x")
        assertEquals("Teclado Logitech MX Keys S Bluetooth PT Pale Gray", p.name)
        assertEquals(9990L, p.priceCents)
        assertEquals(true, p.available)
        assertEquals("05099206112070", p.gtin)
        assertEquals("920-011580", p.mpn)
    }

    @Test
    fun globaldataG512BackOrderCanStillBeOrdered() {
        val p = extract("globaldata-g512.html", "https://www.globaldata.pt/x")
        assertEquals("Teclado Logitech G512 RGB Lightsync GX Brown Tactile Preto (PT)", p.name)
        assertEquals(10990L, p.priceCents)
        assertEquals("EUR", p.currency)
        assertEquals(true, p.available)
        assertEquals("05099206087156", p.gtin)
        assertEquals("920-009434", p.mpn)
        assertTrue(p.imageUrl!!.startsWith("https://www.globaldata.pt/dw/image/"))
    }

    @Test
    fun globaldataMxKeysS() {
        val p = extract("globaldata-mxkeys-s-grafite.html", "https://www.globaldata.pt/x")
        assertEquals("Teclado Logitech MX Keys S Bluetooth Grafite (PT)", p.name)
        assertEquals(11990L, p.priceCents)
        assertEquals(true, p.available)
        assertEquals("05099206112308", p.gtin)
        assertEquals("920-011579", p.mpn)
    }

    @Test
    fun pccomponentesErgo() {
        val p = extract("pccomponentes-ergo-k860.html", "https://www.pccomponentes.pt/x")
        assertEquals("Teclado Logitech ERGO K860 For Business Bluetooth 100% Grafite", p.name)
        assertEquals(12789L, p.priceCents)
        assertEquals("EUR", p.currency)
        assertEquals(true, p.available)
        assertEquals("05099206097117", p.gtin)
        assertEquals("920-010350", p.mpn)
    }

    @Test
    fun pccomponentesGProX60() {
        val p = extract("pccomponentes-gprox60.html", "https://www.pccomponentes.pt/x")
        assertEquals("Teclado Logitech G PRO X 60 LIGHTSPEED Gaming 60% Sem Fios RGB Preto", p.name)
        assertEquals(16122L, p.priceCents)
        assertEquals(true, p.available)
        assertEquals("05099206112582", p.gtin)
        assertEquals("920-011903", p.mpn)
    }

    @Test
    fun wortenWithoutMpnAndRelativeImage() {
        val p = extract("worten-mxkeys-cinzento.html", "https://www.worten.pt/produtos/x")
        assertEquals("Teclado LOGITECH Mx Keys (Wireless - Cinzento)", p.name)
        assertEquals("LOGITECH", p.brand)
        assertEquals(12154L, p.priceCents)
        assertEquals("EUR", p.currency)
        assertEquals(true, p.available)
        assertEquals("05099206099029", p.gtin)
        assertNull(p.mpn)
        assertEquals("https://www.worten.pt/i/36c1a4a841548780ab8b73f58fe52e2eaca25e70", p.imageUrl)
    }

    @Test
    fun wortenSBranco() {
        val p = extract("worten-mxkeys-s-branco.html", "https://www.worten.pt/produtos/x")
        assertEquals(
            "Teclado LOGITECH MX Keys S (Wireless - Idioma Português - Teclado Numérico - Branco)",
            p.name,
        )
        assertEquals(9999L, p.priceCents)
        assertEquals("05099206112070", p.gtin)
    }

    @Test
    fun amazonUsesStoreRules() {
        val a = extract("amazon-dp-B00564GWEI.html", "https://www.amazon.es/dp/B00564GWEI")
        assertTrue(a.name!!.startsWith("Logitech MK120 Combo com teclado e rato com cabo"))
        assertEquals(1723L, a.priceCents)
        assertEquals("EUR", a.currency)
        assertEquals(true, a.available)
        assertNull(a.gtin)
        assertNull(a.mpn)

        val b = extract("amazon-dp-B00564NI9U.html", "https://www.amazon.es/dp/B00564NI9U")
        assertTrue(b.name!!.startsWith("Logitech K120 Teclado com cabo Business"))
        assertEquals(1524L, b.priceCents)
        assertEquals(true, b.available)
    }

    @Test
    fun radioPopularReadsMainPriceAndInlineEan() {
        val a = extract("radiopopular-airpods-5.html", "https://www.radiopopular.pt/produto/apple-airpods-5")
        assertEquals("APPLE AIRPODS 5", a.name)
        assertEquals(12999L, a.priceCents)
        assertEquals("EUR", a.currency)
        assertEquals("00195951421803", a.gtin)
        assertEquals(
            "https://s3-0-prd.radiopopular.pt/lojae26-files/static/images/products/142218_0.jpg",
            a.imageUrl,
        )

        val b = extract(
            "radiopopular-iphone-17-pro-max.html",
            "https://www.radiopopular.pt/produto/apple-iphone-17-pro-max-256gb-lj",
        )
        assertEquals("APPLE IPHONE 17 PRO MAX 256GB LARANJA COSMICO", b.name)
        assertEquals(139999L, b.priceCents)
        assertEquals("00195950639018", b.gtin)
    }

    @Test
    fun aggregateOfferNestedUsesLowPrice() {
        val html = """
            <html><head><script type="application/ld+json">
            {"@context":"https://schema.org","@type":"Product","name":"Teclado Exemplo K1",
             "offers":{"@type":"AggregateOffer","priceCurrency":"EUR","lowPrice":"89.90","highPrice":"129.90","offerCount":3}}
            </script></head><body></body></html>
        """.trimIndent()
        val p = extractProduct(html, "https://www.pccomponentes.pt/teclado-exemplo-k1")
        assertEquals(8990L, p.priceCents)
        assertEquals("EUR", p.currency)
        assertEquals("Teclado Exemplo K1", p.name)
    }

    @Test
    fun aggregateOfferWithNestedOfferInGraph() {
        val html = """
            <html><head><script type="application/ld+json">
            {"@context":"https://schema.org","@graph":[
              {"@type":"WebSite","name":"Loja Exemplo"},
              {"@type":"Product","name":"Teclado Exemplo K1","image":{"@type":"ImageObject","url":"/img/k1.jpg"},
               "brand":"Exemplo",
               "offers":{"@type":"AggregateOffer","lowPrice":99.5,"priceCurrency":"EUR",
                 "offers":[{"@type":"Offer","price":"105.00","availability":"https://schema.org/OutOfStock"}]}}]}
            </script></head><body></body></html>
        """.trimIndent()
        val p = extractProduct(html, "https://loja-exemplo.pt/p/k1")
        assertEquals(9950L, p.priceCents)
        assertEquals(false, p.available)
        assertEquals("Exemplo", p.brand)
        assertEquals("https://loja-exemplo.pt/img/k1.jpg", p.imageUrl)
    }

    @Test
    fun metaFallbackWhenNoStructuredData() {
        val html = """
            <html><head>
            <meta property="og:title" content="Teclado Exemplo K1">
            <meta property="og:image" content="https://loja-exemplo.pt/k1.jpg">
            <meta property="product:price:amount" content="49.90">
            <meta property="product:price:currency" content="EUR">
            </head><body></body></html>
        """.trimIndent()
        val p = extractProduct(html, "https://loja-exemplo.pt/p/k1")
        assertEquals("Teclado Exemplo K1", p.name)
        assertEquals(4990L, p.priceCents)
        assertEquals("EUR", p.currency)
    }

    @Test
    fun accentedNameSurvivesJsonLd() {
        val html = """
            <html><head><script type="application/ld+json">
            {"@type":"Product","name":"Teclado Ação Ergonómico","offers":{"@type":"Offer","price":"10.00"}}
            </script></head><body></body></html>
        """.trimIndent()
        assertEquals("Teclado Ação Ergonómico", extractProduct(html, "https://loja-exemplo.pt/x").name)
    }

    @Test
    fun amazonComingSoonIsUnknownAvailability() {
        fun amazon(msg: String) = """
            <html><body><h1>Teclado Exemplo K1</h1>
            <div id="corePrice_feature_div"><span class="a-offscreen">10,00€</span></div>
            <div id="availability"><span class="primary-availability-message">$msg</span></div>
            </body></html>
        """.trimIndent()
        val url = "https://www.amazon.es/dp/X"
        assertNull(extractProduct(amazon("Disponível em breve"), url).available)
        assertEquals(true, extractProduct(amazon("Em stock"), url).available)
        assertEquals(false, extractProduct(amazon("Atualmente indisponível"), url).available)
    }

    @Test
    fun challengePageIsDetected() {
        assertTrue(isChallengePage("<html><title>Just a moment...</title></html>"))
        assertTrue(!isChallengePage(page("pcdiga-mxkeys-s-graphite.html")))
    }

    @Test
    fun antiBotTagAloneIsNotAChallenge() {
        val html = """<html><head><title>Teclado K1 | Loja</title>
            <script src="https://js.datadome.co/tags.js"></script></head><body>Produto</body></html>"""
        assertTrue(!isChallengePage(html))
    }

    @Test
    fun challengeTitlesAndMarkersAreDetected() {
        assertTrue(isChallengePage("<html><head><title>Access Denied</title></head></html>"))
        assertTrue(isChallengePage("<html><head><title>Attention Required! | Cloudflare</title></head></html>"))
        assertTrue(isChallengePage("<html><head><title>Verificação da loja</title></head></html>"))
        assertTrue(isChallengePage("""<html><body><iframe src="https://geo.captcha-delivery.com/captcha/?x=1"></iframe></body></html>"""))
        assertTrue(isChallengePage("""<html><body><form id="challenge-form" action="/?__cf_chl_f_tk=1"></form> cf-chl</body></html>"""))
    }

    @Test
    fun accessDeniedOnlyInBodyIsNotAChallenge() {
        assertTrue(!isChallengePage("<html><head><title>Teclado K1</title></head><body>Access denied to reviews</body></html>"))
    }
}
