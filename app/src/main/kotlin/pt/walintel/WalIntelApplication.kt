package pt.walintel

import android.app.Application
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import pt.walintel.data.DatabaseSeeder
import pt.walintel.di.ApplicationScope
import pt.walintel.recap.RecapScheduler
import pt.walintel.security.AppLock
import pt.walintel.wishlist.WishlistScheduler
import javax.inject.Inject

/**
 * Starts the app's background work (the first seeding and the month recap's daily check) and
 * hands the process's foreground and background to the [AppLock].
 * WorkManager starts on demand with [workManagerConfiguration] (its default initializer is out of
 * the manifest), so Hilt builds the workers.
 */
@HiltAndroidApp
class WalIntelApplication : Application(), Configuration.Provider {
    @Inject lateinit var seeder: DatabaseSeeder

    @Inject lateinit var recapScheduler: RecapScheduler

    @Inject lateinit var wishlistScheduler: WishlistScheduler

    @Inject lateinit var workerFactory: HiltWorkerFactory

    /** Built at the first foreground, so a process started only for background work skips it. */
    @Inject lateinit var appLock: dagger.Lazy<AppLock>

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
        appScope.launch { wishlistScheduler.schedule() }
        // The lock follows the process (not an activity), so a rotation never counts as leaving.
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    appLock.get().onForeground()
                    // A fresh look at the wishlist each time the app comes forward; the UI never waits for it.
                    appScope.launch { wishlistScheduler.syncNow() }
                }

                override fun onStop(owner: LifecycleOwner) = appLock.get().onBackground()
            },
        )
    }
}
