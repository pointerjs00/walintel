package pt.walintel.wishlist

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.await
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Keeps the hourly [WishlistSyncWorker] scheduled, and runs one on demand (app in the foreground). */
@Singleton
class WishlistScheduler @Inject constructor(@param:ApplicationContext private val context: Context) {
    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** At start-up: schedules the hourly job, keeping one already there. */
    suspend fun schedule() {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<WishlistSyncWorker>(1, TimeUnit.HOURS).setConstraints(constraints).build(),
        ).await()
    }

    /** One sync now; one already waiting or running is kept instead of piling up another. */
    suspend fun syncNow() {
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<WishlistSyncWorker>().setConstraints(constraints).build(),
        ).await()
    }

    companion object {
        const val WORK_NAME = "wishlist-sync"
        const val IMMEDIATE_WORK_NAME = "wishlist-sync-now"
    }
}
