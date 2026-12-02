package pt.walintel.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.android.testing.UninstallModules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import pt.walintel.MainActivity
import pt.walintel.core.importing.ImportError
import pt.walintel.core.importing.ImportException
import pt.walintel.di.ImportModule
import pt.walintel.importing.Importer
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.time.Duration
import javax.inject.Inject
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
@UninstallModules(ImportModule::class)
class IncomingFilesTest {
    @get:Rule
    val hilt = HiltAndroidRule(this)

    @Inject lateinit var incoming: IncomingFiles

    // MainActivity hands every received file to the import flow, which takes it off the bus; the
    // files are observed where they end up, at the importer.
    private val imported = Channel<IncomingFile>(Channel.UNLIMITED)

    @BindValue
    @JvmField
    val importer: Importer = Importer { bytes, name ->
        imported.trySend(IncomingFile(name, bytes))
        throw ImportException(ImportError.EMPTY)
    }

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val bytes = byteArrayOf(1, 2, 3, 4, 5)

    @Before
    fun setUp() = hilt.inject()

    private fun receive(intent: Intent): IncomingFile {
        ActivityScenario.launch<MainActivity>(intent).use { return awaitImported() }
    }

    /**
     * Waits for the file read on the application scope, then runs the main looper so the import
     * flow (which collects there) hands it to the importer.
     *
     * The test runs on the main thread, so while it waits on the bus the collector cannot take the
     * file first; if the collector already took it (during launch), it is already in [imported].
     */
    private fun awaitImported(): IncomingFile {
        imported.tryReceive().getOrNull()?.let { return it }
        runBlocking { withTimeout(10_000) { incoming.files.filterNotNull().first() } }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        return checkNotNull(imported.tryReceive().getOrNull()) { "No file reached the importer" }
    }

    @After
    fun drainMainLooper() {
        // Let Compose finish what the destroyed activity left queued; otherwise the looper reset
        // between tests drops it and leaves Compose's main dispatcher stuck for the next test.
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun viewIntentOffersTheFile() {
        val uri = Uri.parse("content://pt.walintel.test/doc/1")
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(bytes))
        val file = receive(
            Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(uri),
        )
        assertContentEquals(bytes, file.bytes)
        assertEquals("extrato.xlsx", file.name)
    }

    @Test
    fun sendIntentOffersTheFile() {
        val uri = Uri.parse("content://pt.walintel.test/doc/2")
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(bytes))
        val file = receive(
            Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_SEND)
                .setType("application/vnd.ms-excel")
                .putExtra(Intent.EXTRA_STREAM, uri),
        )
        assertContentEquals(bytes, file.bytes)
    }

    @Test
    fun oversizedFileIsOfferedEmpty() {
        val uri = Uri.parse("content://pt.walintel.test/doc/3")
        val big = object : InputStream() {
            var served = 0L
            override fun read(): Int = if (served++ < MAX_INCOMING_BYTES + 10) 7 else -1
        }
        shadowOf(context.contentResolver).registerInputStream(uri, big)
        val file = receive(
            Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(uri),
        )
        assertEquals(0, file.bytes.size)
    }

    @Test
    fun unreadableFileIsOfferedEmpty() {
        val uri = Uri.parse("content://pt.walintel.test/doc/missing")
        val file = context.contentResolver.readIncomingFile(uri)
        assertTrue(file.bytes.isEmpty())
    }

    @Test
    fun onNewIntentOffersTheSecondFile() {
        val first = Uri.parse("content://pt.walintel.test/doc/4")
        val second = Uri.parse("content://pt.walintel.test/doc/5")
        val bytes2 = byteArrayOf(9, 8, 7)
        shadowOf(context.contentResolver).registerInputStream(first, ByteArrayInputStream(bytes))
        shadowOf(context.contentResolver).registerInputStream(second, ByteArrayInputStream(bytes2))
        val controller = Robolectric.buildActivity(
            MainActivity::class.java,
            Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(first),
        ).setup()
        assertContentEquals(bytes, awaitImported().bytes)
        controller.newIntent(
            Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_SEND)
                .putExtra(Intent.EXTRA_STREAM, second),
        )
        val file = awaitImported()
        assertContentEquals(bytes2, file.bytes)
        // Taken off the bus, so a later collector (e.g. after rotation) does not import it again.
        assertNull(incoming.files.value)
        controller.destroy()
    }

    @Test
    fun aFileIsTakenOnceEvenByConcurrentTakers() {
        val file = IncomingFile("extrato.xlsx", bytes)
        repeat(200) {
            incoming.offer(file)
            val taken = runBlocking(Dispatchers.Default) {
                (1..8).map { async { incoming.take() } }.awaitAll()
            }
            assertEquals(listOf(file), taken.filterNotNull())
            assertNull(incoming.files.value)
        }
    }

    @Test
    fun aNewerFileReplacesOneNotTakenYet() {
        incoming.offer(IncomingFile("a.xlsx", bytes))
        incoming.offer(IncomingFile("b.xlsx", bytes))
        assertEquals("b.xlsx", incoming.take()?.name)
        assertNull(incoming.take())
    }

    @Test
    fun equalityIsContentBased() {
        assertEquals(IncomingFile("a", byteArrayOf(1)), IncomingFile("a", byteArrayOf(1)))
    }
}
