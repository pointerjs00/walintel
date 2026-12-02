package pt.walintel.di

import android.content.Context
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import pt.walintel.BuildConfig
import pt.walintel.update.ApkDownloader
import pt.walintel.update.ApkInstaller
import pt.walintel.update.Downloader
import pt.walintel.update.GitHubReleases
import pt.walintel.update.Installer
import pt.walintel.update.UpdateChecker
import pt.walintel.update.UpdateConfig
import pt.walintel.update.UpdateSource
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides
    @Singleton
    fun okHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    @Provides
    fun gitHubReleases(client: OkHttpClient): GitHubReleases = GitHubReleases(client)

    /** Downloads stay in the app's private cache, never in shared storage. */
    @Provides
    fun updateConfig(@ApplicationContext context: Context): UpdateConfig =
        UpdateConfig(currentVersion = BuildConfig.VERSION_NAME, dir = File(context.cacheDir, "updates"))
}

@Module
@InstallIn(SingletonComponent::class)
abstract class UpdateModule {
    @Binds
    abstract fun downloader(impl: ApkDownloader): Downloader

    @Binds
    abstract fun installer(impl: ApkInstaller): Installer
}

/** Separate so Hilt tests can swap it for a source that never reaches GitHub. */
@Module
@InstallIn(SingletonComponent::class)
abstract class UpdateSourceModule {
    @Binds
    abstract fun source(impl: UpdateChecker): UpdateSource
}
