package pt.walintel.update

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class UpdateCheckerTest {
    @get:Rule
    val server = MockWebServer()

    private val checker by lazy { UpdateChecker(GitHubReleases(OkHttpClient(), server.url("/"))) }

    @Test
    fun isNewerComparesSemanticVersions() {
        assertTrue(isNewer("0.1.1", "0.1.0"))
        assertFalse(isNewer("0.1.0", "0.1.0"))
        assertTrue(isNewer("0.10.0", "0.9.3"))
        assertTrue(isNewer("v0.2.0", "0.1.9"))
        assertFalse(isNewer("0.1.0", "0.1.1"))
        assertFalse(isNewer("0.2.0-beta", "0.2.0"))
        assertTrue(isNewer("0.2.0", "0.2.0-beta"))
        assertFalse(isNewer("lixo", "0.1.0"))
    }

    @Test
    fun aNewerReleaseWithItsApkIsAvailable() = runTest {
        server.enqueue(MockResponse().setBody(readResource("releases.json")))
        val result = assertIs<UpdateCheck.Available>(checker.check("0.1.0"))
        assertEquals("0.1.1", result.version)
        assertEquals("WalIntel-0.1.1.apk", result.asset.name)
        assertTrue(result.notes.startsWith("- Notas de exemplo"))
    }

    @Test
    fun theSameVersionIsUpToDate() = runTest {
        server.enqueue(MockResponse().setBody(readResource("releases.json")))
        assertEquals(UpdateCheck.UpToDate, checker.check("0.1.1"))
    }

    @Test
    fun noReleaseAtAllIsUpToDate() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(UpdateCheck.UpToDate, checker.check("0.1.0"))
    }

    @Test
    fun aNewerReleaseWithoutTheApkIsUnavailable() = runTest {
        val noApk = readResource("releases.json").replace("WalIntel-0.1.1.apk", "WalIntel-0.1.1.zip")
        server.enqueue(MockResponse().setBody(noApk))
        assertEquals(UpdateCheck.Unavailable("0.1.1"), checker.check("0.1.0"))
    }

    @Test
    fun policyChecksOnOpenAtMostOnceIn24Hours() = runTest {
        val clock = MutableClock()
        val policy = UpdatePolicy(memorySettings(), clock)

        assertTrue(policy.shouldCheckOnOpen())
        policy.markChecked()
        assertFalse(policy.shouldCheckOnOpen())
        clock.advance(Duration.ofHours(23))
        assertFalse(policy.shouldCheckOnOpen())
        clock.advance(Duration.ofHours(1))
        assertTrue(policy.shouldCheckOnOpen())
    }

    @Test
    fun policyDoesNotNotifyAVersionAlreadyNotified() = runTest {
        val policy = UpdatePolicy(memorySettings(), MutableClock())

        assertTrue(policy.shouldNotify("0.1.1"))
        policy.markNotified("0.1.1")
        assertFalse(policy.shouldNotify("0.1.1"))
        assertFalse(policy.shouldNotify("0.1.0"))
        assertTrue(policy.shouldNotify("0.1.2"))
    }
}
