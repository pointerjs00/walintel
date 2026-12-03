package pt.walintel.ui.settings

import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import pt.walintel.data.SettingsRepository
import pt.walintel.security.AppLock
import pt.walintel.ui.lock.LockPromptResult
import java.io.File
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Turning «Bloquear a app» off is stored only after a successful prompt. */
@RunWith(RobolectricTestRunner::class)
class AppLockViewModelTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val settings by lazy {
        SettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "settings.preferences_pb") })
    }

    private val viewModel by lazy {
        AppLockViewModel(settings, { true }, AppLock(settings.appLock, { true }, { 0L }, scope))
    }

    @After
    fun tearDown() = scope.cancel()

    /**
     * Runs the main looper until the stored value is [expected] or a few seconds pass: the write
     * starts on viewModelScope and DataStore runs its transform back on the main thread.
     */
    private fun settleOn(expected: Boolean): Boolean {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (runBlocking { settings.appLock.first() } == expected) return expected
            Thread.sleep(20)
        }
        return runBlocking { settings.appLock.first() }
    }

    @Test
    fun aFailedOrCancelledPromptLeavesTheLockOn() {
        viewModel.onTurnOffPrompt(LockPromptResult(success = false, message = null))
        viewModel.onTurnOffPrompt(LockPromptResult(success = false, message = "Demasiadas tentativas."))
        // Nothing is written, so it stays on however long the looper runs.
        repeat(10) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        assertTrue(runBlocking { settings.appLock.first() })
    }

    @Test
    fun aSuccessfulPromptTurnsItOff() {
        viewModel.onTurnOffPrompt(LockPromptResult(success = true, message = null))
        assertFalse(settleOn(false))
    }
}
