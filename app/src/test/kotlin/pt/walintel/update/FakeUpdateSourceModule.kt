package pt.walintel.update

import dagger.Module
import dagger.Provides
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import pt.walintel.di.UpdateSourceModule

/** Hilt tests (which start MainActivity, and with it the check on open) never reach GitHub. */
@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [UpdateSourceModule::class])
object FakeUpdateSourceModule {
    @Provides
    fun source(): UpdateSource = FakeSource(UpdateCheck.UpToDate)
}
