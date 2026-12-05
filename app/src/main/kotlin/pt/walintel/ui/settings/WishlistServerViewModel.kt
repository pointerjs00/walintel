package pt.walintel.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import pt.walintel.core.wishlist.API_VERSION
import pt.walintel.data.ServerConfig
import pt.walintel.data.SettingsRepository
import pt.walintel.wishlist.ApiError
import pt.walintel.wishlist.WishlistRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject

/** What the last «Testar ligação» says. */
sealed interface ServerStatus {
    data class Connected(val version: String) : ServerStatus
    data object Unreachable : ServerStatus
    data object WrongCode : ServerStatus
    data object UpdateServer : ServerStatus
    data object UpdateApp : ServerStatus

    /** The address is not an `https://` one (the code travels in every request). */
    data object NotHttps : ServerStatus

    /** The server's own pt-PT text for any other answer. */
    data class Other(val text: String) : ServerStatus
}

/** One store's reading health over the last 7 days; [failingSince] is the day it started failing. */
data class StoreHealthRow(val store: String, val ok: Int, val reads: Int, val failingSince: LocalDate?)

data class WishlistServerUiState(
    val url: String = "",
    val token: String = "",
    /** A server is saved on this phone. */
    val configured: Boolean = false,
    val testing: Boolean = false,
    val status: ServerStatus? = null,
    val health: List<StoreHealthRow> = emptyList(),
    /** «Lembrar preços por confirmar»: the daily reminder is on. */
    val reminder: Boolean = true,
) {
    val canTest: Boolean get() = url.isNotBlank() && token.isNotBlank() && !testing
}

@HiltViewModel
class WishlistServerViewModel @Inject constructor(
    private val repository: WishlistRepository,
    private val settings: SettingsRepository,
    private val clock: Clock,
) : ViewModel() {
    private val fields = MutableStateFlow(Fields())
    private val outcome = MutableStateFlow(Outcome())
    private var edited = false
    private var prefilled = false

    /** Only for tests, whose fake server speaks plain http. The app has no cleartext exceptions. */
    internal var allowCleartext = false

    private data class Fields(val url: String = "", val token: String = "")
    private data class Outcome(
        val testing: Boolean = false,
        val status: ServerStatus? = null,
        val health: List<StoreHealthRow> = emptyList(),
    )

    val state: StateFlow<WishlistServerUiState> = combine(fields, outcome, settings.wishlistServer, settings.wishlistPhoneReminder) { f, o, saved, reminder ->
        WishlistServerUiState(f.url, f.token, saved != null, o.testing, o.status, o.health, reminder)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WishlistServerUiState())

    init {
        viewModelScope.launch {
            val saved = settings.wishlistServer.first() ?: return@launch
            if (!edited) {
                fields.value = Fields(saved.url, saved.token)
                loadHealth()
            }
        }
    }

    /** The pairing link's address and code fill the fields; nothing is saved until the test passes. */
    fun prefill(url: String?, token: String?) {
        if (prefilled || (url == null && token == null)) return
        // Once only: a restarted composition must not undo the edits, the result or «Desligar».
        prefilled = true
        viewModelScope.launch {
            val saved = settings.wishlistServer.first()
            if (saved != null && saved.url == url?.let { normalizeAddress(it, allowCleartext) } && saved.token == token) return@launch
            edited = true
            fields.value = Fields(url.orEmpty(), token.orEmpty())
            outcome.value = Outcome()
        }
    }

    fun setUrl(value: String) {
        edited = true
        fields.update { it.copy(url = value) }
    }

    fun setToken(value: String) {
        edited = true
        fields.update { it.copy(token = value) }
    }

    /** Saves the server only if the connection passes; then syncs and shows the stores' health. */
    fun test() {
        val f = fields.value
        if (f.url.isBlank() || f.token.isBlank() || outcome.value.testing) return
        viewModelScope.launch {
            val address = normalizeAddress(f.url, allowCleartext)
            if (address == null) {
                outcome.update { it.copy(status = ServerStatus.NotHttps) }
                return@launch
            }
            outcome.update { it.copy(testing = true) }
            val config = ServerConfig(address, f.token.trim())
            val result = repository.connect(config)
            result.onSuccess { info ->
                fields.value = Fields(config.url, config.token)
                outcome.update { it.copy(testing = false, status = ServerStatus.Connected(info.version)) }
                loadHealth()
            }.onFailure { e ->
                outcome.update { it.copy(testing = false, status = (e as? ApiError).toStatus()) }
            }
        }
    }

    /** Turns the daily «preços por confirmar» reminder on or off. */
    fun setReminder(on: Boolean) {
        viewModelScope.launch { settings.setWishlistPhoneReminder(on) }
    }

    /** Forgets the server and the local copy of its lists. */
    fun disconnect() {
        viewModelScope.launch {
            repository.disconnect()
            edited = true
            fields.value = Fields()
            outcome.value = Outcome()
        }
    }

    private suspend fun loadHealth() {
        val rows = repository.storeHealth().getOrNull().orEmpty().map {
            StoreHealthRow(
                store = it.store,
                ok = it.ok7d,
                reads = it.reads7d,
                failingSince = it.failingSince?.let { ms -> Instant.ofEpochMilli(ms).atZone(clock.zone).toLocalDate() },
            )
        }
        outcome.update { it.copy(health = rows) }
    }
}

/**
 * The address to use for [typed], or null when it is not a valid `https://` one. An address typed
 * without a scheme gets `https://`; a trailing slash goes. [allowCleartext] only lets tests use http.
 */
internal fun normalizeAddress(typed: String, allowCleartext: Boolean = false): String? {
    val t = typed.trim()
    if (t.isEmpty() || t.any { it.isWhitespace() }) return null
    val full = (if (t.contains("://")) t else "https://$t").trimEnd('/')
    val secure = full.startsWith("https://", ignoreCase = true)
    if (!secure && !(allowCleartext && full.startsWith("http://", ignoreCase = true))) return null
    return if (full.toHttpUrlOrNull() != null) full else null
}

private fun ApiError?.toStatus(): ServerStatus = when (this) {
    is ApiError.Unauthorized -> ServerStatus.WrongCode
    is ApiError.Incompatible ->
        if (serverApiVersion != null && serverApiVersion > API_VERSION) ServerStatus.UpdateApp else ServerStatus.UpdateServer
    is ApiError.Http -> ServerStatus.Other(message)
    else -> ServerStatus.Unreachable
}
