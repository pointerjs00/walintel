package pt.walintel

import android.app.Application
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import pt.walintel.data.DatabaseSeeder
import pt.walintel.di.ApplicationScope
import pt.walintel.recap.RecapScheduler
import javax.inject.Inject

/**
 * Starts the app's background work: the first seeding and the month recap's daily check.
 * WorkManager starts on demand with [workManagerConfiguration] (its default initializer is out of
 * the manifest), so Hilt builds the workers.
 */
@HiltAndroidApp
class WalIntelApplication : Application(), Configuration.Provider {
    @Inject lateinit var seeder: DatabaseSeeder

    @Inject lateinit var recapScheduler: RecapScheduler

    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject @ApplicationScope
    lateinit var appScope: CoroutineScope

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            // WorkManager checks its database on its own threads at every start. Without these, one
            // that cannot be opened would crash the app each time; the recap is not worth that.
            .setInitializationExceptionHandler { Log.e("WalIntel", "WorkManager could not start", it) }
            .setSchedulingExceptionHandler { Log.e("WalIntel", "WorkManager could not schedule", it) }
            .build()

    override fun onCreate() {
        super.onCreate()
        appScope.launch { seeder.seedIfEmpty() }
        appScope.launch { recapScheduler.sync() }
    }
}
