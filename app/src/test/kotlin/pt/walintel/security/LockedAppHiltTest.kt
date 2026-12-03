package pt.walintel.security

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.android.testing.UninstallModules
import kotlinx.coroutines.channels.Channel
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import pt.walintel.MainActivity
import pt.walintel.core.importing.ImportError
import pt.walintel.core.importing.ImportException
import pt.walintel.di.ImportModule
import pt.walintel.importing.Importer
import java.io.ByteArrayInputStream
import java.time.Duration
import javax.inject.Inject
import kotlin.test.assertContentEquals
import kotlin.test.assertNull

/**
 * The app on a phone with a screen lock: it opens on the lock screen, nothing of the app is
 * composed, and a file received by «Abrir com» waits and is imported once the user unlocks.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, qualifiers = "w400dp-h860dp")
@UninstallModules(ImportModule::class)
class LockedAppHiltTest {
    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    @Inject lateinit var appLock: AppLock

    private val imported = Channel<ByteArray>(Channel.UNLIMITED)

    @BindValue
    @JvmField
    val importer: Importer = Importer { bytes, _ ->
        imported.trySend(bytes)
        throw ImportException(ImportError.EMPTY)
    }

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        FakeDeviceLock.available = true
        hilt.inject()
    }

    @After
    fun tearDown() {
        FakeDeviceLock.available = false
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun aFileReceivedWhileLockedIsImportedAfterUnlocking() {
        val bytes = byteArrayOf(9, 8, 7)
        val uri = Uri.parse("content://pt.walintel.test/locked/1")
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(bytes))
        val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(uri)
        ActivityScenario.launch<MainActivity>(intent).use {
            compose.waitUntilAtLeastOneExists(hasText("Desbloquear"), timeoutMillis = 5_000)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            compose.onAllNodes(hasContentDescription("Definições")).fetchSemanticsNodes().let { check(it.isEmpty()) }
            assertNull(imported.tryReceive().getOrNull())

            appLock.unlocked()
            compose.waitUntilAtLeastOneExists(hasContentDescription("Definições"), timeoutMillis = 5_000)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertContentEquals(bytes, checkNotNull(imported.tryReceive().getOrNull()) { "No file reached the importer" })
        }
    }
}
