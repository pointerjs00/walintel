package pt.walintel.wishlist

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals

/** The screens' own re-syncs: every 5 s while something is being looked for, at most 3 min. */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncPollingTest {
    private class Run(val polling: SyncPolling, var running: Boolean = false) {
        var syncs = 0
    }

    private fun TestScope.start(running: Boolean = false): Run {
        val run = Run(SyncPolling({ currentTime }), running)
        backgroundScope.launch { run.polling.run({ run.running }) { run.syncs++ } }
        runCurrent()
        return run
    }

    @Test
    fun syncsEveryFiveSecondsWhileAProductIsBeingLookedFor() = runTest {
        val run = start(running = true)
        advanceTimeBy(5_001)
        assertEquals(1, run.syncs)
        advanceTimeBy(10_000)
        assertEquals(3, run.syncs)
        run.running = false
        advanceTimeBy(30_000)
        assertEquals(3, run.syncs)
    }

    @Test
    fun stopsAfterThreeMinutes() = runTest {
        val run = start(running = true)
        advanceTimeBy(10 * 60_000)
        // 5 s, 10 s, … up to (not including) 180 s.
        assertEquals(35, run.syncs)
    }

    @Test
    fun nothingRunningAndNoKickMeansNoSync() = runTest {
        val run = start()
        advanceTimeBy(5 * 60_000)
        assertEquals(0, run.syncs)
    }

    @Test
    fun aKickSyncsForSixtySecondsAndRestartsTheLimit() = runTest {
        val run = start(running = true)
        advanceTimeBy(4 * 60_000 + 1)
        assertEquals(35, run.syncs)
        // An add or a refresh four minutes in: back to syncing, for a minute (245 s … 300 s).
        run.running = false
        run.polling.kick()
        advanceTimeBy(60_000)
        assertEquals(35 + 12, run.syncs)
        advanceTimeBy(60_000)
        assertEquals(35 + 12, run.syncs)
        // A product still being looked for keeps it going until 3 min after the kick (365 s … 420 s).
        run.running = true
        advanceTimeBy(5 * 60_000)
        assertEquals(35 + 24, run.syncs)
    }

    @Test
    fun theRule() {
        val p = SyncPolling({ 0L })
        assertEquals(true, p.shouldSync(now = 10_000, since = 0, kickedAt = null, running = true))
        assertEquals(false, p.shouldSync(now = 180_000, since = 0, kickedAt = null, running = true))
        assertEquals(true, p.shouldSync(now = 59_000, since = 0, kickedAt = 0, running = false))
        assertEquals(false, p.shouldSync(now = 60_000, since = 0, kickedAt = 0, running = false))
    }
}
