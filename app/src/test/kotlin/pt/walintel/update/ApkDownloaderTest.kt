package pt.walintel.update

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ApkDownloaderTest {
    @get:Rule
    val server = MockWebServer()

    @get:Rule
    val tmp = TemporaryFolder()

    private val bytes = Random(7).nextBytes(300_000)
    private val dir by lazy { tmp.newFolder("updates") }
    // MockWebServer speaks plain http; the app's downloader insists on https.
    private val downloader = ApkDownloader(OkHttpClient(), allowCleartext = true)

    private fun sha256(data: ByteArray) =
        "sha256:" + MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

    private fun asset(size: Long = bytes.size.toLong(), digest: String? = sha256(bytes)) =
        ReleaseAsset("WalIntel-0.1.1.apk", server.url("/WalIntel-0.1.1.apk").toString(), size, digest)

    private fun serve() = server.enqueue(MockResponse().setBody(Buffer().write(bytes)))

    private fun File.names() = list().orEmpty().toList()

    @Test
    fun aGoodDownloadIsVerifiedAndReportsProgressToTheEnd() = runTest {
        serve()
        val progress = mutableListOf<Pair<Long, Long>>()

        val file = downloader.download(asset(), dir) { done, total -> progress += done to total }

        assertEquals(File(dir, "WalIntel-0.1.1.apk"), file)
        assertContentEquals(bytes, file.readBytes())
        assertEquals(listOf("WalIntel-0.1.1.apk"), dir.names())
        val t = bytes.size.toLong()
        assertEquals(t to t, progress.last())
        assertTrue(progress.zipWithNext().all { (a, b) -> a.first <= b.first })
        assertEquals("WalIntel-Android", server.takeRequest().getHeader("User-Agent"))
    }

    @Test
    fun withoutADigestOnlyTheSizeIsChecked() = runTest {
        serve()
        val file = downloader.download(asset(digest = null), dir) { _, _ -> }
        assertContentEquals(bytes, file.readBytes())
    }

    @Test
    fun aWrongSizeThrowsAndLeavesTheFolderEmpty() = runTest {
        serve()
        assertFailsWith<DownloadVerificationException> {
            downloader.download(asset(size = bytes.size + 1L), dir) { _, _ -> }
        }
        assertEquals(emptyList(), dir.names())
    }

    @Test
    fun aWrongHashThrowsAndLeavesTheFolderEmpty() = runTest {
        serve()
        assertFailsWith<DownloadVerificationException> {
            downloader.download(asset(digest = sha256(byteArrayOf(1, 2, 3))), dir) { _, _ -> }
        }
        assertEquals(emptyList(), dir.names())
    }

    @Test
    fun anApkOverTheLimitIsRejectedWithoutDownloading() = runTest {
        assertFailsWith<DownloadVerificationException> {
            downloader.download(asset(size = ApkDownloader.MAX_APK_BYTES + 1), dir) { _, _ -> }
        }
        assertEquals(0, server.requestCount)
        assertEquals(emptyList(), dir.names())
    }

    @Test
    fun plainHttpIsRefusedByTheAppsDownloader() = runTest {
        assertFailsWith<DownloadVerificationException> {
            ApkDownloader(OkHttpClient()).download(asset(), dir) { _, _ -> }
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun aFinishedDownloadIsReusedWhenItStillChecksOut() = runTest {
        serve()
        downloader.download(asset(), dir) { _, _ -> }
        val progress = mutableListOf<Pair<Long, Long>>()

        val again = downloader.download(asset(), dir) { done, total -> progress += done to total }

        assertContentEquals(bytes, again.readBytes())
        assertEquals(1, server.requestCount)
        assertEquals(listOf(bytes.size.toLong() to bytes.size.toLong()), progress)
    }

    @Test
    fun aLeftoverFileThatDoesNotCheckOutIsDownloadedAgain() = runTest {
        File(dir, "WalIntel-0.1.1.apk").writeBytes(ByteArray(bytes.size))
        serve()
        val file = downloader.download(asset(), dir) { _, _ -> }
        assertContentEquals(bytes, file.readBytes())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun cancellingHalfwayLeavesTheFolderEmpty() = runTest {
        server.enqueue(MockResponse().setBody(Buffer().write(bytes)).throttleBody(16_384, 100, TimeUnit.MILLISECONDS))
        val started = CompletableDeferred<Unit>()

        val job = launch {
            downloader.download(asset(), dir) { done, _ -> if (done > 0) started.complete(Unit) }
        }
        started.await()
        job.cancelAndJoin()

        assertEquals(emptyList(), dir.names())
    }
}
