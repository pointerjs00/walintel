package pt.walintel.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

/** A GitHub release, as `releases/latest` returns it (only the fields the updater reads). */
@Serializable
data class Release(
    @SerialName("tag_name") val tagName: String,
    @SerialName("html_url") val htmlUrl: String,
    val body: String? = null,
    val assets: List<ReleaseAsset> = emptyList(),
)

@Serializable
data class ReleaseAsset(
    val name: String,
    @SerialName("browser_download_url") val browserDownloadUrl: String,
    val size: Long,
    /** E.g. `sha256:<hex>`; older assets have none. */
    val digest: String? = null,
)

/** The generic client name sent to GitHub: no personal data in headers. */
internal const val USER_AGENT = "WalIntel-Android"

/** Reads the latest release of the public repository, without a token. */
class GitHubReleases(
    private val client: OkHttpClient,
    private val baseUrl: HttpUrl = "https://api.github.com/".toHttpUrl(),
) {
    /** The latest release, or null when there is none (404). Network and server errors throw. */
    suspend fun latest(): Release? {
        val request = Request.Builder()
            .url(baseUrl.resolve("repos/pointerjs00/walintel/releases/latest")!!)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", USER_AGENT)
            .build()
        return client.newCall(request).await { response ->
            when {
                response.code == 404 -> null
                !response.isSuccessful -> throw IOException("GitHub answered ${response.code}")
                else -> JSON.decodeFromString(Release.serializer(), response.body.string())
            }
        }
    }

    private companion object {
        val JSON = Json { ignoreUnknownKeys = true }
    }
}

/**
 * Runs the call on the IO dispatcher and hands the response to [read]. Cancelling the coroutine
 * cancels the call, so a stalled connection does not hold the coroutine.
 */
internal suspend fun <T> Call.await(read: (Response) -> T): T =
    withContext(Dispatchers.IO) {
        // A blocked read does not see the cancellation; this watcher, on another thread, cancels
        // the call so the read fails at once.
        val watcher = launch {
            try {
                awaitCancellation()
            } finally {
                this@await.cancel()
            }
        }
        try {
            execute().use(read)
        } catch (e: IOException) {
            // The read the watcher broke: report the cancellation, not a network failure.
            ensureActive()
            throw e
        } finally {
            watcher.cancel()
        }
    }

/**
 * Whether [candidate] is a newer semantic version than [current], comparing the numbers
 * (`0.10.0` > `0.9.3`). A leading `v` and build metadata (`+…`) are ignored. Pre-release
 * suffixes are not compared among themselves (`releases/latest` never returns a pre-release);
 * between equal numbers, the pre-release is older than the release. Anything that does not
 * parse is not newer.
 */
fun isNewer(candidate: String, current: String): Boolean {
    val a = Version.parse(candidate) ?: return false
    val b = Version.parse(current) ?: return false
    return a > b
}

/** The version without the leading `v` of a tag. */
internal fun String.withoutV(): String = removePrefix("v").removePrefix("V")

private data class Version(val numbers: List<Int>, val preRelease: Boolean) : Comparable<Version> {
    override fun compareTo(other: Version): Int {
        for (i in 0 until maxOf(numbers.size, other.numbers.size)) {
            val c = numbers.getOrElse(i) { 0 }.compareTo(other.numbers.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return other.preRelease.compareTo(preRelease)
    }

    companion object {
        fun parse(text: String): Version? {
            val core = text.trim().withoutV().substringBefore('+')
            val main = core.substringBefore('-')
            val numbers = main.split('.').map { it.toIntOrNull() ?: return null }
            if (numbers.isEmpty()) return null
            return Version(numbers, preRelease = core.contains('-'))
        }
    }
}
