package pt.walintel.importing

import android.app.Application
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.data.TestDatabase
import pt.walintel.data.testImporter
import pt.walintel.data.testSeeder
import java.io.File
import java.time.Clock
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Imports the real bank statements in `amostras_reais/` (git-ignored, personal data) when present.
 * It never prints or asserts any value taken from them: only counts and ratios.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RealSamplesTest {
    private val folder = File("../amostras_reais")

    @Test
    fun realStatementsImportCleanly() = runTest {
        val files = folder.listFiles { f -> f.isFile && f.name.endsWith(".xlsx", ignoreCase = true) }
            ?.sortedBy { it.name }.orEmpty()
        assumeTrue("no real samples", files.isNotEmpty())
        files.forEachIndexed { index, file ->
            val label = "sample #${index + 1}"
            val db = TestDatabase.create()
            try {
                testSeeder(db).seedIfEmpty()
                val importer = testImporter(db, Clock.systemUTC())
                val bytes = file.readBytes()

                val first = importer.import(bytes, "sample.xlsx")
                assertTrue(first.invalid.isEmpty(), "$label: ${first.invalid.size} invalid rows")
                assertTrue(first.added > 0, "$label: nothing added")
                assertEquals(0, importer.import(bytes, "sample.xlsx").added, "$label: reimport added rows")

                val ordered = db.transactionDao().observe("", null, false, null, null, null, false, listOf(""), false).first()
                    .map { it.transaction }
                    .sortedWith(compareBy({ it.bookingDate }, { it.orderInDay }))
                val pairs = ordered.zipWithNext()
                val closed = pairs.count { (a, b) -> a.balanceAfterCents + b.amountCents == b.balanceAfterCents }
                val ratio = if (pairs.isEmpty()) 1.0 else closed.toDouble() / pairs.size
                assertTrue(ratio >= 0.99, "$label: chain closes in ${"%.2f".format(ratio * 100)}% of pairs")
            } finally {
                db.close()
            }
        }
    }
}
