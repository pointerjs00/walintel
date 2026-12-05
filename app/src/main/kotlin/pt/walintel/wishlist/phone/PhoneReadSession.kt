package pt.walintel.wishlist.phone

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import pt.walintel.core.wishlist.OfferDto
import pt.walintel.core.wishlist.PhoneReadRequest
import pt.walintel.wishlist.ApiError
import pt.walintel.wishlist.PhoneDueOffer

/**
 * [UNREACHABLE]: no answer from the server (Unreachable, Slow). [SERVER_ERROR]: any other refusal
 * (wrong code, no server set up, an error status); [SessionState.error] says which.
 */
enum class Phase { LOADING, CHALLENGE, NO_PRICE, OTHER_PRODUCT, SENDING, UNREACHABLE, SERVER_ERROR, DONE }

data class SessionState(
    val index: Int,
    val total: Int,
    val current: PhoneDueOffer?,
    val phase: Phase,
    val updated: Int,
    val failed: Int,
    /** Why the server refused the reading, in [Phase.SERVER_ERROR]. */
    val error: ApiError? = null,
) {
    /** «Tentar outra vez» can help: the connection, or a server error (5xx); never a 4xx or a wrong code. */
    val canRetry: Boolean
        get() = phase == Phase.UNREACHABLE ||
            (phase == Phase.SERVER_ERROR && (error as? ApiError.Http)?.let { it.code >= 500 } == true)
}

const val PHONE_READ_GIVE_UP_MS = 20_000L
const val PHONE_CHALLENGE_MAX_MS = 120_000L

/** Parses a page away from the main thread (a whole store page, every 1,5 s). */
val readPageOffMain: suspend (html: String, url: String) -> PageRead = { html, url ->
    withContext(Dispatchers.Default) { PhonePageReader.read(html, url) }
}

/**
 * The offers being refreshed one after the other. Pure: the screen feeds it page events and the
 * current time ([now], ms), so nothing here touches a clock or Android. Every event is called from
 * the main thread; only [read] (parsing the page) runs elsewhere, and its answer is acted on only if
 * the same offer is still being read.
 */
