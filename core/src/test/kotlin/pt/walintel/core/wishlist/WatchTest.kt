package pt.walintel.core.wishlist

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WatchTest {
    private fun offer(id: Long, price: Long?, ship: Long? = null, state: OfferState = OfferState.CONFIRMED, available: Boolean? = true) =
        OfferDto(id, 1, "https://x/$id", "Loja Exemplo", price, null, ship, "EUR", available, null, state, OfferSource.MANUAL, ReadMode.HTTP, null, null, null)

    @Test
    fun lowestOfferRules() {
        assertEquals(2L, lowestOffer(listOf(offer(1, 10000, 500), offer(2, 10300)), 0L)?.id)
        assertEquals(2L, lowestOffer(listOf(offer(1, 5000, state = OfferState.PROPOSED), offer(2, 10300)), 0L)?.id)
        assertEquals(2L, lowestOffer(listOf(offer(1, 5000, available = false), offer(2, 10300)), 0L)?.id)
        assertEquals(1L, lowestOffer(listOf(offer(2, 10000), offer(1, 10000)), 0L)?.id)
        assertEquals(null, lowestOffer(emptyList(), 0L))
        assertEquals(10500L, effectiveCents(offer(1, 10000, 500)))
    }

    @Test
    fun lowestOfferIgnoresAnOfferFailingForMoreThanADay() {
        val now = 10L * 24 * 3_600_000
        val hour = 3_600_000L
        val stale = offer(1, 5000).copy(lastError = "sem preço", lastSuccessAt = now - 25 * hour)
        val recent = offer(1, 5000).copy(lastError = "sem preço", lastSuccessAt = now - 23 * hour)
        val neverRead = offer(1, 5000).copy(lastError = "sem preço", lastSuccessAt = null)
        val manual = offer(1, 5000).copy(lastError = "sem preço", lastSuccessAt = null, mode = ReadMode.MANUAL)
        val other = offer(2, 10300)
        assertEquals(2L, lowestOffer(listOf(stale, other), now)?.id)
        assertEquals(2L, lowestOffer(listOf(neverRead, other), now)?.id)
        assertEquals(1L, lowestOffer(listOf(recent, other), now)?.id)
        assertEquals(1L, lowestOffer(listOf(manual, other), now)?.id)
        assertEquals(null, lowestOffer(listOf(stale), now))
    }

    private fun w(ref: Long?, any: Boolean? = true, notified: Boolean = false) = PriceWatch(ref, any, notified)

    @Test
    fun priceDrops() {
        advanceWatch(w(10000), 9950, true, null).let { assertEquals(10000L, it.first.referenceCents); assertTrue(it.second.isEmpty()) }
        advanceWatch(w(10000), 9700, true, null).let { assertEquals(listOf(EventType.PRICE_DROP), it.second); assertEquals(9700L, it.first.referenceCents) }
        assertEquals(listOf(EventType.PRICE_DROP), advanceWatch(w(2000), 1900, true, null).second)
        advanceWatch(w(9700), 9900, true, null).let { assertTrue(it.second.isEmpty()); assertEquals(9900L, it.first.referenceCents) }
        advanceWatch(w(null), 9900, true, null).let { assertTrue(it.second.isEmpty()); assertEquals(9900L, it.first.referenceCents) }
    }

    @Test
    fun belowTarget() {
        var watch = w(8990)
        var r = advanceWatch(watch, 8990, true, 9000); watch = r.first
        assertEquals(listOf(EventType.BELOW_TARGET), r.second)
        r = advanceWatch(watch, 8950, true, 9000); watch = r.first
        assertTrue(EventType.BELOW_TARGET !in r.second)
        r = advanceWatch(watch, 9100, true, 9000); watch = r.first
        assertTrue(!watch.belowTargetNotified)
        r = advanceWatch(watch, 8990, true, 9000)
        assertTrue(EventType.BELOW_TARGET in r.second)
    }

    @Test
    fun backInStock() {
        assertEquals(listOf(EventType.BACK_IN_STOCK), advanceWatch(w(100, any = false), 100, true, null).second)
        assertTrue(advanceWatch(w(100, any = null), 100, true, null).second.isEmpty())
    }

    @Test
    fun withoutAPriceMoveTheWatchReBasesSilently() {
        // The cheapest store came back at the price it had: a lower cheapest, but no drop, no target notice.
        advanceWatch(w(12000), 10000, true, 11000, priceMoved = false).let { (next, events) ->
            assertTrue(events.isEmpty())
            assertEquals(PriceWatch(10000, true, true), next)
        }
        advanceWatch(w(12000), 13000, true, 11000, priceMoved = false).let { (next, events) ->
            assertTrue(events.isEmpty())
            assertEquals(PriceWatch(13000, true, false), next)
        }
        // Stock notices do not depend on a price move.
        assertEquals(listOf(EventType.BACK_IN_STOCK), advanceWatch(w(12000, any = false), 10000, true, 11000, priceMoved = false).second)
        // A target the user just set may still say so at once.
        assertEquals(listOf(EventType.BELOW_TARGET), advanceWatch(w(10000), 10000, true, 11000, priceMoved = false, targetChanged = true).second)
    }
}
