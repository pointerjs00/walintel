package pt.walintel.security

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlin.random.Random

/** UNKNOWN until the setting has been read; the app draws nothing then. */
enum class LockState { UNKNOWN, LOCKED, UNLOCKED }

/** How long the app may stay in the background before it locks again. */
const val LOCK_AFTER_MS = 60_000L

/** How long start-up waits for the setting before treating the lock as on. */
const val LOCK_READ_TIMEOUT_MS = 1_500L

/**
 * How long a prompt counts as open. A result that never arrives (the request dropped with the
 * activity) must not keep the lock off for good.
 */
const val PROMPT_MAX_MS = 5 * 60_000L

/**
 * Whether the app is locked.
 *
 * It starts locked (a cold start always asks) and locks again when the process comes back to
 * the foreground after more than [LOCK_AFTER_MS] in the background, timed with [now] (a monotonic
 * clock, so changing the phone's time does not matter). The process, not the activity, goes to
 * the background, so a rotation never counts. [onForeground] and [onBackground] come from the
 * process's lifecycle (see WalIntelApplication), on the main thread, and [state] changes right
 * there: the first frame after coming back already sees LOCKED.
 *
 * While a prompt is open ([promptStarted]) the system's PIN screen may put the app in the
 * background; that time is only forgiven if the prompt succeeds ([promptEnded]). If it fails or
 * is cancelled, the time away counts as usual.
 *
 * It is never locked when the setting [enabled] is off or the phone has no screen lock
 * ([deviceLock]). A setting that cannot be read within [readTimeoutMs], or fails, counts as on.
 * The setting is collected on [scope] for as long as the process lives; this object is only
 * built once the app comes to the foreground (see WalIntelApplication).
 *
 * [promptKey] changes every time the lock screen should open the prompt by itself: in each new
 * process and on each return from the background (not from the system's PIN screen).
 */
class AppLock(
    enabled: Flow<Boolean>,
    private val deviceLock: DeviceLock,
    private val now: () -> Long,
    scope: CoroutineScope,
    readTimeoutMs: Long = LOCK_READ_TIMEOUT_MS,
) {
    private val guard = Any()
    private var setting: Boolean? = null
    private var locked = true
    private var available = deviceLock.isAvailable()
    private var awayFrom: Long? = null
    private var promptFrom: Long? = null

    private val _state = MutableStateFlow(LockState.UNKNOWN)
    val state: StateFlow<LockState> = _state.asStateFlow()

    private val _promptKey = MutableStateFlow(Random.nextLong())
    val promptKey: StateFlow<Long> = _promptKey.asStateFlow()

    init {
        scope.launch {
            delay(readTimeoutMs)
            synchronized(guard) { if (setting == null) applySetting(true) }
        }
        scope.launch {
            enabled.catch { emit(true) }.collect { value -> synchronized(guard) { applySetting(value) } }
        }
    }

    /** Off unlocks, so turning it on again while the app is open does not lock it. */
    private fun applySetting(value: Boolean) {
        setting = value
        if (!value) locked = false
        publish()
    }

    private fun publish() {
        _state.value = when {
            setting == null -> LockState.UNKNOWN
            setting == false || !available -> LockState.UNLOCKED
            locked -> LockState.LOCKED
            else -> LockState.UNLOCKED
        }
    }

    private fun prompting(): Boolean = promptFrom?.let { now() - it < PROMPT_MAX_MS } ?: false

    /** Applies the time away (if any) and forgets it. */
    private fun settleAway() {
        val since = awayFrom ?: return
        awayFrom = null
        if (now() - since > LOCK_AFTER_MS) locked = true
    }

    fun onBackground() = synchronized(guard) {
        if (awayFrom == null) awayFrom = now()
    }

    fun onForeground() = synchronized(guard) {
        // The phone's screen lock may have been added or removed meanwhile.
        available = deviceLock.isAvailable()
        if (!prompting()) {
            promptFrom = null
            if (awayFrom != null) _promptKey.value++
            settleAway()
        }
        publish()
    }

    /** A prompt was opened. */
    fun promptStarted() = synchronized(guard) {
        promptFrom = now()
    }

    /** The prompt closed: success unlocks and forgives the time away; anything else counts it. */
    fun promptEnded(success: Boolean) = synchronized(guard) {
        promptFrom = null
        if (success) {
            awayFrom = null
            locked = false
        } else {
            settleAway()
        }
        publish()
    }

    /** The user authenticated (same as a successful prompt). */
    fun unlocked() = promptEnded(success = true)
}
