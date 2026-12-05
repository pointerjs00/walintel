package pt.walintel.ui.recap

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import pt.walintel.recap.canNotifyRecap
import pt.walintel.recap.hasNotificationPermission

/**
 * Whether the recap's notifications can show, as of the last time the screen resumed.
 * [hasPermission] is Android 13's permission alone (always true before it); [allowed] also needs
 * the app and the channel not to be blocked in the system's settings. [enable] does what it takes.
 */
@Immutable
internal class NotificationAccess(val hasPermission: Boolean, val allowed: Boolean, val enable: () -> Unit)

/**
 * Calls [onAllowed] once notifications can show after [NotificationAccess.enable]: at once when
 * they already can, after Android's dialog, or on coming back from the system's settings.
 *
 * Android does not say when it will no longer show its dialog. It is taken to be so when the
 * permission was [asked] for before and there is no rationale to show; the app's notification
 * settings open instead. [onAsked] is called whenever the dialog is asked for.
 */
@Composable
internal fun rememberRecapNotificationAccess(asked: Boolean, onAsked: () -> Unit, onAllowed: () -> Unit): NotificationAccess =
    rememberNotificationAccess(asked, onAsked, onAllowed, ::canNotifyRecap)

/**
 * The same as [rememberRecapNotificationAccess] for any of the app's notices: [canNotify] says
 * whether they would show (permission, and neither the app nor their channel blocked).
 */
@Composable
internal fun rememberNotificationAccess(
    asked: Boolean,
    onAsked: () -> Unit,
    onAllowed: () -> Unit,
    canNotify: (Context) -> Boolean,
): NotificationAccess {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val currentOnAllowed by rememberUpdatedState(onAllowed)
    val currentCanNotify by rememberUpdatedState(canNotify)
    var hasPermission by remember { mutableStateOf(hasNotificationPermission(context)) }
    var allowed by remember { mutableStateOf(canNotify(context)) }
    var waitingForSettings by rememberSaveable { mutableStateOf(false) }
    fun refresh() {
        hasPermission = hasNotificationPermission(context)
        allowed = currentCanNotify(context)
    }

    LifecycleResumeEffect(Unit) {
        refresh()
        if (waitingForSettings) {
            waitingForSettings = false
            if (allowed) currentOnAllowed()
        }
        onPauseOrDispose {}
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        refresh()
        if (allowed) currentOnAllowed()
    }
    return NotificationAccess(hasPermission, allowed) {
        refresh()
        val canAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPermission &&
            (!asked || activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true)
        when {
            allowed -> currentOnAllowed()
            canAsk -> {
                onAsked()
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            else -> waitingForSettings = openNotificationSettings(context)
        }
    }
}

/** Opens the app's notification settings; false on a phone without that screen. */
private fun openNotificationSettings(context: Context): Boolean = try {
    context.startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
    )
    true
} catch (_: ActivityNotFoundException) {
    false
}
