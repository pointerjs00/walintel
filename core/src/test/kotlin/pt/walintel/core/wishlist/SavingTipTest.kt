package pt.walintel.core.wishlist

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SavingTipTest {
    @Test
    fun weeks() {
        assertEquals(19, weeksToSave(43450, 10000))
        assertNull(weeksToSave(1, 0))
    }

    @Test
    fun visits() {
        assertEquals(4.0, visitsEquivalent(10000, 2500))
        assertNull(visitsEquivalent(1, 0))
    }
}
