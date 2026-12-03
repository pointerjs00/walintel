package pt.walintel.ui.lock

import androidx.biometric.AuthenticationRequest.Biometric
import androidx.biometric.AuthenticationRequest.Companion.biometricRequest
import androidx.biometric.AuthenticationResult
import androidx.biometric.BiometricPrompt
import androidx.biometric.compose.rememberAuthenticationLauncher
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource
import pt.walintel.R
import pt.walintel.security.AppLock

/** How a request to authenticate ended: [message] is the system's text for a real failure. */
data class LockPromptResult(val success: Boolean, val message: String?)

/**
 * The system's prompt (fingerprint, face, or the phone's PIN, pattern or password), as a function
 * that opens it. [appLock] is told when it opens and how it ended (a success unlocks the app and
 * forgives the time spent behind the system's PIN screen). [onResult] gets the outcome too;
 * cancelling is a failure with no message.
 */
@Composable
fun rememberLockPrompt(appLock: AppLock, onResult: (LockPromptResult) -> Unit): () -> Unit {
    val currentOnResult by rememberUpdatedState(onResult)
    val title = stringResource(R.string.lock_prompt_title)
    val launcher = rememberAuthenticationLauncher { result: AuthenticationResult ->
        appLock.promptEnded(result.isSuccess())
        val error = result.error()
        currentOnResult(
            LockPromptResult(
                success = result.isSuccess(),
                message = error?.takeUnless { it.errorCode in CANCELLED }?.errString?.toString(),
            ),
        )
    }
    return remember(launcher, title) {
        {
            appLock.promptStarted()
            launcher.launch(
                biometricRequest(title, Biometric.Fallback.DeviceCredential) {
                    setMinStrength(Biometric.Strength.Class2)
                    setIsConfirmationRequired(false)
                },
            )
        }
    }
}

/** The user (or the system, e.g. the app going away) cancelled: nothing to explain. */
private val CANCELLED = setOf(
    BiometricPrompt.ERROR_USER_CANCELED,
    BiometricPrompt.ERROR_NEGATIVE_BUTTON,
    BiometricPrompt.ERROR_CANCELED,
)
