package pt.walintel.security

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL

/** Whether the phone can confirm it is its owner (a fingerprint, a face or a screen lock). */
fun interface DeviceLock {
    fun isAvailable(): Boolean
}

/** What the lock asks for: a class 2 biometric or the phone's PIN, pattern or password. */
const val LOCK_AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

class SystemDeviceLock(private val context: Context) : DeviceLock {
    override fun isAvailable(): Boolean =
        BiometricManager.from(context).canAuthenticate(LOCK_AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
}
