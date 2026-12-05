package pt.walintel.core.wishlist

import kotlin.test.Test
import kotlin.test.assertEquals

class StoresTest {
    @Test
    fun storeNames() {
        assertEquals("PCDiga", storeNameFor("https://www.pcdiga.com/p/x"))
        assertEquals("Rádio Popular", storeNameFor("https://www.radiopopular.pt/produto/x"))
        assertEquals("Amazon.es", storeNameFor("https://www.amazon.es/dp/B00564GWEI"))
        assertEquals("Loja-exemplo", storeNameFor("https://loja-exemplo.pt/x"))
    }

    @Test
    fun canonicalUrl() {
        assertEquals(
            "https://loja.pt/p/1?id=2",
            canonicalOfferUrl("http://www.Loja.pt/p/1/?utm_source=a&id=2#top"),
        )
        assertEquals("https://loja.pt/p/1", canonicalOfferUrl("https://loja.pt/p/1?gclid=x&fbclid=y&ref=z&tag=t&srsltid=s"))
        assertEquals("https://loja.pt", canonicalOfferUrl("https://www.loja.pt/"))
    }
}