class PhoneReadSession(
    private val targets: List<PhoneDueOffer>,
    private val read: suspend (html: String, url: String) -> PageRead = readPageOffMain,
    private val send: suspend (Long, PhoneReadRequest) -> Result<OfferDto>,
) {
    private val _state = MutableStateFlow(
        SessionState(0, targets.size, targets.firstOrNull(), if (targets.isEmpty()) Phase.DONE else Phase.LOADING, 0, 0),
    )
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private var pageStartedAt: Long? = null
    private var challengeSince: Long? = null
    private var challengeMs = 0L
    private var pending: PhoneReadRequest? = null
    private var pausedAt: Long? = null

    /**
     * The first call for each offer starts its 20 s; redirects and reloads do not restart it. If the
     * page never reports a start, the first tick or snapshot starts the clock instead. Events for an
     * offer other than the current one (stale, from the previous page) are ignored.
     */
    fun onPageStarted(offerId: Long, now: Long) {
        if (offerId != _state.value.current?.offerId) return
        if (_state.value.phase == Phase.LOADING || _state.value.phase == Phase.CHALLENGE) {
            if (pageStartedAt == null) pageStartedAt = now
        }
    }

    suspend fun onSnapshot(offerId: Long, html: String, url: String, now: Long) {
        if (!reading(offerId)) return
        if (pageStartedAt == null) pageStartedAt = now
        val result = read(html, url)
        // The page was parsed off the main thread: meanwhile the offer may have changed (skip),
        // another snapshot may have been sent, or the app may have gone to the background.
        if (!reading(offerId)) return
        when (result) {
            PageRead.Challenge -> {
                if (challengeSince == null) challengeSince = now
                setPhase(Phase.CHALLENGE)
                checkTimeout(now)
            }
            PageRead.NoPrice -> {
                leaveChallenge(now)
                checkTimeout(now)
            }
            is PageRead.Read -> {
                leaveChallenge(now)
                deliver(result.request)
            }
        }
    }

    fun onTick(now: Long) {
        if (pausedAt != null) return
        val phase = _state.value.phase
        if (phase != Phase.LOADING && phase != Phase.CHALLENGE) return
        if (pageStartedAt == null) pageStartedAt = now
        checkTimeout(now)
    }

    /**
     * The app went to the background: no reading until [onResume], and the time in between does not
     * count towards the 20 s (nor the 2 min of a verification).
     */
    fun onPause(now: Long) {
        if (pausedAt == null) pausedAt = now
    }

    fun onResume(now: Long) {
        val since = pausedAt ?: return
        pausedAt = null
        val away = now - since
        pageStartedAt = pageStartedAt?.plus(away)
        challengeSince = challengeSince?.plus(away)
    }

    fun skip() {
        when (_state.value.phase) {
            Phase.NO_PRICE, Phase.OTHER_PRODUCT, Phase.UNREACHABLE, Phase.SERVER_ERROR, Phase.LOADING, Phase.CHALLENGE ->
                advance(failed = true)
            Phase.SENDING, Phase.DONE -> Unit
        }
    }

    suspend fun retry() {
        if (!_state.value.canRetry) return
        pending?.let { deliver(it) }
    }

    fun onManualPriceSaved() {
        if (_state.value.phase == Phase.NO_PRICE) advance(failed = false)
    }

    private fun reading(offerId: Long): Boolean {
        val phase = _state.value.phase
        return pausedAt == null && offerId == _state.value.current?.offerId &&
            (phase == Phase.LOADING || phase == Phase.CHALLENGE)
    }

    private fun leaveChallenge(now: Long) {
        challengeSince?.let { challengeMs += now - it }
        challengeSince = null
        if (_state.value.phase == Phase.CHALLENGE) setPhase(Phase.LOADING)
    }

    private fun checkTimeout(now: Long) {
        val inChallenge = challengeSince?.let { now - it } ?: 0L
        val totalChallenge = challengeMs + inChallenge
        val started = pageStartedAt
        val loadingMs = if (started == null) 0L else (now - started) - totalChallenge
        if (totalChallenge > PHONE_CHALLENGE_MAX_MS || loadingMs >= PHONE_READ_GIVE_UP_MS) {
            challengeSince?.let { challengeMs += now - it }
            challengeSince = null
            setPhase(Phase.NO_PRICE)
        }
    }

    private suspend fun deliver(request: PhoneReadRequest) {
        val offer = _state.value.current ?: return
        pending = request
        _state.update { it.copy(phase = Phase.SENDING, error = null) }
        val result = send(offer.offerId, request)
        val error = result.exceptionOrNull()
        when {
            error == null -> advance(failed = false)
            error is ApiError.Http && error.code == 422 -> setPhase(Phase.OTHER_PRODUCT)
            error is ApiError.Http && error.code == 404 -> advance(failed = true)
            // No answer: keep the reading and offer "Tentar outra vez" / "Saltar".
            error is ApiError.Unreachable || error is ApiError.Slow -> setPhase(Phase.UNREACHABLE)
            // The server answered no (wrong code, not set up, an error status): say why; see [SessionState.canRetry].
            error is ApiError -> _state.update { it.copy(phase = Phase.SERVER_ERROR, error = error) }
            else -> setPhase(Phase.UNREACHABLE)
        }
    }

    private fun setPhase(phase: Phase) = _state.update { it.copy(phase = phase) }

    private fun advance(failed: Boolean) {
        pageStartedAt = null
        challengeSince = null
        challengeMs = 0L
        pending = null
        _state.update {
            val next = it.index + 1
            it.copy(
                index = next,
                current = targets.getOrNull(next),
                phase = if (next >= targets.size) Phase.DONE else Phase.LOADING,
                updated = it.updated + if (failed) 0 else 1,
                failed = it.failed + if (failed) 1 else 0,
                error = null,
            )
        }
    }
}
