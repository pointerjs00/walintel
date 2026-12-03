package pt.walintel.security

import dagger.Module
import dagger.Provides
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import pt.walintel.di.DeviceLockModule

/** Hilt tests run on a phone without a screen lock (so the app opens unlocked) unless they say so. */
object FakeDeviceLock : DeviceLock {
    @Volatile var available = false

    override fun isAvailable(): Boolean = available
}

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [DeviceLockModule::class])
object FakeDeviceLockModule {
    @Provides
    fun deviceLock(): DeviceLock = FakeDeviceLock
}
