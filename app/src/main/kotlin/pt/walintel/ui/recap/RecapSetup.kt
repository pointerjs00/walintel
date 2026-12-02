package pt.walintel.ui.recap

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.walintel.R
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.tips.TipCard

/**
 * Análise's card that offers the month recap: while the recap is on but the permission is
 * missing, until it is granted or the card dismissed (for good). It emits nothing otherwise.
 */
@Composable
fun RecapPermissionCard(modifier: Modifier = Modifier, viewModel: RecapSetupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val access = rememberRecapNotificationAccess(
        asked = state.asked,
        onAsked = viewModel::markAsked,
        onAllowed = { viewModel.setEnabled(true) },
    )
    // Switched off by the user: no insisting. Nothing until the stored answers arrive.
    if (!state.loaded) return
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = state.enabled && !state.cardDismissed && !access.hasPermission,
        exit = fadeOut(motion.fastEffectsSpec()) + shrinkVertically(motion.defaultSpatialSpec()),
    ) {
        RecapPermissionCard(onEnable = access.enable, onDismiss = viewModel::dismissCard, modifier = modifier)
    }
}

/** The card itself: «Recebe o resumo do mês no dia 1», «Ativar» and ✕. */
@Composable
fun RecapPermissionCard(onEnable: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    TipCard(
        text = stringResource(R.string.recap_permission_card),
        icon = "notifications",
        onView = onEnable,
        onDismiss = onDismiss,
        modifier = modifier,
        showLabel = false,
        viewLabel = stringResource(R.string.recap_permission_enable),
        dismissLabel = stringResource(R.string.recap_permission_dismiss),
    )
}

/**
 * The «Resumo do mês» switch of Definições. It is on only when a notification would really
 * arrive; turning it on asks for the permission first, and checks for a recap once there is one.
 */
@Composable
fun RecapSwitch(viewModel: RecapSetupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val access = rememberRecapNotificationAccess(
        asked = state.asked,
        onAsked = viewModel::markAsked,
        onAllowed = { viewModel.setEnabled(true) },
    )
    RecapSwitchRow(
        checked = state.enabled && access.allowed,
        onCheckedChange = { on -> if (on) access.enable() else viewModel.setEnabled(false) },
    )
}

@Composable
fun RecapSwitchRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Symbol("notifications", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.recap_title), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.settings_recap_detail),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // The whole row is the switch.
        Switch(checked = checked, onCheckedChange = null)
    }
}
