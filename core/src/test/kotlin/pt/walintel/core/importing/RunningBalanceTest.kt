package pt.walintel.core.importing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RunningBalanceTest {
    @Test
    fun runningBalances() {
        assertEquals(listOf(150_00L, 146_80L, 140_30L), runningBalances(listOf(150_00L, -3_20L, -6_50L)))
        assertNull(runningBalances(listOf(-1L)))
        assertNull(runningBalances(listOf(5_00L, -6_00L, 10_00L)))
        assertEquals(emptyList(), runningBalances(emptyList()))
        assertEquals(listOf(0L, 10_00L), runningBalances(listOf(0L, 10_00L)))
    }
}
