package pt.walintel.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import app.cash.turbine.test
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pt.walintel.ui.theme.ThemeMode
import java.io.File
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SettingsRepositoryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val file by lazy { File(tmp.root, "settings.preferences_pb") }

    private fun TestScope.repository() =
        SettingsRepository(PreferenceDataStoreFactory.create(scope = backgroundScope) { file })

    @Test
    fun themeDefaultsToDarkAndPersistsLight() = runTest {
        val settings = repository()
        settings.themeMode.test {
            assertEquals(ThemeMode.DARK, awaitItem())
            settings.setThemeMode(ThemeMode.LIGHT)
            assertEquals(ThemeMode.LIGHT, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun theAppLockIsOnByDefaultAndCanBeTurnedOff() = runTest {
        val settings = repository()
        assertTrue(settings.appLock.first())
        settings.setAppLock(false)
        assertFalse(settings.appLock.first())
    }

    @Test
    fun lightSurvivesANewDataStoreOnTheSameFile() {
        runTest { repository().setThemeMode(ThemeMode.LIGHT) }
        runTest { assertEquals(ThemeMode.LIGHT, repository().themeMode.first()) }
    }

    @Test
    fun aCorruptFileReadsAsDefaultsInsteadOfThrowing() = runTest {
        file.writeBytes(byteArrayOf(0x7f, 0x01, 0x02, 0x03, 0x04, 0x05))
        val settings = repository()
        assertEquals(ThemeMode.DARK, settings.themeMode.first())
        assertNull(settings.lastUpdateCheck.first())
        assertNull(settings.notifiedVersion.first())
    }

    /** A store whose first read fails with an IOException; later reads see [saved]. */
    private class FlakyStore(val saved: MutableStateFlow<Preferences>) : DataStore<Preferences> {
        var reads = 0

        override val data: Flow<Preferences> = flow {
            if (reads++ == 0) throw IOException("disk busy")
            emitAll(saved)
        }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            saved.value = transform(saved.value)
            return saved.value
        }
    }

    @Test
    fun aTransientReadErrorShowsTheDefaultThenKeepsFollowingTheFile() = runTest {
        val store = FlakyStore(MutableStateFlow(preferencesOf(stringPreferencesKey("theme_mode") to "LIGHT")))
        val settings = SettingsRepository(store)
        settings.themeMode.test {
            assertEquals(ThemeMode.DARK, awaitItem())
            assertEquals(ThemeMode.LIGHT, awaitItem())
            settings.setThemeMode(ThemeMode.SYSTEM)
            assertEquals(ThemeMode.SYSTEM, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun updateCheckAndNotifiedVersion() = runTest {
        val settings = repository()
        assertNull(settings.lastUpdateCheck.first())
        assertNull(settings.notifiedVersion.first())
        settings.setLastUpdateCheck(1_700_000_000_000)
        settings.setNotifiedVersion("0.2.0")
        assertEquals(1_700_000_000_000, settings.lastUpdateCheck.first())
        assertEquals("0.2.0", settings.notifiedVersion.first())
        settings.setNotifiedVersion(null)
        assertNull(settings.notifiedVersion.first())
    }

    @Test
    fun theSeededFlagStartsOffAndSurvivesANewDataStore() {
        runTest {
            val settings = repository()
            assertFalse(settings.isSeeded())
            settings.markSeeded()
            assertTrue(settings.isSeeded())
        }
        runTest { assertTrue(repository().isSeeded()) }
    }

    @Test
    fun addedDefaultsStartOffAndSurviveANewDataStore() {
        runTest {
            val settings = repository()
            assertFalse(settings.isAdded("meal_allowance"))
            settings.markAdded("meal_allowance")
            settings.markAdded("other")
            assertTrue(settings.isAdded("meal_allowance"))
        }
        runTest {
            val settings = repository()
            assertTrue(settings.isAdded("meal_allowance"))
            assertTrue(settings.isAdded("other"))
            assertFalse(settings.isAdded("unknown"))
        }
    }
}
