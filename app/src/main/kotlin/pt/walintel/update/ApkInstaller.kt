package pt.walintel.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

interface Installer {
    /** Whether the user let the app install packages («Instalar apps desconhecidas»). */
    fun canInstall(): Boolean

    /**
     * Opens the system's «Instalar apps desconhecidas» for this app. Throws
     * [android.content.ActivityNotFoundException] or [SecurityException] if it cannot be opened.
     */
    fun openInstallPermissionSettings()

    /** Hands [apk] to the system; the outcome arrives later through [InstallEvents]. */
    suspend fun install(apk: File)

    /**
     * Opens the system's install confirmation; call it with the app in the foreground. Throws
     * [android.content.ActivityNotFoundException] or [SecurityException] if it cannot be opened.
     */
    fun openConfirmation(confirm: Intent)
}

class ApkInstaller @Inject constructor(@ApplicationContext private val context: Context) : Installer {
    override fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    override fun openInstallPermissionSettings() {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    override fun openConfirmation(confirm: Intent) {
        context.startActivity(Intent(confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /**
     * Writes [apk] into a [PackageInstaller.SessionParams.MODE_FULL_INSTALL] session and commits
     * it. From API 31 it asks not to need the user's confirmation (granted only when this app is
     * the installer of record); otherwise [InstallResultReceiver] opens the system's confirmation.
     */
    override suspend fun install(apk: File) = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            try {
                apk.inputStream().use { input ->
                    session.openWrite("base.apk", 0, apk.length()).use { output ->
                        input.copyTo(output)
                        session.fsync(output)
                    }
                }
                // Explicit (our own receiver), and mutable: the installer adds the status extras.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                val callback = PendingIntent.getBroadcast(
                    context,
                    id,
                    Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName),
                    flags,
                )
                session.commit(callback.intentSender)
            } catch (e: Throwable) {
                session.abandon()
                throw e
            }
        }
    }
}

sealed interface InstallOutcome {
    data object Succeeded : InstallOutcome

    /** The user said no in the system's confirmation. */
    data object Aborted : InstallOutcome

    data class Failed(val message: String?) : InstallOutcome
}

/**
 * From [InstallResultReceiver] to whoever is showing the update: the outcomes, and the system's
 * confirmation screen waiting to be opened.
 *
 * The receiver does not open the confirmation itself: from the background (Android 10+) the
 * system may silently block it. It is kept here, and the updater opens it while the app is in
 * the foreground (now, or when the user comes back).
 */
@Singleton
class InstallEvents @Inject constructor() {
    private val flow = MutableSharedFlow<InstallOutcome>(extraBufferCapacity = 8)
    val outcomes: SharedFlow<InstallOutcome> = flow.asSharedFlow()

    private val confirmation = MutableStateFlow<Intent?>(null)

    /** The confirmation not opened yet, or null. */
    val pendingConfirmation: StateFlow<Intent?> = confirmation.asStateFlow()

    fun report(outcome: InstallOutcome) {
        // A finished session needs no confirmation any more.
        confirmation.value = null
        flow.tryEmit(outcome)
    }

    fun requestConfirmation(intent: Intent) {
        confirmation.value = intent
    }

    /** Takes the pending confirmation, so it is opened once only. */
    fun takeConfirmation(): Intent? = confirmation.getAndUpdate { null }
}
