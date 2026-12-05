package pt.walintel.core.wishlist

import kotlin.test.Test
import kotlin.test.assertEquals

class MatchTest {
    private fun info(name: String = "Teclado Exemplo K1", brand: String? = null, gtin: String? = null, mpn: String? = null) =
        ProductInfo(name, brand, null, 1000, null, "EUR", true, gtin, mpn)

    @Test
    fun sameGtinDifferentNames() {
        assertEquals(Match.SAME, matchProduct(info("A", gtin = "05099206111912"), info("B", gtin = "05099206111912")))
    }

    @Test
    fun differentGtinSameNames() {
        assertEquals(Match.DIFFERENT, matchProduct(info(gtin = "05099206111912"), info(gtin = "05099206111929")))
    }

    @Test
    fun noCodesIsUnknown() {
        assertEquals(Match.UNKNOWN, matchProduct(info("Teclado Exemplo K1 PT"), info("Teclado Exemplo K1 ES")))
    }

    @Test
    fun mpnAndBrand() {
        assertEquals(Match.SAME, matchProduct(info(brand = "Logi", mpn = "920-0012"), info(brand = "LOGI", mpn = "920-0012")))
        assertEquals(Match.UNKNOWN, matchProduct(info(brand = "Logi", mpn = "920-0012"), info(brand = "Outra", mpn = "920-0012")))
        assertEquals(Match.DIFFERENT, matchProduct(info(brand = "Logi", mpn = "920-0012"), info(brand = "LOGI", mpn = "920-0099")))
    }
}
