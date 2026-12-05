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

    private fun phoneOffer(id: Long, price: Long, lastSuccessAt: Long?, error: String? = null) = OfferDto(
        id, 1, "https://x/$id", "Loja Exemplo", price, null, null, "EUR", true, null,
        OfferState.CONFIRMED, OfferSource.ORIGIN, ReadMode.PHONE, lastSuccessAt, lastSuccessAt, error,
    )

    @Test
    fun phoneOfferFreshForThreeDays() {
        val day = 24L * 60 * 60 * 1000
        val now = 10 * day
        assertEquals(false, isFresh(phoneOffer(1, 1000, now - 3 * day - 1), now))
        assertEquals(true, isFresh(phoneOffer(1, 1000, now - 2 * day), now))
        assertEquals(true, isFresh(phoneOffer(1, 1000, now - 2 * day, error = "bloqueado (403)"), now))
        assertEquals(false, isFresh(phoneOffer(1, 1000, null), now))
        val expired = phoneOffer(1, 500, now - 3 * day - 1)
        val ok = phoneOffer(2, 900, now - 2 * day)
        assertEquals(ok, lowestOffer(listOf(expired, ok), now))
    }

    @Test
    fun mpnAndBrand() {
        assertEquals(Match.SAME, matchProduct(info(brand = "Logi", mpn = "920-0012"), info(brand = "LOGI", mpn = "920-0012")))
        assertEquals(Match.UNKNOWN, matchProduct(info(brand = "Logi", mpn = "920-0012"), info(brand = "Outra", mpn = "920-0012")))
        assertEquals(Match.DIFFERENT, matchProduct(info(brand = "Logi", mpn = "920-0012"), info(brand = "LOGI", mpn = "920-0099")))
    }
}
