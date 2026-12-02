package pt.walintel.ui.update

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.data.clearAndAwait
import pt.walintel.data.own
import pt.walintel.update.DownloadVerificationException
import pt.walintel.update.FakeDownloader
import pt.walintel.update.FakeInstaller
import pt.walintel.update.FakeSource
import pt.walintel.update.InstallEvents
import pt.walintel.update.InstallOutcome
import pt.walintel.update.MutableClock
import pt.walintel.update.SampleAvailable
import pt.walintel.update.UpdateCheck
import pt.walintel.update.UpdateConfig
import pt.walintel.update.UpdatePolicy
import pt.walintel.update.memorySettings
import java.io.File
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class UpdateViewModelTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val source = FakeSource(SampleAvailable)
    private val downloader = FakeDownloader()
    private val installer = FakeInstaller()
    private val settings = memorySettings()
    private val clock = MutableClock()
    private val events = InstallEvents()
    private val store = ViewModelStore()
    private lateinit var dir: File

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        dir = tmp.newFolder("updates")
    }

    @After
    fun tearDown() {
        store.clearAndAwait()
        Dispatchers.resetMain()
    }

    private fun viewModel() = store.own(
        UpdateViewModel(
            source = source,
            policy = UpdatePolicy(settings, clock),
            downloader = downloader,
            installer = installer,
            events = events,
            config = UpdateConfig(currentVersion = "0.1.0", dir = dir),
        ),
    )

    @Test
    fun availableThenUpdateShowsProgressAndInstallsTheFile() = runTest {
        val vm = viewModel()
        vm.checkNow()
        assertEquals(UpdateDialogState.Available("0.1.1", SampleAvailable.notes), vm.state.first { it.dialog != null }.dialog)

        vm.update()
        downloader.started.await()
        assertEquals(UpdateDialogState.Downloading("0.1.1", 2, 4), vm.state.value.dialog)

        downloader.gate.complete(Unit)
        assertEquals(File(dir, "WalIntel-0.1.1.apk"), installer.installed.await())
        assertEquals(UpdateDialogState.Installing("0.1.1"), vm.state.first { it.dialog is UpdateDialogState.Installing }.dialog)
    }

    @Test
    fun cancellingHalfwayDoesNotInstall() = runTest {
        val vm = viewModel()
        vm.checkNow()
        vm.state.first { it.dialog is UpdateDialogState.Available }
        vm.update()
        downloader.started.await()

        vm.cancel()
        downloader.cancelled.await()
        downloader.gate.complete(Unit)

        assertNull(vm.state.value.dialog)
        assertEquals(0, installer.installCalls)
    }

    @Test
    fun withoutPermissionItAsksForItAndGoesOnOnceGranted() = runTest {
        installer.allowed = false
        val vm = viewModel()
        vm.checkNow()
        vm.state.first { it.dialog is UpdateDialogState.Available }

        vm.update()
        assertEquals(UpdateDialogState.NeedsPermission, vm.state.value.dialog)
        assertFalse(downloader.started.isCompleted)

        vm.openPermissionSettings()
        assertEquals(1, installer.permissionSettingsOpened)

        // Back from the system screen without granting: still asking.
        vm.onResume()
        assertEquals(UpdateDialogState.NeedsPermission, vm.state.value.dialog)

        installer.allowed = true
        vm.onResume()
        downloader.started.await()
        assertIs<UpdateDialogState.Downloading>(vm.state.value.dialog)
    }

    @Test
    fun permissionSettingsThatCannotOpenSayTheInstallFailed() = runTest {
        for (error in listOf(ActivityNotFoundException("none"), SecurityException("refused"))) {
            installer.allowed = false
            installer.permissionSettingsError = error
            val vm = viewModel()
            vm.checkNow()
            vm.state.first { it.dialog is UpdateDialogState.Available }
            vm.update()

            vm.openPermissionSettings()
            assertEquals(UpdateDialogState.InstallFailed, vm.state.value.dialog)
        }
    }

    @Test
    fun manualCheckSaysUpToDateOrThatItFailed() = runTest {
        source.result = UpdateCheck.UpToDate
        val vm = viewModel()
        vm.checkNow()
        assertEquals(UpdateDialogState.UpToDate("0.1.0"), vm.state.first { it.dialog != null }.dialog)
        vm.dismissDialog()

        source.error = IOException("offline")
        vm.checkNow()
        assertEquals(UpdateDialogState.CheckFailed, vm.state.first { it.dialog != null }.dialog)
        vm.dismissDialog()

        source.error = null
        source.result = UpdateCheck.Unavailable("0.1.1")
        vm.checkNow()
        assertEquals(UpdateDialogState.AvailableWithoutApk("0.1.1"), vm.state.first { it.dialog != null }.dialog)
    }

    @Test
    fun aFailedDownloadSaysWhy() = runTest {
        downloader.failWith = DownloadVerificationException("hash")
        val vm = viewModel()
        vm.checkNow()
        vm.state.first { it.dialog is UpdateDialogState.Available }
        vm.update()
        downloader.gate.complete(Unit)

        val dialog = vm.state.first { it.dialog is UpdateDialogState.DownloadFailed }.dialog
        assertEquals(UpdateDialogState.DownloadFailed(DownloadFailure.VERIFICATION), dialog)
        assertEquals(0, installer.installCalls)
    }

    @Test
    fun checkOnOpenShowsTheBannerOnceAndIsSilentOnFailure() = runTest {
        val vm = viewModel()
        vm.checkOnOpen()
        assertEquals("0.1.1", vm.state.first { it.banner != null }.banner)
        assertNull(vm.state.value.dialog)

        vm.dismissBanner()
        assertNull(vm.state.value.banner)
        assertTrue(UpdatePolicy(settings, clock).let { !it.shouldNotify("0.1.1") })

        // Another open the same day does not ask again.
        val again = viewModel()
        again.checkOnOpen()
        assertEquals(1, source.calls)

        // A failing automatic check shows nothing.
        settings.setLastUpdateCheck(null)
        source.error = IOException("offline")
        val failing = viewModel()
        failing.checkOnOpen()
        assertEquals(2, source.calls)
        assertNull(failing.state.value.dialog)
        assertNull(failing.state.value.banner)
    }

    @Test
    fun theBannerStartsTheUpdate() = runTest {
        val vm = viewModel()
        vm.checkOnOpen()
        vm.state.first { it.banner != null }

        vm.update()
        downloader.started.await()
        assertIs<UpdateDialogState.Downloading>(vm.state.value.dialog)
        assertNull(vm.state.value.banner)
    }

    private suspend fun installing(): UpdateViewModel {
        val vm = viewModel()
        vm.checkNow()
        vm.state.first { it.dialog is UpdateDialogState.Available }
        vm.update()
        downloader.gate.complete(Unit)
        vm.state.first { it.dialog is UpdateDialogState.Installing }
        return vm
    }

    @Test
    fun aFailedInstallSaysSo() = runTest {
        val vm = installing()
        events.report(InstallOutcome.Failed("conflito"))
        // The system's own text ("conflito") is only logged; the dialog says it generically.
        assertEquals(UpdateDialogState.InstallFailed, vm.state.first { it.dialog is UpdateDialogState.InstallFailed }.dialog)
    }

    @Test
    fun anInstallTheUserAbortedJustCloses() = runTest {
        val vm = installing()
        events.report(InstallOutcome.Aborted)
        vm.state.first { it.dialog == null }
    }

    @Test
    fun installingWithNoAnswerCanBeClosedAndUpdatedAgain() = runTest {
        val vm = installing()
        vm.dismissDialog()
        assertNull(vm.state.value.dialog)

        // «Atualizar» again goes through (the downloader reuses the file it already has).
        vm.update()
        vm.state.first { it.dialog is UpdateDialogState.Installing }
        assertEquals(2, installer.installCalls)
    }

    @Test
    fun aConfirmationArrivingInTheForegroundOpensAtOnce() = runTest {
        val vm = installing()
        vm.onResume()
        val confirm = Intent("android.content.pm.action.CONFIRM_INSTALL")
        events.requestConfirmation(confirm)
        assertEquals(listOf(confirm), installer.confirmationsOpened)
        // Taken: coming back from the system screen does not open it twice.
        vm.onPause()
        vm.onResume()
        assertEquals(1, installer.confirmationsOpened.size)
    }

    @Test
    fun aConfirmationArrivingInTheBackgroundOpensOnResume() = runTest {
        val vm = installing()
        vm.onPause()
        val confirm = Intent("android.content.pm.action.CONFIRM_INSTALL")
        events.requestConfirmation(confirm)
        assertEquals(emptyList(), installer.confirmationsOpened)

        vm.onResume()
        assertEquals(listOf(confirm), installer.confirmationsOpened)
    }

    @Test
    fun aConfirmationThatCannotOpenSaysTheInstallFailed() = runTest {
        installer.confirmationError = ActivityNotFoundException("none")
        val vm = installing()
        vm.onResume()
        events.requestConfirmation(Intent("android.content.pm.action.CONFIRM_INSTALL"))
        assertEquals(UpdateDialogState.InstallFailed, vm.state.value.dialog)
    }

    @Test
    fun closingWhileInstallingDropsAStaleConfirmation() = runTest {
        val vm = installing()
        events.requestConfirmation(Intent("android.content.pm.action.CONFIRM_INSTALL"))
        vm.dismissDialog()
        vm.onResume()
        assertEquals(emptyList(), installer.confirmationsOpened)
        assertNull(events.pendingConfirmation.value)
    }

    @Test
    fun anInstallOutcomeWithNoInstallRunningIsIgnored() = runTest {
        val vm = viewModel()
        events.report(InstallOutcome.Failed("antigo"))
        assertNull(vm.state.value.dialog)
    }

    @Test
    fun oldApksAreCleanedUpOnStart() = runTest {
        File(dir, "WalIntel-0.0.9.apk").writeText("old")
        File(dir, "WalIntel-0.1.0.apk.part").writeText("old")
        val vm = viewModel()
        vm.awaitCleanup()
        assertEquals(emptyList(), dir.list().orEmpty().toList())
    }
}
