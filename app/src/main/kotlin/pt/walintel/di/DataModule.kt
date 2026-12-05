package pt.walintel.di

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import pt.walintel.analysis.BudgetLines
import pt.walintel.analysis.StoredBudgetLines
import pt.walintel.data.SeedMarker
import pt.walintel.data.SettingsRepository
import pt.walintel.data.db.BudgetDao
import pt.walintel.data.db.DismissedTipDao
import pt.walintel.data.db.RecurringStateDao
import pt.walintel.data.db.RefundLinkDao
import pt.walintel.data.db.WalIntelDatabase
import okhttp3.OkHttpClient
import pt.walintel.data.db.WishlistDao
import pt.walintel.importing.Importer
import pt.walintel.importing.StatementImporter
import pt.walintel.wishlist.WishlistApi
import pt.walintel.wishlist.WishlistJson
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

/** A scope that lives as long as the app, for work that must outlive any screen. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

/** The dispatcher for CPU work (e.g. grouping a long list); tests pass their own. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class DefaultDispatcher

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): WalIntelDatabase = WalIntelDatabase.open(context)

    @Provides
    fun budgetDao(db: WalIntelDatabase): BudgetDao = db.budgetDao()

    @Provides
    fun refundLinkDao(db: WalIntelDatabase): RefundLinkDao = db.refundLinkDao()

    @Provides
    fun recurringStateDao(db: WalIntelDatabase): RecurringStateDao = db.recurringStateDao()

    @Provides
    fun dismissedTipDao(db: WalIntelDatabase): DismissedTipDao = db.dismissedTipDao()

    @Provides
    fun wishlistDao(db: WalIntelDatabase): WishlistDao = db.wishlistDao()

    /** Its own client (10 s to connect: the server may be asleep behind Tailscale), sharing the app's pool. */
    @Provides
    @Singleton
    fun wishlistApi(client: OkHttpClient): WishlistApi = WishlistApi(
        client.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build(),
        WishlistJson,
    )

    @Provides
    @Singleton
    fun settingsDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            // A corrupt file is replaced by empty settings (the defaults) instead of failing reads.
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        ) { context.preferencesDataStoreFile("settings") }

    @Provides
    @Singleton
    @ApplicationScope
    fun applicationScope(): CoroutineScope = createApplicationScope()

    @Provides
    @DefaultDispatcher
    fun defaultDispatcher(): CoroutineDispatcher = Dispatchers.Default
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SeedModule {
    /** The "already seeded" flag lives with the settings (DataStore). */
    @Binds
    abstract fun seedMarker(impl: SettingsRepository): SeedMarker
}

/**
 * The import summary's budget lines, read from the database (kept apart from [ImportModule], which
 * tests replace).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class BudgetLinesModule {
    @Binds
    abstract fun budgetLines(impl: StoredBudgetLines): BudgetLines
}

@Module
@InstallIn(SingletonComponent::class)
abstract class ImportModule {
    @Binds
    abstract fun importer(impl: StatementImporter): Importer
}

/**
 * The app-wide scope. A failing child (e.g. start-up seeding) is logged and never crashes the
 * app; the SupervisorJob keeps the scope alive for the next launch.
 */
fun createApplicationScope(
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    onError: (Throwable) -> Unit = { Log.e("WalIntel", "Background work failed", it) },
): CoroutineScope = CoroutineScope(
    SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, error -> onError(error) },
)
