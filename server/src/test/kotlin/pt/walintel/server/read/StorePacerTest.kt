package pt.walintel.server.read

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StorePacerTest {
    @Test
    fun sameStoreRequestsAreAtLeastTwoSecondsApart() = runTest {
        val pacer = StorePacer(clock = { currentTime })
        val starts = mutableListOf<Long>()
        val ends = mutableListOf<Long>()
        (1..3).map {
            async {
                pacer.paced("Loja Exemplo") {
                    starts += currentTime
                    kotlinx.coroutines.delay(100)
                    ends += currentTime
                }
            }
        }.awaitAll()
        assertEquals(0L, starts[0])
        for (i in 1..2) {
            val gap = starts[i] - ends[i - 1]
            assertTrue(gap in 2_000..5_000, "intervalo $gap")
        }
    }

    @Test
    fun differentStoresDoNotWait() = runTest {
        val pacer = StorePacer(clock = { currentTime })
        val starts = listOf("A", "B", "C").map { s ->
            async { pacer.paced(s) { currentTime } }
        }.awaitAll()
        assertEquals(listOf(0L, 0L, 0L), starts)
    }
}
