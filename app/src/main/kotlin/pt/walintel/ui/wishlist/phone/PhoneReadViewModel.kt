package pt.walintel.ui.wishlist.phone

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.walintel.core.wishlist.OfferDto
import pt.walintel.core.wishlist.PhoneReadRequest
import pt.walintel.ui.wishlist.WishlistProblem
import pt.walintel.ui.wishlist.toProblem
import pt.walintel.wishlist.ApiError
import pt.walintel.wishlist.PhoneDueOffer
import pt.walintel.wishlist.WishlistRepository
import pt.walintel.wishlist.phone.PageRead
import pt.walintel.wishlist.phone.PhoneReadSession
import pt.walintel.wishlist.phone.readPageOffMain
import pt.walintel.wishlist.phone.SessionState
import java.time.Clock

/**
 * Holds the [PhoneReadSession] of «Atualizar preços», so it outlives the screen (a rotation, or
 * leaving and coming back) and picks up on the same offer. The targets are asked for once, when the
 * view model is made. Every event runs on the main thread (the session is not thread-safe).
 */
@HiltViewModel(assistedFactory = PhoneReadViewModel.Factory::class)
class PhoneReadViewModel internal constructor(
    private val offerIds: List<Long>,
    private val targets: suspend (List<Long>) -> List<PhoneDueOffer>,
    private val send: suspend (Long, PhoneReadRequest) -> Result<OfferDto>,
    private val saveManual: suspend (Long, Long) -> Result<OfferDto>,
    private val now: () -> Long,
    private val read: suspend (html: String, url: String) -> PageRead = readPageOffMain,
    private val checkServer: suspend () -> Result<Unit> = { Result.success(Unit) },
) : ViewModel() {
    @AssistedInject
    constructor(
        @Assisted offerIds: List<Long>,
        repository: WishlistRepository,
        clock: Clock,
    ) : this(
        offerIds, repository::phoneTargets, repository::phoneRead, repository::manualPrice, clock::millis,
        checkServer = { repository.checkServer().map { } },
    )

    @AssistedFactory
    interface Factory {
        fun create(offerIds: List<Long>): PhoneReadViewModel
    }

    private val session = MutableStateFlow<PhoneReadSession?>(null)
    private val _check = MutableStateFlow<ServerCheck>(ServerCheck.Checking)

    /** The server, checked once before any page is loaded; the session starts only once it [ServerCheck.Passed]. */
    val check: StateFlow<ServerCheck> = _check
    private val _notice = MutableStateFlow<WishlistProblem?>(null)

    // Kept for a session that arrives while the screen is in the background.
    private var pausedAt: Long? = null

    /** Why the last price written by hand was not saved, to show once (as on a product's page). */
    val notice: StateFlow<WishlistProblem?> = _notice

    fun noticeShown() {
        _notice.value = null
    }

    /** Null until the targets are known. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<SessionState?> = session
        .flatMapLatest { it?.state ?: flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        start()
    }

    /** «Tentar outra vez» after [ServerCheck.Unreachable]. */
    fun retryCheck() {
        if (_check.value == ServerCheck.Unreachable) start()
    }

    private fun start() {
        _check.value = ServerCheck.Checking
        viewModelScope.launch {
            val error = checkServer().exceptionOrNull()
            _check.value = when (error) {
                null -> ServerCheck.Passed
                is ApiError.NotConfigured -> ServerCheck.NotConfigured
                is ApiError.Unreachable, is ApiError.Slow -> ServerCheck.Unreachable
                is ApiError -> error.toProblem()?.let { ServerCheck.Refused(it) } ?: ServerCheck.Unreachable
                else -> ServerCheck.Unreachable
            }
            if (_check.value != ServerCheck.Passed) return@launch
            val offers = try {
                targets(offerIds)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("WalIntel", "Phone read targets failed", e)
                emptyList()
            }
            session.value = PhoneReadSession(offers, read, send).also { s -> pausedAt?.let(s::onPause) }
        }
    }

    /** [offerId] is the offer whose page the view is loading, not necessarily the current one. */
    fun onPageStarted(offerId: Long) {
        session.value?.onPageStarted(offerId, now())
    }

    fun onSnapshot(offerId: Long, html: String, url: String) {
        val s = session.value ?: return
        val at = now()
        viewModelScope.launch { s.onSnapshot(offerId, html, url, at) }
    }

    fun onTick() {
        session.value?.onTick(now())
    }

    /** The screen left the foreground: no reading, and the clock stops until [onResume]. */
    fun onPause() {
        val at = now()
        pausedAt = at
        session.value?.onPause(at)
    }

    fun onResume() {
        pausedAt = null
        session.value?.onResume(now())
    }

    fun skip() {
        session.value?.skip()
    }

    fun retry() {
        val s = session.value ?: return
        viewModelScope.launch { s.retry() }
    }

    /** «Escrever preço»: saved as the offer's price by hand; once the server has it, the session moves on. */
    fun manualPrice(cents: Long) {
        val s = session.value ?: return
        val offerId = s.state.value.current?.offerId ?: return
        viewModelScope.launch {
            val result = saveManual(offerId, cents)
            val error = result.exceptionOrNull()
            when {
                // As ProductViewModel reports a failed write; anything it has no text for is a lost connection.
                error != null ->
                    _notice.value = (error as? ApiError)?.toProblem() ?: WishlistProblem(WishlistProblem.Kind.UNREACHABLE)
                s.state.value.current?.offerId == offerId -> s.onManualPriceSaved()
            }
        }
    }
}

/**
 * The check before «Atualizar preços» loads anything: an old server would answer every reading with
 * a 404. Only [Passed] starts the session; [Unreachable] can be tried again; the others only close.
 */
sealed interface ServerCheck {
    data object Checking : ServerCheck
    data object Passed : ServerCheck
    data object Unreachable : ServerCheck
    data object NotConfigured : ServerCheck

    /** The server answered but cannot be used (another API version, mostly). */
    data class Refused(val problem: WishlistProblem) : ServerCheck
}
