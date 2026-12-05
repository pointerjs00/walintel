package pt.walintel.server.store

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class TokenTest {
    @Test fun loadOrCreateAndRotate() {
        val dir = Files.createTempDirectory("walintel-tk")
        val a = Token.loadOrCreate(dir)
        assertEquals(a, Token.loadOrCreate(dir))
        assertTrue(a.length == 43 && a.matches(Regex("[A-Za-z0-9_-]+")))
        val b = Token.rotate(dir)
        assertNotEquals(a, b)
        assertEquals(b, Token.loadOrCreate(dir))
        dir.toFile().deleteRecursively()
    }

    @Test fun readNeverCreates() {
        val dir = Files.createTempDirectory("walintel-tk")
        assertEquals(null, Token.read(dir))
        assertEquals(0, Files.list(dir).use { it.count() })
        Files.writeString(dir.resolve("token"), "  ")
        assertEquals(null, Token.read(dir))
        dir.toFile().deleteRecursively()
    }

    @Test fun rotateIsAtomicAndNeverObservedEmpty() {
        val dir = Files.createTempDirectory("walintel-tk")
        val first = Token.rotate(dir)
        val stop = java.util.concurrent.atomic.AtomicBoolean(false)
        val bad = java.util.concurrent.atomic.AtomicInteger(0)
        val reader = Thread {
            while (!stop.get()) {
                val t = Token.read(dir)
                if (t == null || t.length != 43) bad.incrementAndGet()
            }
        }
        reader.start()
        repeat(300) { Token.rotate(dir) }
        stop.set(true)
        reader.join()
        assertEquals(0, bad.get())
        assertNotEquals(first, Token.read(dir))
        assertTrue(Files.list(dir).use { s -> s.allMatch { it.fileName.toString() == "token" } })
        dir.toFile().deleteRecursively()
    }
}
