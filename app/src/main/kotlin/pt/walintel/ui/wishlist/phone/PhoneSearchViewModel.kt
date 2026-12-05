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
import pt.walintel.wishlist.PhoneSearchTarget
import pt.walintel.wishlist.WishlistRepository
import pt.walintel.wishlist.phone.PageRead
import pt.walintel.wishlist.phone.PhoneSearchSession
import pt.walintel.wishlist.phone.SearchState
import pt.walintel.wishlist.phone.readPageOffMain

/**
 * Holds the [PhoneSearchSession] of «Procurar noutras lojas», so it outlives the screen (a rotation,
 * or leaving and coming back) and picks up on the same store. The server is checked first; then the
 * product's search is asked for once. Every event runs on the main thread (the session is not
 * thread-safe).
 */
@HiltViewModel(assistedFactory = PhoneSearchViewModel.Factory::class)
class PhoneSearchViewModel internal constructor(
    private val productId: Long,
    private val target: suspend (Long) -> PhoneSearchTarget?,
    private val send: suspend (Long, PhoneReadRequest) -> Result<OfferDto>,
    private val read: suspend (html: String, url: String) -> PageRead = readPageOffMain,
    checkServer: suspend () -> Result<Unit> = { Result.success(Unit) },
) : ViewModel() {
    @AssistedInject
    constructor(
        @Assisted productId: Long,
        repository: WishlistRepository,
    ) : this(
        productId, repository::phoneSearchTarget, repository::addPhoneOffer,
        checkServer = { repository.checkServer().map { } },
    )

    @AssistedFactory
    interface Factory {
        fun create(productId: Long): PhoneSearchViewModel
    }

    private val session = MutableStateFlow<PhoneSearchSession?>(null)
    private val gate = ServerCheckGate(viewModelScope, checkServer, ::startSession)

    /** The server, checked once before any page is loaded; the session starts only once it [ServerCheck.Passed]. */
    val check: StateFlow<ServerCheck> = gate.check

    private val _query = MutableStateFlow<String?>(null)

    /** What is searched in every store (copied for the user when a store opens); null until known. */
    val query: StateFlow<String?> = _query

    // Kept for a session that arrives while the screen is in the background.
    private var paused = false

    /** Null until the product's search is known. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<SearchState?> = session
        .flatMapLatest { it?.state ?: flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        gate.start()
    }

    /** «Tentar outra vez» after [ServerCheck.Unreachable]. */
    fun retryCheck() = gate.retry()

    private suspend fun startSession() {
        val found = try {
            target(productId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("WalIntel", "Phone search target failed", e)
            null
        }
        // A product no longer in the copy has nothing to search: the session ends at once.
        val searched = found ?: PhoneSearchTarget(productId, "", "", emptyList())
        _query.value = searched.query
        session.value = PhoneSearchSession(searched, read) { request -> send(productId, request) }
            .also { if (paused) it.onPause() }
    }

    /** [storeIndex] is the store whose search the view was asked to show, not necessarily the current one. */
    fun onSnapshot(storeIndex: Int, html: String, url: String) {
        val s = session.value ?: return
        viewModelScope.launch { s.onSnapshot(storeIndex, html, url) }
    }

    fun add() {
        val s = session.value ?: return
        viewModelScope.launch { s.add() }
    }

    fun retry() {
        val s = session.value ?: return
        viewModelScope.launch { s.retry() }
    }

    fun notThis() {
        session.value?.notThis()
    }

    fun next() {
        session.value?.next()
    }

    /** The screen left the foreground: nothing is read until [onResume]. */
    fun onPause() {
        paused = true
        session.value?.onPause()
    }

    fun onResume() {
        paused = false
        session.value?.onResume()
    }
}
