package pt.walintel.wishlist

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.walintel.recap.resetWorkManager
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class WishlistSchedulerTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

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
    }

    @After
    fun tearDown() = resetWorkManager()

    private fun active(): List<WorkInfo> =
        WorkManager.getInstance(app).getWorkInfosForUniqueWork(WishlistScheduler.WORK_NAME).get(5, TimeUnit.SECONDS)
            .filterNot { it.state.isFinished }

    @Test
    fun schedulesOneHourlyNetworkJobAndKeepsIt() {
        val scheduler = WishlistScheduler(app)
        runBlocking { scheduler.schedule() }
        val first = active().single()
        assertEquals(TimeUnit.HOURS.toMillis(1), first.periodicityInfo?.repeatIntervalMillis)
        assertEquals(NetworkType.CONNECTED, first.constraints.requiredNetworkType)

        runBlocking { scheduler.schedule() }
        assertEquals(first.id, active().single().id)
    }
}
