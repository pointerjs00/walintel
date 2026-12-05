package pt.walintel.server.store

import java.nio.file.Files
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class BackupsTest {
    @Test fun keepsSevenMostRecent() {
        val dir = Files.createTempDirectory("walintel-bk")
        val clock = MutableClock(Instant.parse("2026-12-01T10:00:00Z"))
        val db = WishlistStore(dir.resolve("walintel.db"), clock)
        val backups = Backups(dir, clock)
        repeat(9) { backups.runDaily(db); clock.plus(Duration.ofDays(1)) }
        backups.runDaily(db)
        val names = Files.list(dir.resolve("backups")).use { s -> s.map { it.fileName.toString() }.sorted().toList() }
        assertEquals(7, names.size)
        assertEquals("walintel-2026-12-04.db", names.first())
        assertEquals("walintel-2026-12-10.db", names.last())
        db.close()
        dir.toFile().deleteRecursively()
    }

    @Test fun leftoverTmpNeitherCountsNorBlocks() {
        val dir = Files.createTempDirectory("walintel-bk")
        val clock = MutableClock(Instant.parse("2026-12-01T10:00:00Z"))
        val db = WishlistStore(dir.resolve("walintel.db"), clock)
        val backups = Backups(dir, clock)
        Files.createDirectories(dir.resolve("backups"))
        Files.writeString(dir.resolve("backups/walintel-2026-12-01.db.tmp"), "parcial")
        repeat(7) { backups.runDaily(db); clock.plus(Duration.ofDays(1)) }
        val names = Files.list(dir.resolve("backups")).use { s -> s.map { it.fileName.toString() }.sorted().toList() }
        assertEquals(7, names.size)
        assertEquals(true, names.none { it.endsWith(".tmp") })
        assertEquals("walintel-2026-12-01.db", names.first())
        db.close()
        dir.toFile().deleteRecursively()
    }
}
