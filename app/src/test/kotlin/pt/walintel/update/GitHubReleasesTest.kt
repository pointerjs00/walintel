package pt.walintel.update

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GitHubReleasesTest {
    @get:Rule
    val server = MockWebServer()

    private val releases by lazy { GitHubReleases(OkHttpClient(), server.url("/")) }

    @Test
    fun latestReadsTheTagNotesAssetsAndDigest() = runTest {
        server.enqueue(MockResponse().setBody(readResource("releases.json")))

        val release = checkNotNull(releases.latest())

        assertEquals("v0.1.1", release.tagName)
        assertEquals("https://github.com/pointerjs00/walintel/releases/tag/v0.1.1", release.htmlUrl)
        assertTrue(release.body!!.startsWith("- Notas de exemplo"))
        assertEquals(listOf("WalIntel-0.1.1.apk", "NOTAS.txt"), release.assets.map { it.name })
        val apk = release.assets[0]
        assertEquals(1_048_576L, apk.size)
        assertEquals("sha256:9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08", apk.digest)
        assertEquals(
            "https://github.com/pointerjs00/walintel/releases/download/v0.1.1/WalIntel-0.1.1.apk",
            apk.browserDownloadUrl,
        )
        // An asset without a digest reads as null.
        assertNull(release.assets[1].digest)

        val request = server.takeRequest()
        assertEquals("/repos/pointerjs00/walintel/releases/latest", request.path)
        assertEquals("application/vnd.github+json", request.getHeader("Accept"))
        assertEquals("WalIntel-Android", request.getHeader("User-Agent"))
        assertNull(request.getHeader("Authorization"))
    }

    @Test
    fun notFoundMeansNoRelease() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"message":"Not Found"}"""))
        assertNull(releases.latest())
    }

    @Test
    fun aServerErrorThrows() = runTest {
        server.enqueue(MockResponse().setResponseCode(503))
        assertFailsWith<IOException> { releases.latest() }
    }
}
