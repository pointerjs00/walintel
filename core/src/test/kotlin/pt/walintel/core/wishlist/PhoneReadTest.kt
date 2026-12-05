package pt.walintel.core.wishlist

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhoneReadTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 10 * day

    private fun offer(
        mode: ReadMode,
        state: OfferState = OfferState.CONFIRMED,
        lastError: String? = null,
        lastSuccessAt: Long? = null,
    ) = OfferDto(
        1, 1, "https://loja.exemplo/k1", "Loja Exemplo", 3499, null, null, "EUR", true, null,
        state, OfferSource.ORIGIN, mode, null, lastSuccessAt, lastError,
    )

    private fun product(status: ProductStatus = ProductStatus.WANT) = ProductDto(
        1, 1, "Teclado Exemplo K1", null, null, null, null, null, 1, null, status, 0, 0, DiscoveryState.DONE,
    )

    @Test
    fun needsPhoneRules() {
        assertTrue(needsPhone(offer(ReadMode.PHONE)))
        assertTrue(needsPhone(offer(ReadMode.HTTP, lastError = "bloqueado (403)")))
        assertTrue(needsPhone(offer(ReadMode.BROWSER, lastError = "página de desafio")))
        assertTrue(needsPhone(offer(ReadMode.MANUAL)))
        assertFalse(needsPhone(offer(ReadMode.HTTP)))
        assertFalse(needsPhone(offer(ReadMode.PHONE, state = OfferState.PROPOSED)))
        assertFalse(needsPhone(offer(ReadMode.HTTP, state = OfferState.REJECTED, lastError = "x")))
    }

    @Test
    fun phoneOfferDueAfterThreeDays() {
        val p = product()
        assertTrue(phoneReadDue(offer(ReadMode.PHONE, lastSuccessAt = now - PHONE_FRESH_MS - 1), p, now))
        assertFalse(phoneReadDue(offer(ReadMode.PHONE, lastSuccessAt = now - PHONE_FRESH_MS), p, now))
        assertTrue(phoneReadDue(offer(ReadMode.PHONE, lastSuccessAt = null), p, now))
    }

    @Test
    fun failingHttpOfferDueAfterOneDay() {
        val p = product()
        val failing = offer(ReadMode.HTTP, lastError = "bloqueado (403)")
        assertTrue(phoneReadDue(failing.copy(lastSuccessAt = null), p, now))
        assertFalse(phoneReadDue(failing.copy(lastSuccessAt = now - day), p, now))
        assertTrue(phoneReadDue(failing.copy(lastSuccessAt = now - day - 1), p, now))
    }

    @Test
    fun manualAndBoughtNeverDue() {
        assertFalse(phoneReadDue(offer(ReadMode.MANUAL), product(), now))
        assertFalse(phoneReadDue(offer(ReadMode.PHONE), product(ProductStatus.BOUGHT), now))
    }

    @Test
    fun requestFromProductInfo() {
        val info = ProductInfo("Teclado Exemplo K1", "Marca", null, 3499, null, "EUR", false, "05099206111912", "K1")
        val req = info.toPhoneReadRequest("https://loja.exemplo/k1")
        assertEquals(
            PhoneReadRequest("https://loja.exemplo/k1", 3499, "EUR", false, "Teclado Exemplo K1", "Marca", "05099206111912", "K1"),
            req,
        )
        assertEquals(false, req!!.available)
        assertEquals(info, req.toProductInfo())
        assertNull(info.copy(priceCents = 0).toPhoneReadRequest("https://loja.exemplo/k1"))
        assertNull(info.copy(priceCents = null).toPhoneReadRequest("https://loja.exemplo/k1"))
    }
}
