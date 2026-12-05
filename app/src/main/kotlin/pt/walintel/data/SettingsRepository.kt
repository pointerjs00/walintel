package pt.walintel.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import pt.walintel.core.tips.TipThresholds
import pt.walintel.ui.theme.ThemeMode
import java.io.IOException
import java.time.YearMonth
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Whether the month recap is on, and the month last recorded (see
 * [SettingsRepository.readRecapStatus]).
 */
data class RecapStatus(val enabled: Boolean, val lastMonth: YearMonth?)

/** The user's own wishlist server: its address (https, over Tailscale) and its access code. Never logged. */
data class ServerConfig(val url: String, val token: String)

@Singleton
class SettingsRepository @Inject constructor(private val dataStore: DataStore<Preferences>) : SeedMarker {
    /**
     * The saved preferences, or none while the file cannot be read: a broken settings file must
     * never stop the app from starting (it falls back to the defaults). A read error is not the
     * end: the file is read again (backing off up to [MAX_RETRY_DELAY_MS]), so once it can be
     * read the saved values and later changes come through.
     */
    private val prefs: Flow<Preferences> = dataStore.data.retryWhen { error, attempt ->
        if (error !is IOException) return@retryWhen false
        if (attempt == 0L) emit(emptyPreferences())
        delay(minOf(FIRST_RETRY_DELAY_MS shl minOf(attempt, 10L).toInt(), MAX_RETRY_DELAY_MS))
        true
    }

