package pt.walintel.recap

import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.WalIntelApplication
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/**
 * The real application: WorkManager starts on demand with Hilt's factory and the check is
 * scheduled.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = WalIntelApplication::class)
class RecapStartupTest {
    private val app = ApplicationProvider.getApplicationContext<WalIntelApplication>()

    @After
    fun tearDown() {
        // Start-up may still be scheduling: let it finish, or it would start WorkManager again.
        runBlocking { app.appScope.coroutineContext.job.children.toList().joinAll() }
        WorkManager.getInstance(app).cancelAllWork().result.get(5, TimeUnit.SECONDS)
        runBlocking { app.appScope.coroutineContext.job.cancelAndJoin() }
        resetWorkManager()
    }

    @Test
    fun startUpSchedulesTheDailyCheck() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        fun works() = WorkManager.getInstance(app).getWorkInfosForUniqueWork(RecapScheduler.WORK_NAME).get(5, TimeUnit.SECONDS)
        while (works().isEmpty() && System.nanoTime() < deadline) Thread.sleep(50)
        assertEquals(1, works().size)
    }

    @Test
    fun aWorkManagerThatCannotStartIsLoggedInsteadOfKillingTheApp() {
        val configuration = app.workManagerConfiguration
        assertNotNull(configuration.initializationExceptionHandler).accept(IllegalStateException("no database"))
        assertNotNull(configuration.schedulingExceptionHandler).accept(IllegalStateException("no database"))
    }

    @Test
    fun hiltBuildsTheWorker() {
        val worker = TestListenableWorkerBuilder<RecapWorker>(app).setWorkerFactory(app.workerFactory).build()
        assertIs<RecapWorker>(worker)
        // Without movements it does nothing, whatever the day.
        assertEquals(ListenableWorker.Result.success(), runBlocking { assertNotNull(worker).doWork() })
    }
}
