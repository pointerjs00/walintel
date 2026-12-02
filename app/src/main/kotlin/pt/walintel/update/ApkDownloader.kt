package pt.walintel.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject

/** The download is not the file the release describes (size, hash or name). */
class DownloadVerificationException(message: String) : IOException(message)

interface Downloader {
    /** Downloads [asset] into [dir], verified. [onProgress] gets (bytes so far, total). */
    suspend fun download(asset: ReleaseAsset, dir: File, onProgress: (Long, Long) -> Unit): File
}

/**
 * Downloads release APKs over https only ([allowCleartext] exists for tests against a local
 * MockWebServer). Without a `sha256:` digest on the asset, integrity rests on TLS (from the
 * GitHub API to the download, redirects included) and on Android's rule that an update must be
 * signed with the same key as the installed app.
 */
class ApkDownloader internal constructor(
    private val client: OkHttpClient,
    private val allowCleartext: Boolean,
) : Downloader {
    @Inject constructor(client: OkHttpClient) : this(client, allowCleartext = false)

    /**
     * Writes to `<name>.part` while hashing (SHA-256), then checks the size and, when the release
     * has a `sha256:` digest, the hash, and only then renames it. Any failure or cancellation
     * deletes the partial file. A file already in [dir] from an earlier try is reused when it
     * still checks out, and deleted otherwise.
     */
    override suspend fun download(asset: ReleaseAsset, dir: File, onProgress: (Long, Long) -> Unit): File {
        if (asset.size <= 0 || asset.size > MAX_APK_BYTES) {
            throw DownloadVerificationException("Unexpected size ${asset.size}")
        }
        // The name becomes a file name: nothing that could leave the folder.
        if (!SAFE_NAME.matches(asset.name)) throw DownloadVerificationException("Unexpected name")
        val url = asset.browserDownloadUrl.toHttpUrlOrNull() ?: throw DownloadVerificationException("Bad URL")
        if (!url.isHttps && !allowCleartext) throw DownloadVerificationException("Not https")
        val expectedHash = asset.digest
            ?.takeIf { it.startsWith(SHA256_PREFIX, ignoreCase = true) }
            ?.substring(SHA256_PREFIX.length)
            ?.lowercase()

        dir.mkdirs()
        val target = File(dir, asset.name)
        val part = File(dir, asset.name + ".part")
        if (withContext(Dispatchers.IO) { reusable(target, asset.size, expectedHash) }) {
            onProgress(asset.size, asset.size)
            return target
        }
        val context = currentCoroutineContext()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/octet-stream")
            .header("User-Agent", USER_AGENT)
            .build()
        try {
            val hash = client.newCall(request).await { response ->
                if (!response.isSuccessful) throw IOException("Download answered ${response.code}")
                // GitHub redirects to its storage; a redirect must not drop to plain http.
                if (!response.request.url.isHttps && !allowCleartext) throw DownloadVerificationException("Not https")
                val digest = MessageDigest.getInstance("SHA-256")
                var done = 0L
                var reported = -1L
                response.body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(BUFFER)
                        while (true) {
                            context.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            done += read
                            if (done > asset.size) throw DownloadVerificationException("Larger than ${asset.size}")
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            if (done - reported >= REPORT_EVERY || done == asset.size) {
                                reported = done
                                onProgress(done, asset.size)
                            }
                        }
                        output.fd.sync()
                    }
                }
                if (done != asset.size) throw DownloadVerificationException("Got $done of ${asset.size} bytes")
                digest.digest().joinToString("") { "%02x".format(it) }
            }
            if (expectedHash != null && hash != expectedHash) throw DownloadVerificationException("SHA-256 differs")
            target.delete()
            if (!part.renameTo(target)) throw IOException("Could not rename the download")
            return target
        } catch (e: Throwable) {
            part.delete()
            throw e
        }
    }

    /**
     * Whether [file] (a finished download in the app's private folder) is still the asset: the
     * size, and the hash when there is one. A file that is not is deleted.
     */
    private fun reusable(file: File, size: Long, expectedHash: String?): Boolean {
        if (!file.isFile) return false
        val ok = file.length() == size && (expectedHash == null || sha256(file) == expectedHash)
        if (!ok) file.delete()
        return ok
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        /** No APK of this app comes near this; anything larger is not ours. */
        const val MAX_APK_BYTES: Long = 200L * 1024 * 1024
        private const val BUFFER = 64 * 1024
        private const val REPORT_EVERY = 64 * 1024L
        private const val SHA256_PREFIX = "sha256:"
        private val SAFE_NAME = Regex("""WalIntel-[0-9A-Za-z.+-]+\.apk""")
    }
}
