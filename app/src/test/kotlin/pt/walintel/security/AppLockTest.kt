package pt.walintel.security

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class AppLockTest {
    private var clock = 1_000_000L
    private var available = true

    private fun TestScope.lock(enabled: Flow<Boolean>): AppLock =
        AppLock(enabled, { available }, { clock }, backgroundScope).also { runCurrent() }

    /** Away for [ms], then back; no coroutine runs in between (the state changes synchronously). */
    private fun AppLock.away(ms: Long) {
        onBackground()
        clock += ms
        onForeground()
    }

    @Test
    fun aColdStartWithTheLockOnIsLocked() = runTest {
        assertEquals(LockState.LOCKED, lock(MutableStateFlow(true)).state.value)
    }

    @Test
    fun theLockOffNeverLocks() = runTest {
        val lock = lock(MutableStateFlow(false))
        assertEquals(LockState.UNLOCKED, lock.state.value)
        lock.away(10 * LOCK_AFTER_MS)
        assertEquals(LockState.UNLOCKED, lock.state.value)
    }

    @Test
    fun aPhoneWithoutAScreenLockIsNeverLocked() = runTest {
        available = false
        assertEquals(LockState.UNLOCKED, lock(MutableStateFlow(true)).state.value)
    }

    @Test
    fun itIsUnknownUntilTheSettingIsRead() = runTest {
        val lock = lock(flow { awaitCancellation() })
        assertEquals(LockState.UNKNOWN, lock.state.value)
        // A setting that never arrives counts as on.
        advanceTimeBy(LOCK_READ_TIMEOUT_MS + 1)
        assertEquals(LockState.LOCKED, lock.state.value)
    }

    @Test
    fun anUnreadableSettingCountsAsOn() = runTest {
        assertEquals(LockState.LOCKED, lock(flow { throw IllegalStateException("broken") }).state.value)
    }

    @Test
    fun aMinuteAwayOrLessDoesNotLockButMoreDoesAtOnce() = runTest {
        val lock = lock(MutableStateFlow(true))
        lock.unlocked()
        assertEquals(LockState.UNLOCKED, lock.state.value)
        lock.away(LOCK_AFTER_MS - 1_000)
        assertEquals(LockState.UNLOCKED, lock.state.value)
        // Checked right after onForeground, with nothing run in between: the first frame is locked.
        lock.away(LOCK_AFTER_MS + 1_000)
        assertEquals(LockState.LOCKED, lock.state.value)
    }

    @Test
    fun timeAtTheSystemPinScreenIsForgivenOnSuccess() = runTest {
        val lock = lock(MutableStateFlow(true))
        lock.promptStarted()
        lock.away(3 * LOCK_AFTER_MS)
        lock.promptEnded(success = true)
        assertEquals(LockState.UNLOCKED, lock.state.value)
    }

    @Test
    fun aPinScreenLeftOpenAndThenCancelledStillLocks() = runTest {
        // Turning the lock off in Definições: the PIN screen opens, the user walks away for hours,
        // someone comes back and cancels it.
        val lock = lock(MutableStateFlow(true))
        lock.unlocked()
        lock.promptStarted()
        lock.away(4 * LOCK_AFTER_MS)
        assertEquals(LockState.UNLOCKED, lock.state.value)
        lock.promptEnded(success = false)
        assertEquals(LockState.LOCKED, lock.state.value)
    }

    @Test
    fun aPromptWhoseResultNeverCameStopsCountingAfterAWhile() = runTest {
        val lock = lock(MutableStateFlow(true))
        lock.unlocked()
        lock.promptStarted()
        lock.away(PROMPT_MAX_MS + 1_000)
        assertEquals(LockState.LOCKED, lock.state.value)
    }

    @Test
    fun theLockScreenAsksAgainOnlyAfterComingBackFromTheBackground() = runTest {
        val lock = lock(MutableStateFlow(true))
        val first = lock.promptKey.value
        // Back from the system's PIN screen: no new prompt (cancelling it must not reopen it).
        lock.promptStarted()
        lock.away(5_000)
        lock.promptEnded(success = false)
        assertEquals(first, lock.promptKey.value)
        // Back from the background: a new prompt.
        lock.away(5_000)
        assertNotEquals(first, lock.promptKey.value)
    }

    @Test
    fun turningTheLockOffUnlocksAndOnAgainDoesNotLock() = runTest {
        val enabled = MutableStateFlow(true)
        val lock = lock(enabled)
        assertEquals(LockState.LOCKED, lock.state.value)
        enabled.value = false
        runCurrent()
        assertEquals(LockState.UNLOCKED, lock.state.value)
        enabled.value = true
        runCurrent()
        assertEquals(LockState.UNLOCKED, lock.state.value)
    }

    @Test
    fun removingThePhonesScreenLockUnlocksOnReturn() = runTest {
        val lock = lock(MutableStateFlow(true))
        lock.onBackground()
        available = false
        lock.onForeground()
        assertEquals(LockState.UNLOCKED, lock.state.value)
    }
}
