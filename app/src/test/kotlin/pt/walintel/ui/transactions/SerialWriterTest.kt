package pt.walintel.ui.transactions

import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals

class SerialWriterTest {
    @Test
    fun aFailedWriteIsReportedAndLaterWritesStillHappenInOrder() = runTest {
        val saved = mutableListOf<String>()
        val errors = mutableListOf<Throwable>()
        val writer = SerialWriter<String>(this, onError = { errors += it }) { note ->
            if (note == "first") throw IOException("disk full")
            saved += note
        }

        writer.offer("first")
        writer.offer("second")
        writer.offer("third")
        writer.close()
        testScheduler.advanceUntilIdle()

        assertEquals(listOf("second", "third"), saved)
        assertEquals("disk full", errors.single().message)
    }
}
