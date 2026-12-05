package pt.walintel.core.wishlist

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PricesTest {
    @Test
    fun priceText() {
        assertEquals(129999L, parsePriceText("1.299,99 €"))
        assertEquals(10999L, parsePriceText("109,99€"))
        assertEquals(10999L, parsePriceText("€ 109,99"))
        assertEquals(10900L, parsePriceText("109 €"))
        assertEquals(12999L, parsePriceText("129,99"))
        assertEquals(129900L, parsePriceText("1.299 €"))
        assertNull(parsePriceText("grátis"))
        assertEquals(0L, parsePriceText("0,00 €"))
    }

    @Test
    fun schemaPrice() {
        assertEquals(10999L, parseSchemaPrice("109.99"))
        assertEquals(129900L, parseSchemaPrice("1299"))
        assertEquals(10990L, parseSchemaPrice("109.9"))
        assertNull(parseSchemaPrice("abc"))
    }
}
