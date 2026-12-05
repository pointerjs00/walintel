package pt.walintel.ui.wishlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.data.SettingsRepository
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.recap.rememberNotificationAccess
import pt.walintel.wishlist.canNotifyWishlist
import javax.inject.Inject

object WishlistNotificationTags {
    const val OFF = "wishlist-notifications-off"
}

/**
 * Whether the wishlist's notices can show. [off]: they would not (no permission, or the app or
 * the channel blocked); [enable] asks for the permission or opens the system's settings.
 * [askOnce] asks for the permission if it was never asked for (after the first connection or the
 * first product added); it does nothing otherwise.
 */
@Immutable
class WishlistNotifications(
    val off: Boolean = false,
    val enable: () -> Unit = {},
    val askOnce: () -> Unit = {},
)

/** Whether the notification permission was ever asked for (null until the setting is read). */
@HiltViewModel
class WishlistNotificationsViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel() {
    val asked: StateFlow<Boolean?> = settings.notificationsAsked.map<Boolean, Boolean?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun markAsked() {
        viewModelScope.launch { settings.markNotificationsAsked() }
    }
}

@Composable
fun rememberWishlistNotifications(viewModel: WishlistNotificationsViewModel = hiltViewModel()): WishlistNotifications {
    val asked by viewModel.asked.collectAsStateWithLifecycle()
    val access = rememberNotificationAccess(
        asked = asked == true,
        onAsked = viewModel::markAsked,
        onAllowed = {},
        canNotify = ::canNotifyWishlist,
    )
    return WishlistNotifications(
        off = !access.allowed,
        enable = access.enable,
        askOnce = { if (asked == false && !access.hasPermission) access.enable() },
    )
}

/** «Avisos desligados — ativar»: the wishlist's notices would not show; tapping it turns them on. */
@Composable
fun NotificationsOffRow(onEnable: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onEnable,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(WishlistNotificationTags.OFF),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Symbol("notifications_off")
            Text(stringResource(R.string.wishlist_notifications_off), style = MaterialTheme.typography.bodyLarge)
        }
    }
}
