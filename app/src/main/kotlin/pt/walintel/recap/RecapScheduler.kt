package pt.walintel.recap

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.await
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pt.walintel.data.SettingsRepository
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Keeps the daily [RecapWorker] check scheduled while the month recap is on. */
@Singleton
class RecapScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
) {
    /** One change at a time, so the schedule always ends up matching the last setting written. */
    private val mutex = Mutex()

    /**
     * At start-up: schedules the check if the recap is on (keeping one already there), or cancels
     * it.
     */
    suspend fun sync() = mutex.withLock { schedule(settings.recapNotifications.first()) }

    /**
     * Turns the recap on or off: stores it, and schedules or cancels the check. Turning it on (also
     * by allowing the notifications) checks right away too, for the first days of the month.
     */
    suspend fun setEnabled(enabled: Boolean): Unit = mutex.withLock {
        settings.setRecapNotifications(enabled)
        schedule(enabled)
        val workManager = WorkManager.getInstance(context)
        val operation = if (enabled) {
            // After one still running, which may have looked before the notifications were allowed.
            workManager.enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<RecapWorker>().build(),
            )
        } else {
            workManager.cancelUniqueWork(IMMEDIATE_WORK_NAME)
        }
        operation.await()
    }

    private suspend fun schedule(enabled: Boolean) {
        val workManager = WorkManager.getInstance(context)
        val operation = if (enabled) {
            workManager.enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<RecapWorker>(24, TimeUnit.HOURS).build(),
            )
        } else {
            workManager.cancelUniqueWork(WORK_NAME)
        }
        operation.await()
    }

    companion object {
        const val WORK_NAME = "month-recap"
        const val IMMEDIATE_WORK_NAME = "month-recap-now"
    }
}
