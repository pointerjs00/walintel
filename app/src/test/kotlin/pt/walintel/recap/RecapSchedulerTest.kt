package pt.walintel.recap

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.walintel.data.SettingsRepository
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class RecapSchedulerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val settingsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var settings: SettingsRepository
    private lateinit var scheduler: RecapScheduler

    /**
     * The worker has its own tests: here it does nothing. A plain [Worker] on a [SynchronousExecutor]
     * (see [setUp]), so it runs and ends inside the call that enqueued it. A worker that ended later
     * on another thread (a `CoroutineWorker`, or a `Worker` on the default executor) sometimes did so
     * after [tearDown] had closed WorkManager's database: WorkManager's bookkeeping then failed in a
     * coroutine, and kotlinx-coroutines-test blamed the next test in the JVM that called `runTest`
     * («UncaughtExceptionsBeforeTest»).
     */
    private val idle = object : WorkerFactory() {
        override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker =
            object : Worker(appContext, workerParameters) {
                override fun doWork() = Result.success()
            }
    }

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            app,
            Configuration.Builder().setWorkerFactory(idle).setExecutor(SynchronousExecutor()).build(),
        )
        settings = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = settingsScope) { File(tmp.root, "settings.preferences_pb") },
        )
        scheduler = RecapScheduler(app, settings)
    }

    @After
    fun tearDown() {
        runBlocking { settingsScope.coroutineContext.job.cancelAndJoin() }
        resetWorkManager()
    }

    private fun active(): List<WorkInfo> =
        WorkManager.getInstance(app).getWorkInfosForUniqueWork(RecapScheduler.WORK_NAME).get(5, TimeUnit.SECONDS)
            .filterNot { it.state.isFinished }

    private fun immediate(): List<WorkInfo> =
        WorkManager.getInstance(app).getWorkInfosForUniqueWork(RecapScheduler.IMMEDIATE_WORK_NAME).get(5, TimeUnit.SECONDS)

    @Test
    fun startUpSchedulesOneDailyCheckAndKeepsIt() {
        runBlocking { scheduler.sync() }
        val first = active().single()
        assertEquals(TimeUnit.HOURS.toMillis(24), first.periodicityInfo?.repeatIntervalMillis)

        runBlocking { scheduler.sync() }
        assertEquals(first.id, active().single().id)
    }

    @Test
    fun turningItOnAlsoChecksRightAwayButStartUpDoesNot() {
        runBlocking { scheduler.sync() }
        assertEquals(0, immediate().size)

        runBlocking { scheduler.setEnabled(true) }
        assertEquals(1, immediate().size)
        // The daily check already scheduled stays.
        assertEquals(1, active().size)
    }

    @Test
    fun startUpSchedulesNothingWhenSwitchedOff() {
        runBlocking {
            settings.setRecapNotifications(false)
            scheduler.sync()
        }
        assertTrue(active().isEmpty())
    }

    @Test
    fun switchingOffCancelsAndSwitchingOnSchedulesAgain() {
        runBlocking {
            scheduler.sync()
            scheduler.setEnabled(false)
            assertFalse(settings.recapNotifications.first())
        }
        assertTrue(active().isEmpty())

        runBlocking {
            scheduler.setEnabled(true)
            assertTrue(settings.recapNotifications.first())
        }
        assertEquals(1, active().size)
    }
}
