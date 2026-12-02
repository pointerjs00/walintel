package pt.walintel.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import androidx.core.content.IntentCompat
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/** Receives the status of an install session ([ApkInstaller]); not exported. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val events = EntryPointAccessors.fromApplication(context.applicationContext, InstallEventsEntryPoint::class.java)
            .installEvents()
        handleInstallResult(intent, events)
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface InstallEventsEntryPoint {
    fun installEvents(): InstallEvents
}

/**
 * [PackageInstaller.STATUS_PENDING_USER_ACTION] keeps the system's confirmation in [events], for
 * the updater to open from the foreground (a start from here, in the background, may be silently
 * blocked on Android 10+). Any other status is reported to [events].
 */
internal fun handleInstallResult(intent: Intent, events: InstallEvents) {
    when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
        PackageInstaller.STATUS_PENDING_USER_ACTION -> {
            val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
            if (confirm == null) events.report(InstallOutcome.Failed(null)) else events.requestConfirmation(confirm)
        }
        PackageInstaller.STATUS_SUCCESS -> events.report(InstallOutcome.Succeeded)
        PackageInstaller.STATUS_FAILURE_ABORTED -> events.report(InstallOutcome.Aborted)
        else -> {
            val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
            Log.w("WalIntel", "Install failed ($status): $message")
            events.report(InstallOutcome.Failed(message))
        }
    }
}
