package pt.walintel.server.read

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BrowserFetcherRulesTest {
    @Test
    fun remainingIsDeadlineMinusNow() = assertEquals(4_000L, remainingMs(15_000, 11_000))

    @Test
    fun remainingNeverNegative() = assertEquals(0L, remainingMs(15_000, 20_000))

    @Test
    fun readyPageOverridesInterstitialStatus() {
        assertEquals(200, effectiveStatus(403, true))
        assertEquals(200, effectiveStatus(503, true))
    }

    @Test
    fun browserClosesAfterTenMinutesIdle() {
        val tenMin = 10 * 60_000L
        assertFalse(idleExpired(null, 100 * tenMin, tenMin))
        assertFalse(idleExpired(1_000, 1_000 + tenMin - 1, tenMin))
        assertTrue(idleExpired(1_000, 1_000 + tenMin, tenMin))
    }

    @Test
    fun notReadyKeepsRealStatus() {
        assertEquals(403, effectiveStatus(403, false))
        assertEquals(200, effectiveStatus(200, false))
    }
}
