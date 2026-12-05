package pt.walintel.core.wishlist

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HealthTest {
    private fun r(p: Long, at: Long, ok: Boolean) = ReadOutcome("Loja Exemplo", p, at, ok)

    @Test
    fun threeProducts() {
        assertEquals(10L, failingSince(listOf(r(3, 30, false), r(2, 20, false), r(1, 10, false))))
    }

    @Test
    fun twoProducts() {
        assertNull(failingSince(listOf(r(1, 30, false), r(2, 20, false), r(1, 10, false))))
    }

    @Test
    fun goodReadBreaksRun() {
        assertNull(failingSince(listOf(r(1, 40, false), r(2, 30, false), r(3, 20, true), r(1, 10, false))))
    }
}
