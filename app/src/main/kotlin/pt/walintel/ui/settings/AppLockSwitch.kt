package pt.walintel.ui.settings

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pt.walintel.R
import pt.walintel.data.SettingsRepository
import pt.walintel.security.AppLock
import pt.walintel.security.DeviceLock
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.lock.LockPromptResult
import pt.walintel.ui.lock.rememberLockPrompt
import javax.inject.Inject

data class AppLockUiState(val enabled: Boolean = true, val available: Boolean = true)

@HiltViewModel
class AppLockViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val deviceLock: DeviceLock,
    val appLock: AppLock,
) : ViewModel() {
    private val available = MutableStateFlow(deviceLock.isAvailable())

    val state: StateFlow<AppLockUiState> = combine(settings.appLock, available) { enabled, available ->
        AppLockUiState(enabled = enabled, available = available)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppLockUiState(available = available.value))

    /** The phone's screen lock may have changed while the app was away. */
    fun refreshAvailability() {
        available.value = deviceLock.isAvailable()
    }

    /** Turning the lock off only happens once the user has authenticated. */
    fun onTurnOffPrompt(result: LockPromptResult) {
        if (result.success) setEnabled(false)
    }

    /** Goes on if the user leaves right away; a failed write is logged and changes nothing. */
    fun setEnabled(enabled: Boolean) {
        viewModelScope.launch {
            try {
                withContext(NonCancellable) { settings.setAppLock(enabled) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("WalIntel", "Could not change the app lock", e)
            }
        }
    }
}

/** «Bloquear a app». Turning it on is immediate; turning it off asks the phone's lock first. */
@Composable
fun AppLockSwitch(viewModel: AppLockViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshAvailability() }
    val prompt = rememberLockPrompt(viewModel.appLock, viewModel::onTurnOffPrompt)
    AppLockSwitchRow(
        checked = state.enabled && state.available,
        available = state.available,
        onTurnOn = { viewModel.setEnabled(true) },
        onRequestTurnOff = prompt,
    )
}

/**
 * The row: the whole row is the switch. Without a screen lock on the phone ([available] false)
 * it is off, cannot be changed and says why. Turning it off only asks ([onRequestTurnOff]); the
 * caller stores it after the user authenticates.
 */
@Composable
fun AppLockSwitchRow(
    checked: Boolean,
    available: Boolean,
    onTurnOn: () -> Unit,
    onRequestTurnOff: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                enabled = available,
                role = Role.Switch,
                onValueChange = { on -> if (on) onTurnOn() else onRequestTurnOff() },
            )
            .alpha(if (available) 1f else 0.5f)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Symbol("lock", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.settings_app_lock), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(if (available) R.string.settings_app_lock_detail else R.string.settings_app_lock_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null, enabled = available)
    }
}
