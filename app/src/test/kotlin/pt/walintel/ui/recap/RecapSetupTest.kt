package pt.walintel.ui.recap

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.os.Looper
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.foundation.layout.Column
import androidx.core.app.ActivityOptionsCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import pt.walintel.data.SettingsRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.TipRepository
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.own
import pt.walintel.recap.RecapScheduler
import pt.walintel.recap.resetWorkManager
import pt.walintel.ui.theme.WalIntelTheme
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The recap's switch (Definições) and card (Análise), and how they ask for the permission. */
@RunWith(RobolectricTestRunner::class)
class RecapSetupTest {
    @get:Rule(order = 0)
    val tmp = TemporaryFolder()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val settingsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = ViewModelStore()
    private lateinit var db: WalIntelDatabase
    private lateinit var settings: SettingsRepository
    private lateinit var viewModel: RecapSetupViewModel

    /** How the system's dialog answers, and how many times it was shown. */
    private var grant = true
    private var asked = 0

    private val registryOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                assertEquals<Any?>(Manifest.permission.POST_NOTIFICATIONS, input)
                asked++
                if (grant) shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
                dispatchResult(requestCode, grant)
            }
        }
    }

    @Before
    fun setUp() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        WorkManagerTestInitHelper.initializeTestWorkManager(app, Configuration.Builder().build())
        db = TestDatabase.create()
        settings = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = settingsScope) { File(tmp.root, "settings.preferences_pb") },
        )
        viewModel = store.own(
            RecapSetupViewModel(settings, TipRepository(db.dismissedTipDao(), TestClock), RecapScheduler(app, settings)),
        )
    }

    @After
    fun tearDown() {
        closeAfterViewModels(db, store)
        // A write started by the view model finishes on the main thread: keep it going meanwhile.
        val writes = settingsScope.coroutineContext.job
        writes.cancel()
        while (!writes.isCompleted) shadowOf(Looper.getMainLooper()).idle()
        resetWorkManager()
    }

    private fun start() {
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner) {
                WalIntelTheme {
                    Column {
                        RecapPermissionCard(Modifier, viewModel)
                        RecapSwitch(viewModel)
                    }
                }
            }
        }
        waitUntil { viewModel.state.value.loaded }
    }

    private fun switch() = compose.onNodeWithText("Resumo do mês")

    private fun enabled() = runBlocking { settings.recapNotifications.first() }

    private fun scheduled() = WorkManager.getInstance(app).getWorkInfosForUniqueWork(RecapScheduler.WORK_NAME)
        .get(5, TimeUnit.SECONDS).any { !it.state.isFinished }

    /**
     * Waits for DataStore and Room, which answer on their own threads and come back on the main
     * one.
     */
    private fun waitUntil(condition: () -> Boolean) {
        compose.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            condition()
        }
        compose.waitForIdle()
    }

    @Test
    fun activatingFromTheCardAsksOnceAndPutsTheCardAway() {
        start()
        compose.onNodeWithText("Recebe o resumo do mês no dia 1").assertIsDisplayed()
        // On in the settings, but nothing would arrive: the switch says so.
        switch().assertIsOff()

        compose.onNodeWithText("Ativar").performClick()

        waitUntil { scheduled() }
        assertEquals(1, asked)
        // The real dialog pauses and resumes the activity, which is when the switch looks again.
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        switch().assertIsOn()
        compose.onNodeWithText("Recebe o resumo do mês no dia 1").assertDoesNotExist()
    }

    @Test
    fun theDismissedCardDoesNotComeBack() {
        start()
        compose.onNodeWithContentDescription("Dispensar o cartão").performClick()
        waitUntil { viewModel.state.value.cardDismissed }
        compose.onNodeWithText("Ativar").assertDoesNotExist()
        assertEquals(0, asked)
        assertEquals(setOf("recap-permission"), runBlocking { db.dismissedTipDao().observeAll().first().map { it.key }.toSet() })
    }

    @Test
    fun turningTheSwitchOffCancelsTheCheckAndOnAgainSchedulesIt() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        start()
        switch().assertIsOn()

        switch().performClick()
        waitUntil { !viewModel.state.value.enabled }
        switch().assertIsOff()
        assertFalse(enabled())
        assertFalse(scheduled())

        switch().performClick()
        waitUntil { viewModel.state.value.enabled && scheduled() }
        switch().assertIsOn()
        assertEquals(0, asked)
    }

    @Test
    fun refusingLeavesTheSwitchOffAndTheNextTryOpensTheAppsNotificationSettings() {
        grant = false
        runBlocking { settings.setRecapNotifications(false) }
        start()
        // Switched off by the user: the card does not insist.
        compose.onNodeWithText("Ativar").assertDoesNotExist()

        switch().performClick()
        waitUntil { viewModel.state.value.asked }
        assertEquals(1, asked)
        switch().assertIsOff()
        assertFalse(enabled())
        assertNull(shadowOf(compose.activity).nextStartedActivity)

        // Android would not show the dialog again (no rationale after asking).
        switch().performClick()
        compose.waitForIdle()
        assertEquals(1, asked)
        val opened = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, opened.action)
        assertEquals(app.packageName, opened.getStringExtra(Settings.EXTRA_APP_PACKAGE))

        // Allowed there: back in the app the recap is on.
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitUntil { viewModel.state.value.enabled }
        switch().assertIsOn()
    }

    @Test
    fun whileAndroidStillShowsTheDialogItIsAskedAgain() {
        grant = false
        runBlocking { settings.markNotificationsAsked() }
        shadowOf(app.packageManager).setShouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS, true)
        start()
        compose.onNodeWithText("Ativar").performClick()
        compose.waitForIdle()
        assertEquals(1, asked)
        assertNull(shadowOf(compose.activity).nextStartedActivity)
    }

    @Test
    fun aPhoneWithoutThatSettingsScreenDoesNotCrash() {
        runBlocking { settings.markNotificationsAsked() }
        shadowOf(app).checkActivities(true)
        start()
        compose.onNodeWithText("Ativar").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Ativar").assertIsDisplayed()
    }

    @Test
    fun settingsThatCannotBeWrittenDoNotCrash() {
        val broken = SettingsRepository(
            object : DataStore<Preferences> {
                override val data = flowOf(emptyPreferences())
                override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                    throw IOException("disk")
            },
        )
        val failing = store.own(
            RecapSetupViewModel(broken, TipRepository(db.dismissedTipDao(), TestClock), RecapScheduler(app, broken)),
        )
        failing.setEnabled(false)
        failing.markAsked()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(scheduled())
    }

    @Test
    @Config(sdk = [32])
    fun beforeAndroid13ThereIsNothingToAskForAndNoCard() {
        start()
        compose.onNodeWithText("Ativar").assertDoesNotExist()
        switch().assertIsOn()
        switch().performClick()
        waitUntil { !viewModel.state.value.enabled }
        switch().performClick()
        waitUntil { viewModel.state.value.enabled }
        assertEquals(0, asked)
    }

    @Test
    @Config(sdk = [32])
    fun beforeAndroid13BlockedNotificationsOpenTheSettings() {
        shadowOf(app.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
        start()
        switch().assertIsOff()
        switch().performClick()
        compose.waitForIdle()
        assertEquals(0, asked)
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, shadowOf(compose.activity).nextStartedActivity.action)
        assertTrue(enabled())
    }
}
