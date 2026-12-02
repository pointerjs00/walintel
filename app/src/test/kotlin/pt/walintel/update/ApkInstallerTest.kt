package pt.walintel.update

import android.app.Application
import android.content.Intent
import android.content.pm.PackageInstaller
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ApkInstallerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val installer = ApkInstaller(app)

    @Test
    fun canInstallFollowsTheUnknownSourcesPermission() {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        assertFalse(installer.canInstall())
        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        assertTrue(installer.canInstall())
    }

    @Test
    fun permissionSettingsOpenForThisApp() {
        installer.openInstallPermissionSettings()
        val intent = assertNotNull(shadowOf(app).nextStartedActivity)
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, intent.action)
        assertEquals("package:${app.packageName}", intent.dataString)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun installWritesTheApkIntoAFullInstallSession() = runTest {
        val apk = File(tmp.root, "WalIntel-0.1.1.apk").apply { writeBytes(ByteArray(64) { it.toByte() }) }

        installer.install(apk)

        val session = app.packageManager.packageInstaller.allSessions.single()
        assertEquals(app.packageName, session.appPackageName)
    }

    @Test
    fun pendingUserActionKeepsTheConfirmationForTheForeground() {
        val confirm = Intent("android.content.pm.action.CONFIRM_INSTALL")
        val result = Intent()
            .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
            .putExtra(Intent.EXTRA_INTENT, confirm)
        val events = InstallEvents()

        handleInstallResult(result, events)

        // Not started from the background: kept, and taken once.
        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals("android.content.pm.action.CONFIRM_INSTALL", events.takeConfirmation()?.action)
        assertNull(events.takeConfirmation())
    }

    @Test
    fun aFinalOutcomeDropsAPendingConfirmation() {
        val events = InstallEvents()
        events.requestConfirmation(Intent("android.content.pm.action.CONFIRM_INSTALL"))
        handleInstallResult(Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED), events)
        assertNull(events.pendingConfirmation.value)
    }

    @Test
    fun theConfirmationOpensInANewTask() {
        installer.openConfirmation(Intent("android.content.pm.action.CONFIRM_INSTALL"))
        val started = assertNotNull(shadowOf(app).nextStartedActivity)
        assertEquals("android.content.pm.action.CONFIRM_INSTALL", started.action)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun outcomesAreReported() = runTest {
        val events = InstallEvents()
        val seen = mutableListOf<InstallOutcome>()
        val job = launch { events.outcomes.collect { seen += it } }
        runCurrent()

        fun send(status: Int, message: String? = null) = handleInstallResult(
            Intent().putExtra(PackageInstaller.EXTRA_STATUS, status).putExtra(PackageInstaller.EXTRA_STATUS_MESSAGE, message),
            events,
        )
        send(PackageInstaller.STATUS_FAILURE_ABORTED)
        send(PackageInstaller.STATUS_FAILURE_CONFLICT, "conflito")
        send(PackageInstaller.STATUS_SUCCESS)
        runCurrent()

        assertEquals(listOf(InstallOutcome.Aborted, InstallOutcome.Failed("conflito"), InstallOutcome.Succeeded), seen)
        assertNull(shadowOf(app).nextStartedActivity)
        job.cancel()
    }
}
