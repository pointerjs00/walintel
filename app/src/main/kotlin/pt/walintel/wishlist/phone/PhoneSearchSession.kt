package pt.walintel.wishlist.phone

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import pt.walintel.core.wishlist.OfferDto
import pt.walintel.core.wishlist.PhoneReadRequest
import pt.walintel.core.wishlist.phoneSearchUrl
import pt.walintel.core.wishlist.storeNameFor
import pt.walintel.wishlist.ApiError
import pt.walintel.wishlist.PhoneSearchTarget

/**
 * [BROWSING]: the user is on the store's pages (a [SearchState.candidate] may be offered).
 * [UNREACHABLE]: no answer from the server (Unreachable, Slow, anything not an HTTP answer); the
 * request is kept for [PhoneSearchSession.retry], and its card stays to be seen («Não é este» drops both).
 */
enum class SearchPhase { BROWSING, CHALLENGE, SENDING, UNREACHABLE, DONE }

/** A readable page offered to the user: [name] comes from the page's reading. */
data class Candidate(val url: String, val name: String?, val priceCents: Long, val request: PhoneReadRequest)

data class SearchState(
    val index: Int,
    val total: Int,
    val store: String?,
    val searchUrl: String?,
    val phase: SearchPhase,
    val candidate: Candidate?,
    val added: Int,
    /** The server's own text after a refusal (422, 409, other 4xx), until the next card or store. */
    val message: String?,
    /** The error behind [message] (a refusal, a wrong code...), for the screen to say in the app's words. */
    val error: ApiError? = null,
)

/**
 * Looking for a product in other stores, one after the other. Pure: the screen feeds it page events.
 * Every event is called from the main thread; only [read] (parsing the page) runs elsewhere, and its
 * answer is acted on only if the same store is still being browsed, not paused. A request's answer
 * applies to the store it was sent from.
 */
