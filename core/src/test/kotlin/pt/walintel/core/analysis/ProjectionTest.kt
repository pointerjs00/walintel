package pt.walintel.core.analysis

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ProjectionTest {
    @Test
    fun `projection extrapolates the daily rate to the month end`() {
        assertEquals(36_000L, monthEndProjection(12_000, 10, 30))
    }

    @Test
    fun `projection waits for the fifth day`() {
        assertNull(monthEndProjection(12_000, 4, 30))
        assertEquals(PROJECTION_FROM_DAY, 5)
    }

    @Test
    fun `projection rounds to the euro half up`() {
        assertEquals(62_300L, monthEndProjection(10_050, 5, 31))
        assertEquals(62_400L, monthEndProjection(10_070, 5, 31))
    }

    @Test
    fun `per day left splits what remains over the days left`() {
        assertEquals(147L, perDayLeft(20_000, 18_530, 10))
    }

    @Test
    fun `per day left is null when over the limit or without days`() {
        assertNull(perDayLeft(20_000, 20_000, 10))
        assertNull(perDayLeft(20_000, 25_000, 10))
        assertNull(perDayLeft(20_000, 1_000, 0))
    }
}
