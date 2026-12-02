package pt.walintel.update

import android.content.Intent
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pt.walintel.data.SettingsRepository
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

// Synthetic data and fakes only: nothing here talks to GitHub.

/** Preferences kept in memory, so tests need no file or IO thread. */
internal class MemoryDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    private val lock = Mutex()
    override val data: Flow<Preferences> = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        lock.withLock { transform(state.value).also { state.value = it } }
}

internal fun memorySettings() = SettingsRepository(MemoryDataStore())

/** A clock the test moves by hand. */
internal class MutableClock(var now: Instant = Instant.parse("2026-12-02T10:00:00Z")) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?): Clock = this
    override fun instant(): Instant = now
    fun advance(duration: Duration) {
        now = now.plus(duration)
    }
}

internal fun readResource(name: String): String =
    checkNotNull(UpdateFakes::class.java.classLoader?.getResource(name)) { "Missing $name" }.readText()

private object UpdateFakes

internal val SampleAsset = ReleaseAsset(
    name = "WalIntel-0.1.1.apk",
    browserDownloadUrl = "https://example.invalid/WalIntel-0.1.1.apk",
    size = 4,
    digest = null,
)

internal val SampleAvailable = UpdateCheck.Available("0.1.1", "- Notas de exemplo: uma melhoria inventada.", SampleAsset)

internal class FakeSource(var result: UpdateCheck = UpdateCheck.UpToDate, var error: Exception? = null) : UpdateSource {
    var calls = 0
    override suspend fun check(current: String): UpdateCheck {
        calls++
        error?.let { throw it }
        return result
    }
}

/** Reports half, waits for [gate], then writes the file and reports it all. */
internal class FakeDownloader : Downloader {
    val started = CompletableDeferred<Unit>()
    val gate = CompletableDeferred<Unit>()
    val cancelled = CompletableDeferred<Unit>()
    var failWith: Exception? = null

    override suspend fun download(asset: ReleaseAsset, dir: File, onProgress: (Long, Long) -> Unit): File {
        try {
            onProgress(asset.size / 2, asset.size)
            started.complete(Unit)
            gate.await()
            failWith?.let { throw it }
            onProgress(asset.size, asset.size)
            return File(dir, asset.name).apply { writeBytes(ByteArray(asset.size.toInt())) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            cancelled.complete(Unit)
            throw e
        }
    }
}

internal class FakeInstaller(var allowed: Boolean = true) : Installer {
    val installed = CompletableDeferred<File>()
    var installCalls = 0
    var permissionSettingsOpened = 0
    val confirmationsOpened = mutableListOf<Intent>()
    var confirmationError: RuntimeException? = null

    override fun openConfirmation(confirm: Intent) {
        confirmationError?.let { throw it }
        confirmationsOpened += confirm
    }

    override fun canInstall(): Boolean = allowed

    var permissionSettingsError: RuntimeException? = null

    override fun openInstallPermissionSettings() {
        permissionSettingsError?.let { throw it }
        permissionSettingsOpened++
    }

    override suspend fun install(apk: File) {
        installCalls++
        installed.complete(apk)
    }
}
