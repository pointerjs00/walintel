package pt.walintel.di

import android.content.Context
import android.os.SystemClock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import pt.walintel.data.SettingsRepository
import pt.walintel.security.AppLock
import pt.walintel.security.DeviceLock
import pt.walintel.security.SystemDeviceLock
import javax.inject.Singleton

/** The phone's screen lock; tests replace it (a Robolectric phone has none to offer). */
@Module
@InstallIn(SingletonComponent::class)
object DeviceLockModule {
    @Provides
    fun deviceLock(@ApplicationContext context: Context): DeviceLock = SystemDeviceLock(context)
}

@Module
@InstallIn(SingletonComponent::class)
object SecurityModule {
    @Provides
    @Singleton
    fun appLock(
        settings: SettingsRepository,
        deviceLock: DeviceLock,
        @ApplicationScope scope: CoroutineScope,
    ): AppLock = AppLock(settings.appLock, deviceLock, SystemClock::elapsedRealtime, scope)
}
