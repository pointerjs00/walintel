package pt.walintel.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.walintel.R
import pt.walintel.core.format.formatShortDay
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.navigation.ScreenHeader
import pt.walintel.ui.wishlist.NotificationsOffRow
import pt.walintel.ui.wishlist.WishlistNotifications
import pt.walintel.ui.wishlist.rememberWishlistNotifications

object WishlistServerTags {
    const val URL = "wishlist-server-url"
    const val TOKEN = "wishlist-server-token"
    const val TEST = "wishlist-server-test"
    const val PROGRESS = "wishlist-server-progress"
    const val DISCONNECT = "wishlist-server-disconnect"
    const val REMINDER = "wishlist-server-reminder"
}

@Composable
fun WishlistServerDestination(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    url: String? = null,
    token: String? = null,
    viewModel: WishlistServerViewModel = hiltViewModel(),
    notifications: WishlistNotifications = rememberWishlistNotifications(),
) {
    LaunchedEffect(url, token) { viewModel.prefill(url, token) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val askOnce by rememberUpdatedState(notifications.askOnce)
    // Connected: the time to ask for the notices the wishlist will send (once ever).
    LaunchedEffect(state.status) { if (state.status is ServerStatus.Connected) askOnce() }
    WishlistServerScreen(
        state = state,
        contentPadding = contentPadding,
        onBack = onBack,
        onUrl = viewModel::setUrl,
        onToken = viewModel::setToken,
        onTest = viewModel::test,
        onDisconnect = viewModel::disconnect,
        onReminder = viewModel::setReminder,
        notificationsOff = notifications.off,
        onEnableNotifications = notifications.enable,
    )
}

/**
 * «Servidor da wishlist»: the address and code, the connection test, «Avisos desligados — ativar»
 * while a server is set and its notices could not show, each store's health, «Desligar».
 */
@Composable
fun WishlistServerScreen(
    state: WishlistServerUiState,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onUrl: (String) -> Unit,
    onToken: (String) -> Unit,
    onTest: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
    onReminder: (Boolean) -> Unit = {},
    notificationsOff: Boolean = false,
    onEnableNotifications: () -> Unit = {},
) {
    var showToken by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(bottom = 16.dp),
    ) {
        ScreenHeader(stringResource(R.string.wishlist_server_title), onBack, sharedKey = SharedTitles.WISHLIST_SERVER)
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(
                value = state.url,
                onValueChange = onUrl,
                label = { Text(stringResource(R.string.wishlist_server_url)) },
                singleLine = true,
                readOnly = state.testing,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth().testTag(WishlistServerTags.URL),
            )
            OutlinedTextField(
                value = state.token,
                onValueChange = onToken,
                label = { Text(stringResource(R.string.wishlist_server_token)) },
                singleLine = true,
                readOnly = state.testing,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    val label = stringResource(
                        if (showToken) R.string.wishlist_server_hide_token else R.string.wishlist_server_show_token,
                    )
                    IconButton(
                        onClick = { showToken = !showToken },
                        modifier = Modifier.semantics { contentDescription = label },
                    ) {
                        Symbol(if (showToken) "visibility_off" else "visibility")
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag(WishlistServerTags.TOKEN),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                PrimaryButton(
                    text = stringResource(R.string.wishlist_server_test),
                    onClick = onTest,
                    enabled = state.canTest,
                    modifier = Modifier.testTag(WishlistServerTags.TEST),
                )
                if (state.testing) {
                    CircularProgressIndicator(Modifier.size(24.dp).testTag(WishlistServerTags.PROGRESS), strokeWidth = 3.dp)
                }
            }
            state.status?.let { StatusLine(it) }
            if (state.configured && notificationsOff) NotificationsOffRow(onEnableNotifications)
            if (state.configured) ReminderRow(state.reminder, onReminder)
            if (state.configured && state.health.isNotEmpty()) StoresCard(state.health)
            if (state.configured) {
                TextButton(
                    onClick = onDisconnect,
                    modifier = Modifier.testTag(WishlistServerTags.DISCONNECT),
                ) {
                    Text(stringResource(R.string.wishlist_server_disconnect), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun ReminderRow(checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .testTag(WishlistServerTags.REMINDER)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(R.string.wishlist_server_phone_reminder),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun StatusLine(status: ServerStatus) {
    val ok = status is ServerStatus.Connected
    val text = when (status) {
        is ServerStatus.Connected -> stringResource(R.string.wishlist_server_connected, status.version)
        ServerStatus.Unreachable -> stringResource(R.string.wishlist_server_unreachable)
        ServerStatus.WrongCode -> stringResource(R.string.wishlist_server_wrong_code)
        ServerStatus.UpdateServer -> stringResource(R.string.wishlist_server_incompatible_server)
        ServerStatus.UpdateApp -> stringResource(R.string.wishlist_server_incompatible_app)
        ServerStatus.NotHttps -> stringResource(R.string.wishlist_server_not_https)
        is ServerStatus.Other -> status.text
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
        Symbol(if (ok) "check_circle" else "error", tint = color)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = color)
    }
}

@Composable
private fun StoresCard(rows: List<StoreHealthRow>) {
    Column {
        Text(
            stringResource(R.string.wishlist_server_stores),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, bottom = 8.dp).semantics { heading() },
        )
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(vertical = 8.dp)) {
                rows.forEachIndexed { index, row ->
                    if (index > 0) RowDivider()
                    StoreRow(row)
                }
            }
        }
    }
}

@Composable
private fun StoreRow(row: StoreHealthRow) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(
            stringResource(R.string.wishlist_server_store_health, row.store, row.ok, row.reads),
            style = MaterialTheme.typography.bodyLarge,
        )
        row.failingSince?.let {
            Text(
                stringResource(R.string.wishlist_server_failing_since, formatShortDay(it)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
