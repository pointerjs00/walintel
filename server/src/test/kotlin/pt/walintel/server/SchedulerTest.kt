package pt.walintel.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import pt.walintel.server.store.Backups
import pt.walintel.server.store.MutableClock
import pt.walintel.server.store.WishlistStore
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SchedulerTest {
    private val dir: Path = Files.createTempDirectory("walintel-sched")
    private val clock = MutableClock(Instant.parse("2026-12-01T10:00:00Z"))
    private val store = WishlistStore(dir.resolve("walintel.db"), clock)

    @AfterTest fun close() { store.close(); dir.toFile().deleteRecursively() }

    private class Fake : DueWork {
        var refresh = 0
        var rediscover = 0
        var fail = false
        override suspend fun refreshDue() { refresh++; if (fail) error("falhou") }
        override suspend fun rediscoverDue() { rediscover++ }
    }

    private fun backups(): List<String> =
        dir.resolve("backups").toFile().list()?.toList().orEmpty()

    @Test
    fun cadencesAreTenMinutesOneHourOneDay() = runTest {
        val w = Fake()
        val s = Scheduler(w, Backups(dir, clock), store, clock, Dispatchers.Unconfined)
        s.tick()
        assertEquals(1, w.refresh); assertEquals(1, w.rediscover); assertEquals(1, backups().size)
        clock.plus(Duration.ofMinutes(5)); s.tick()
        assertEquals(1, w.refresh)
        clock.plus(Duration.ofMinutes(5)); s.tick()
        assertEquals(2, w.refresh); assertEquals(1, w.rediscover)
        clock.plus(Duration.ofMinutes(50)); s.tick()
        assertEquals(2, w.rediscover)
        clock.plus(Duration.ofDays(1)); s.tick()
        assertEquals(2, backups().size)
    }

    @Test
    fun aFailingStepDoesNotStopTheOthers() = runTest {
        val w = Fake().also { it.fail = true }
        val s = Scheduler(w, Backups(dir, clock), store, clock, Dispatchers.Unconfined)
        s.tick()
        assertEquals(1, w.rediscover)
        assertEquals(1, backups().size)
    }
}