class PhoneSearchSession(
    private val target: PhoneSearchTarget,
    private val read: suspend (html: String, url: String) -> PageRead = readPageOffMain,
    private val send: suspend (PhoneReadRequest) -> Result<OfferDto>,
) {
    private val stores = target.stores
    private val _state = MutableStateFlow(stateAt(0, added = 0))
    val state: StateFlow<SearchState> = _state.asStateFlow()

    private var paused = false
    private var readSeq = 0
    private var pending: Candidate? = null

    /** Per store index: the pages the user said are not the product (or the server refused). */
    private val rejected = mutableMapOf<Int, MutableSet<String>>()

    private fun stateAt(index: Int, added: Int): SearchState {
        val store = stores.getOrNull(index)
        return SearchState(
            index = index,
            total = stores.size,
            store = store,
            searchUrl = store?.let { phoneSearchUrl(it, target.query) },
            phase = if (store == null) SearchPhase.DONE else SearchPhase.BROWSING,
            candidate = null,
            added = added,
            message = null,
            error = null,
        )
    }

    suspend fun onSnapshot(storeIndex: Int, html: String, url: String) {
        if (!browsing(storeIndex)) return
        val seq = ++readSeq
        val result = read(html, url)
        // Parsed off the main thread: meanwhile the store may have changed, a request may be going,
        // the app may have gone to the background, or a newer snapshot may have started reading.
        if (seq != readSeq || !browsing(storeIndex)) return
        when (result) {
            PageRead.Challenge -> _state.update { it.copy(phase = SearchPhase.CHALLENGE, candidate = null) }
            PageRead.NoPrice -> _state.update { it.copy(phase = SearchPhase.BROWSING, candidate = null) }
            is PageRead.Read -> {
                val req = result.request
                // A page of another site (a link followed out of the store) is not this store's offer:
                // treated as a page with no price.
                val hidden = rejected[storeIndex]?.contains(req.finalUrl) == true ||
                    storeNameFor(req.finalUrl) != _state.value.store
                _state.update {
                    if (hidden) {
                        it.copy(phase = SearchPhase.BROWSING, candidate = null)
                    } else {
                        val candidate = Candidate(req.finalUrl, req.name, req.priceCents, req)
                        // A new card replaces the old one; the old refusal text goes with it.
                        it.copy(
                            phase = SearchPhase.BROWSING,
                            candidate = candidate,
                            message = if (it.candidate?.url == candidate.url) it.message else null,
                            error = if (it.candidate?.url == candidate.url) it.error else null,
                        )
                    }
                }
            }
        }
    }

    suspend fun add() {
        val s = _state.value
        val candidate = s.candidate ?: return
        if (paused || s.phase != SearchPhase.BROWSING) return
        deliver(candidate)
    }

    suspend fun retry() {
        if (paused || _state.value.phase != SearchPhase.UNREACHABLE) return
        pending?.let { deliver(it) }
    }

    /** Not this page: in BROWSING, or in UNREACHABLE, where the request kept for [retry] goes too. */
    fun notThis() {
        val s = _state.value
        val candidate = s.candidate ?: return
        if (paused || (s.phase != SearchPhase.BROWSING && s.phase != SearchPhase.UNREACHABLE)) return
        pending = null
        rejected.getOrPut(s.index) { mutableSetOf() } += candidate.url
        _state.update { it.copy(phase = SearchPhase.BROWSING, candidate = null) }
    }

    fun next() {
        val phase = _state.value.phase
        if (phase == SearchPhase.SENDING || phase == SearchPhase.DONE) return
        advance(addedNow = 0)
    }

    /**
     * A link shared to the app («Partilhar → WalIntel») was added to the product; [store] is the
     * offer's store as the server names it (after following the store app's short and redirect
     * links). An offer of the current store counts, and the next store opens. While the card's own
     * request goes, the store is counted now and marked done: its answer, whatever it is, only moves
     * on. An offer of another store changes nothing here.
     */
    fun addedByShare(store: String) {
        val s = _state.value
        if (s.phase == SearchPhase.DONE || store != s.store || sharedWhileSending == s.index) return
        if (s.phase == SearchPhase.SENDING) {
            sharedWhileSending = s.index
            _state.update { it.copy(added = it.added + 1) }
        } else {
            advance(addedNow = 1)
        }
    }

    /** The store whose offer came by a share while the card's request was going (see [addedByShare]). */
    private var sharedWhileSending: Int? = null

    fun onPause() {
        paused = true
    }

    fun onResume() {
        paused = false
    }

    private fun browsing(storeIndex: Int): Boolean {
        val s = _state.value
        return !paused && storeIndex == s.index &&
            (s.phase == SearchPhase.BROWSING || s.phase == SearchPhase.CHALLENGE)
    }

    private suspend fun deliver(candidate: Candidate) {
        val from = _state.value.index
        pending = candidate
        // Set before the suspend call: any snapshot while the request goes is ignored.
        _state.update { it.copy(phase = SearchPhase.SENDING, message = null, error = null) }
        val error = send(candidate.request).exceptionOrNull()
        // The answer is about the store it was sent from; it is still the current one (next() is
        // ignored while sending), but keep the check so a late answer can never move another store.
        val current = _state.value.index == from
        // The store's offer came by a share meanwhile, already counted: done, whatever the answer.
        if (sharedWhileSending == from) {
            sharedWhileSending = null
            if (current) advance(addedNow = 0) else pending = null
            return
        }
        when {
            error == null -> {
                pending = null
                if (current) advance(addedNow = 1) else _state.update { it.copy(added = it.added + 1) }
            }
            error is ApiError.Http && error.code < 500 -> {
                pending = null
                rejected.getOrPut(from) { mutableSetOf() } += candidate.url
                // 422: the page is another product. Other refusals: the text says why; the card goes
                // away and does not come back for this URL.
                if (current) {
                    _state.update { it.copy(phase = SearchPhase.BROWSING, candidate = null, message = error.message, error = error) }
                }
            }
            // A server error (5xx), a wrong code, no server set up, another API version: the card
            // stays so «Adicionar» can be pressed again; the error's own text says why.
            error is ApiError && error !is ApiError.Unreachable && error !is ApiError.Slow -> {
                pending = null
                if (current) {
                    _state.update { it.copy(phase = SearchPhase.BROWSING, message = error.message, error = error) }
                }
            }
            else -> if (current) _state.update { it.copy(phase = SearchPhase.UNREACHABLE) }
        }
    }

    private fun advance(addedNow: Int) {
        pending = null
        _state.update { stateAt(it.index + 1, it.added + addedNow) }
    }
}
