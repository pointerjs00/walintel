package pt.walintel.core.wishlist

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class ApiTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun wishlistRoundTrip() {
        val dto = WishlistDto(
            listOf(ListDto(1, "Casa", "home", 0xFF00AA, 0)),
            listOf(ProductDto(2, 1, "Teclado Exemplo K1", null, "05099206111912", null, null, "nota", 1, 9000, ProductStatus.WANT, 5, 4, DiscoveryState.DONE)),
            listOf(OfferDto(3, 2, "https://loja.exemplo/k1", "Loja Exemplo", 9999, null, 500, "EUR", true, null, OfferState.CONFIRMED, OfferSource.ORIGIN, ReadMode.HTTP, 10, 10, null)),
        )
        assertEquals(dto, json.decodeFromString<WishlistDto>(json.encodeToString(dto)))
    }

    @Test
    fun phoneReadRequestRoundTrip() {
        val r = PhoneReadRequest("https://loja.exemplo/k1", 3499, "EUR", false, "Teclado Exemplo K1", null, "05099206111912", null)
        assertEquals(r, json.decodeFromString<PhoneReadRequest>(json.encodeToString(r)))
        assertEquals("\"PHONE\"", json.encodeToString(ReadMode.PHONE))
        assertEquals(3, API_VERSION)
    }

    @Test
    fun eventRoundTripIgnoresUnknown() {
        val e = EventDto(1, 99, EventType.PRICE_DROP, 2, 3, "Loja Exemplo", 9700)
        assertEquals(e, json.decodeFromString<EventDto>(json.encodeToString(e)))
        val withExtra = json.encodeToString(e).dropLast(1) + ",\"novo\":1}"
        assertEquals(e, json.decodeFromString<EventDto>(withExtra))
    }
}