    /** DARK when unset or unknown. */
    val themeMode: Flow<ThemeMode> = prefs
        .map { prefs -> ThemeMode.entries.firstOrNull { it.name == prefs[THEME_MODE] } ?: ThemeMode.DARK }
        .distinctUntilChanged()

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[THEME_MODE] = mode.name }
    }

    /** Epoch millis of the last update check, or null if never. */
    val lastUpdateCheck: Flow<Long?> = prefs.map { it[LAST_UPDATE_CHECK] }.distinctUntilChanged()

    suspend fun setLastUpdateCheck(epochMillis: Long?) {
        dataStore.edit { if (epochMillis == null) it.remove(LAST_UPDATE_CHECK) else it[LAST_UPDATE_CHECK] = epochMillis }
    }

    /** The newest version the user was already told about, or null. */
    val notifiedVersion: Flow<String?> = prefs.map { it[NOTIFIED_VERSION] }.distinctUntilChanged()

    suspend fun setNotifiedVersion(version: String?) {
        dataStore.edit { if (version == null) it.remove(NOTIFIED_VERSION) else it[NOTIFIED_VERSION] = version }
    }

    /**
     * The tip thresholds, each falling back to its [TipThresholds] default. Stored as three keys:
     * the two amounts in cents (Long) and the weekday factor as a Double.
     */
    val tipThresholds: Flow<TipThresholds> = prefs.map(::tipThresholdsOf).distinctUntilChanged()

    private fun tipThresholdsOf(prefs: Preferences): TipThresholds {
        val defaults = TipThresholds()
        return TipThresholds(
            smallSpendCents = prefs[TIP_SMALL_SPEND_CENTS] ?: defaults.smallSpendCents,
            paceMinAverageCents = prefs[TIP_PACE_MIN_AVERAGE_CENTS] ?: defaults.paceMinAverageCents,
            weekdayFactor = prefs[TIP_WEEKDAY_FACTOR] ?: defaults.weekdayFactor,
        )
    }

    suspend fun setTipThresholds(thresholds: TipThresholds) = updateTipThresholds { thresholds }

    /** Changes the stored thresholds in one step, so two changes in a row never undo each other. */
    suspend fun updateTipThresholds(change: (TipThresholds) -> TipThresholds) {
        dataStore.edit {
            val thresholds = change(tipThresholdsOf(it))
            it[TIP_SMALL_SPEND_CENTS] = thresholds.smallSpendCents
            it[TIP_PACE_MIN_AVERAGE_CENTS] = thresholds.paceMinAverageCents
            it[TIP_WEEKDAY_FACTOR] = thresholds.weekdayFactor
        }
    }

    /** Whether to notify the monthly recap; on when unset. */
    val recapNotifications: Flow<Boolean> = prefs.map { it[RECAP_NOTIFICATIONS] ?: true }.distinctUntilChanged()

    suspend fun setRecapNotifications(enabled: Boolean) {
        dataStore.edit { it[RECAP_NOTIFICATIONS] = enabled }
    }

    /**
     * The month whose recap was last notified (stored as "yyyy-MM"); null if none or unreadable.
     */
    val lastRecapMonth: Flow<YearMonth?> = prefs.map(::recapMonthOf).distinctUntilChanged()

    private fun recapMonthOf(prefs: Preferences): YearMonth? = prefs[LAST_RECAP_MONTH]?.let {
        try {
            YearMonth.parse(it)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    /**
     * What the recap check must be sure of, read once from the file. Unlike the flows above it
     * throws when the file cannot be read: the defaults would mean "on and never notified".
     */
    suspend fun readRecapStatus(): RecapStatus {
        val prefs = dataStore.data.first()
        return RecapStatus(enabled = prefs[RECAP_NOTIFICATIONS] ?: true, lastMonth = recapMonthOf(prefs))
    }

    suspend fun setLastRecapMonth(month: YearMonth?) {
        dataStore.edit { if (month == null) it.remove(LAST_RECAP_MONTH) else it[LAST_RECAP_MONTH] = month.toString() }
    }

    /** Whether the app asks for a fingerprint, face or PIN (see AppLock); on when unset. */
    val appLock: Flow<Boolean> = prefs.map { it[APP_LOCK] ?: true }.distinctUntilChanged()

    suspend fun setAppLock(enabled: Boolean) {
        dataStore.edit { it[APP_LOCK] = enabled }
    }

    /** Whether the notification permission was ever asked for (Android does not say). */
    val notificationsAsked: Flow<Boolean> = prefs.map { it[NOTIFICATIONS_ASKED] ?: false }.distinctUntilChanged()

    suspend fun markNotificationsAsked() {
        dataStore.edit { it[NOTIFICATIONS_ASKED] = true }
    }

    /** Whether the default categories and rules were already created (see [DatabaseSeeder]). */
    override suspend fun isSeeded(): Boolean = prefs.first()[SEEDED] == true

    override suspend fun markSeeded() {
        dataStore.edit { it[SEEDED] = true }
    }

    /** Whether the later default category [key] was already added (see [DatabaseSeeder]). */
    override suspend fun isAdded(key: String): Boolean = key in prefs.first()[ADDED_DEFAULTS].orEmpty()

    override suspend fun markAdded(key: String) {
        dataStore.edit { it[ADDED_DEFAULTS] = it[ADDED_DEFAULTS].orEmpty() + key }
    }

    /** The wishlist server, or null while the address or the code is missing. */
    val wishlistServer: Flow<ServerConfig?> = prefs.map { prefs ->
        val url = prefs[WISHLIST_URL]
        val token = prefs[WISHLIST_TOKEN]
        if (url.isNullOrBlank() || token.isNullOrBlank()) null else ServerConfig(url, token)
    }.distinctUntilChanged()

    suspend fun setWishlistServer(config: ServerConfig?) {
        dataStore.edit {
            if (config == null) {
                it.remove(WISHLIST_URL)
                it.remove(WISHLIST_TOKEN)
            } else {
                it[WISHLIST_URL] = config.url
                it[WISHLIST_TOKEN] = config.token
            }
        }
    }

    /** The id of the last server event handled, or null if none yet. */
    val wishlistEventCursor: Flow<Long?> = prefs.map { it[WISHLIST_EVENT_CURSOR] }.distinctUntilChanged()

    suspend fun setWishlistEventCursor(cursor: Long?) {
        dataStore.edit { if (cursor == null) it.remove(WISHLIST_EVENT_CURSOR) else it[WISHLIST_EVENT_CURSOR] = cursor }
    }

    /** Epoch millis of the last successful wishlist sync, or null. */
    val wishlistSyncedAt: Flow<Long?> = prefs.map { it[WISHLIST_SYNCED_AT] }.distinctUntilChanged()

    suspend fun setWishlistSyncedAt(epochMillis: Long?) {
        dataStore.edit { if (epochMillis == null) it.remove(WISHLIST_SYNCED_AT) else it[WISHLIST_SYNCED_AT] = epochMillis }
    }

    /** Whether to remind about prices waiting for a phone read. On unless turned off. */
    val wishlistPhoneReminder: Flow<Boolean> = prefs.map { it[WISHLIST_PHONE_REMINDER] ?: true }.distinctUntilChanged()

    suspend fun setWishlistPhoneReminder(on: Boolean) {
        dataStore.edit { it[WISHLIST_PHONE_REMINDER] = on }
    }

    /** Epoch millis of the last phone-read reminder shown, or null. */
    val wishlistPhoneRemindedAt: Flow<Long?> = prefs.map { it[WISHLIST_PHONE_REMINDED_AT] }.distinctUntilChanged()

    suspend fun setWishlistPhoneRemindedAt(at: Long) {
        dataStore.edit { it[WISHLIST_PHONE_REMINDED_AT] = at }
    }

    private companion object {
        val WISHLIST_URL = stringPreferencesKey("wishlist_url")
        val WISHLIST_TOKEN = stringPreferencesKey("wishlist_token")
        val WISHLIST_EVENT_CURSOR = longPreferencesKey("wishlist_event_cursor")
        val WISHLIST_PHONE_REMINDER = booleanPreferencesKey("wishlist_phone_reminder")
        val WISHLIST_PHONE_REMINDED_AT = longPreferencesKey("wishlist_phone_reminded_at")
        val WISHLIST_SYNCED_AT = longPreferencesKey("wishlist_synced_at")
        const val FIRST_RETRY_DELAY_MS = 500L
        const val MAX_RETRY_DELAY_MS = 30_000L
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LAST_UPDATE_CHECK = longPreferencesKey("last_update_check")
        val NOTIFIED_VERSION = stringPreferencesKey("notified_version")
        val SEEDED = booleanPreferencesKey("seeded")
        val ADDED_DEFAULTS = stringSetPreferencesKey("added_default_categories")
        val TIP_SMALL_SPEND_CENTS = longPreferencesKey("tip_small_spend_cents")
        val TIP_PACE_MIN_AVERAGE_CENTS = longPreferencesKey("tip_pace_min_average_cents")
        val TIP_WEEKDAY_FACTOR = doublePreferencesKey("tip_weekday_factor")
        val RECAP_NOTIFICATIONS = booleanPreferencesKey("recap_notifications")
        val LAST_RECAP_MONTH = stringPreferencesKey("last_recap_month")
        val NOTIFICATIONS_ASKED = booleanPreferencesKey("notifications_asked")
        val APP_LOCK = booleanPreferencesKey("app_lock")
    }
}
