package pt.walintel.ui.lock

import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.walintel.security.LockState
import pt.walintel.ui.theme.WalIntelTheme
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class LockGateTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun lockedShowsTheLockScreenAndNotTheApp() {
        var asks = 0
        compose.setContent {
            WalIntelTheme {
                LockGate(LockState.LOCKED, promptKey = 1L, onAuthenticate = { asks++ }, error = null) { Text("Saldo 1 234,56 €") }
            }
        }
        compose.onNodeWithText("Desbloquear").assertExists()
        compose.onNodeWithText("Saldo 1 234,56 €").assertDoesNotExist()
        // It asks by itself once, and again on the button.
        assertEquals(1, asks)
        compose.onNodeWithText("Desbloquear").performClick()
        assertEquals(2, asks)
    }

    @Test
    fun unknownShowsNothing() {
        compose.setContent {
            WalIntelTheme {
                LockGate(LockState.UNKNOWN, promptKey = 1L, onAuthenticate = {}, error = null) { Text("Saldo") }
            }
        }
        compose.onNodeWithText("Saldo").assertDoesNotExist()
        compose.onNodeWithText("Desbloquear").assertDoesNotExist()
    }

    @Test
    fun theSystemsMessageShowsUnderTheButton() {
        compose.setContent {
            WalIntelTheme {
                LockGate(LockState.LOCKED, promptKey = 1L, onAuthenticate = {}, error = "Demasiadas tentativas.") { Text("Saldo") }
            }
        }
        compose.onNodeWithText("Demasiadas tentativas.").assertExists()
    }

    @Test
    fun theAppKeepsItsSavedStateAcrossALock() {
        var state by mutableStateOf(LockState.UNLOCKED)
        compose.setContent {
            WalIntelTheme {
                LockGate(state, promptKey = 1L, onAuthenticate = {}, error = null) {
                    var taps by rememberSaveable { mutableIntStateOf(0) }
                    Text("Toques: $taps", modifier = Modifier.clickable { taps++ })
                }
            }
        }
        compose.onNodeWithText("Toques: 0").performClick()
        compose.onNodeWithText("Toques: 1").assertExists()
        state = LockState.LOCKED
        compose.waitForIdle()
        compose.onNodeWithText("Toques: 1").assertDoesNotExist()
        state = LockState.UNLOCKED
        compose.onNodeWithText("Toques: 1").assertExists()
    }

    @Test
    fun itAsksByItselfOncePerPromptKey() {
        var asks = 0
        var key by mutableStateOf(1L)
        compose.setContent {
            WalIntelTheme {
                LockGate(LockState.LOCKED, promptKey = key, onAuthenticate = { asks++ }, error = null) { Text("Saldo") }
            }
        }
        assertEquals(1, asks)
        // Same key (e.g. back from the system's PIN screen): no second prompt.
        compose.waitForIdle()
        assertEquals(1, asks)
        // A new key (back from the background): it asks again.
        key = 2L
        compose.waitForIdle()
        assertEquals(2, asks)
    }

    @Test
    fun aRecreatedLockScreenDoesNotAskAgainForTheSameKey() {
        var asks = 0
        val restoration = androidx.compose.ui.test.junit4.StateRestorationTester(compose)
        restoration.setContent {
            WalIntelTheme {
                LockGate(LockState.LOCKED, promptKey = 7L, onAuthenticate = { asks++ }, error = null) { Text("Saldo") }
            }
        }
        assertEquals(1, asks)
        // As after a rotation: the prompt already open is not asked for a second time.
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        assertEquals(1, asks)
    }
}
