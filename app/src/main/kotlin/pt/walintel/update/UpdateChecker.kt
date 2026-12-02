package pt.walintel.update

import kotlinx.coroutines.flow.first
import pt.walintel.BuildConfig
import pt.walintel.data.SettingsRepository
import java.io.File
import java.time.Clock
import java.time.Duration
import javax.inject.Inject

sealed interface UpdateCheck {
    data object UpToDate : UpdateCheck

    data class Available(val version: String, val notes: String, val asset: ReleaseAsset) : UpdateCheck

    /** A newer release ([version]) exists but has no APK to install yet. */
    data class Unavailable(val version: String) : UpdateCheck
}

/** Where updates come from; the view model only sees this, so tests pass a fake. */
interface UpdateSource {
    /** Network errors throw. */
    suspend fun check(current: String = BuildConfig.VERSION_NAME): UpdateCheck
}

class UpdateChecker @Inject constructor(private val releases: GitHubReleases) : UpdateSource {
    override suspend fun check(current: String): UpdateCheck {
        val release = releases.latest() ?: return UpdateCheck.UpToDate
        if (!isNewer(release.tagName, current)) return UpdateCheck.UpToDate
        val version = release.tagName.withoutV()
        val asset = release.assets.firstOrNull { it.name == apkName(version) } ?: return UpdateCheck.Unavailable(version)
        return UpdateCheck.Available(version, release.body.orEmpty().trim(), asset)
    }

    companion object {
        fun apkName(version: String) = "WalIntel-$version.apk"
    }
}

/**
 * When to look for updates by itself: when the app opens, at most once every [CHECK_EVERY], and
 * never telling about a version the user already dismissed (or an older one).
 */
class UpdatePolicy @Inject constructor(private val settings: SettingsRepository, private val clock: Clock) {
    suspend fun shouldCheckOnOpen(): Boolean {
        val last = settings.lastUpdateCheck.first() ?: return true
        val now = clock.millis()
        // A clock set back must not stop checks for days.
        return now < last || now - last >= CHECK_EVERY.toMillis()
    }

    suspend fun markChecked() = settings.setLastUpdateCheck(clock.millis())

    suspend fun shouldNotify(version: String): Boolean {
        val notified = settings.notifiedVersion.first() ?: return true
        return isNewer(version, notified)
    }

    suspend fun markNotified(version: String) = settings.setNotifiedVersion(version)

    companion object {
        val CHECK_EVERY: Duration = Duration.ofHours(24)
    }
}

/** The running version and the app-private folder downloads go to. */
data class UpdateConfig(val currentVersion: String, val dir: File)
