package pt.walintel.ui.update

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.walintel.R
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.theme.tabular
import java.util.Locale

/**
 * The updater's view model, owned by the activity: the same one wherever it is asked for (the
 * dialog at the root, Início's banner, Definições' row), so a download outlives the screens.
 */
@Composable
fun activityUpdateViewModel(): UpdateViewModel =
    hiltViewModel(checkNotNull(LocalActivity.current as? ViewModelStoreOwner) { "Needs a ComponentActivity" })

/**
 * Drawn over the whole app by the activity: checks for a new version when the app opens (without
 * blocking anything; failures stay silent) and shows the update dialog.
 */
@Composable
fun UpdateFlow(viewModel: UpdateViewModel = activityUpdateViewModel()) {
    LaunchedEffect(viewModel) { viewModel.checkOnOpen() }
    // Back from the «install unknown apps» settings: go on if the permission was given.
    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        onPauseOrDispose { viewModel.onPause() }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    UpdateDialog(
        state = state.dialog,
        onUpdate = viewModel::update,
        onCancel = viewModel::cancel,
        onGrant = viewModel::openPermissionSettings,
        onDismiss = viewModel::dismissDialog,
    )
}

/** The update dialog for [state]; nothing when it is null. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UpdateDialog(
    state: UpdateDialogState?,
    onUpdate: () -> Unit,
    onCancel: () -> Unit,
    onGrant: () -> Unit,
    onDismiss: () -> Unit,
) {
    state ?: return
    // A download only stops through «Cancelar», never by a stray tap outside. While installing,
    // back and «Fechar» close it (the system's answer may never come), but a stray tap does not.
    val downloading = state is UpdateDialogState.Downloading
    val installing = state is UpdateDialogState.Installing
    val motion = MaterialTheme.motionScheme
    AlertDialog(
        onDismissRequest = { if (!downloading) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !downloading,
            dismissOnClickOutside = !downloading && !installing,
        ),
        icon = { Symbol(state.icon, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(state.title()) },
        text = {
            Column(
                Modifier.fillMaxWidth().animateContentSize(motion.defaultSpatialSpec()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (state) {
                    is UpdateDialogState.Available -> Notes(state.notes)
                    is UpdateDialogState.Downloading -> Progress(state)
                    is UpdateDialogState.Installing -> {
                        val description = stringResource(R.string.update_installing, state.version)
                        LinearWavyProgressIndicator(
                            modifier = Modifier.fillMaxWidth().semantics { contentDescription = description },
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                    }
                    UpdateDialogState.NeedsPermission -> Text(stringResource(R.string.update_permission))
                    is UpdateDialogState.AvailableWithoutApk ->
                        Text(stringResource(R.string.update_without_apk, state.version))
                    else -> Unit
                }
            }
        },
        confirmButton = {
            when (state) {
                is UpdateDialogState.Available -> PrimaryButton(stringResource(R.string.update_action), onUpdate, icon = "download")
                UpdateDialogState.NeedsPermission -> PrimaryButton(stringResource(R.string.update_grant), onGrant)
                is UpdateDialogState.Downloading -> TextButton(onCancel) { Text(stringResource(R.string.action_cancel)) }
                is UpdateDialogState.Installing -> TextButton(onDismiss) { Text(stringResource(R.string.update_close)) }
                else -> TextButton(onDismiss) { Text(stringResource(R.string.update_ok)) }
            }
        },
        dismissButton = when (state) {
            is UpdateDialogState.Available, UpdateDialogState.NeedsPermission -> {
                { TextButton(onDismiss) { Text(stringResource(R.string.update_not_now)) } }
            }
            else -> null
        },
    )
}

private val UpdateDialogState.icon: String
    get() = when (this) {
        is UpdateDialogState.UpToDate -> "check_circle"
        is UpdateDialogState.Available, is UpdateDialogState.AvailableWithoutApk -> "system_update"
        is UpdateDialogState.Downloading, is UpdateDialogState.Installing -> "download"
        UpdateDialogState.NeedsPermission -> "security"
        UpdateDialogState.CheckFailed, is UpdateDialogState.DownloadFailed, UpdateDialogState.InstallFailed -> "error"
    }

@Composable
private fun UpdateDialogState.title(): String = when (this) {
    is UpdateDialogState.UpToDate -> stringResource(R.string.update_up_to_date, current)
    is UpdateDialogState.Available -> stringResource(R.string.update_available, version)
    is UpdateDialogState.AvailableWithoutApk -> stringResource(R.string.settings_check_updates)
    is UpdateDialogState.Downloading -> stringResource(R.string.update_downloading, version)
    is UpdateDialogState.Installing -> stringResource(R.string.update_installing, version)
    UpdateDialogState.NeedsPermission -> stringResource(R.string.update_action)
    UpdateDialogState.CheckFailed -> stringResource(R.string.update_check_failed)
    is UpdateDialogState.DownloadFailed -> stringResource(
        R.string.update_download_failed,
        stringResource(
            when (reason) {
                DownloadFailure.NETWORK -> R.string.update_failure_network
                DownloadFailure.VERIFICATION -> R.string.update_failure_verification
            },
        ),
    )
    UpdateDialogState.InstallFailed -> stringResource(R.string.update_install_failed_unknown)
}

@Composable
private fun Notes(notes: String) {
    if (notes.isBlank()) return
    Text(
        stringResource(R.string.update_whats_new),
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.semantics { heading() },
    )
    // Long notes scroll inside the dialog, so the buttons stay in view.
    Text(
        notes,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Progress(state: UpdateDialogState.Downloading) {
    val fraction = if (state.total > 0) (state.downloaded.toFloat() / state.total).coerceIn(0f, 1f) else 0f
    val progress by animateFloatAsState(fraction, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "download")
    val description = stringResource(R.string.update_downloading, state.version)
    LinearWavyProgressIndicator(
        progress = { progress },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = description },
        // The default track is too faint on the light dialog.
        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    )
    Text(
        stringResource(R.string.update_progress, megabytes(state.downloaded), megabytes(state.total)),
        style = MaterialTheme.typography.bodyMedium.tabular(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private val Portuguese: Locale = Locale.forLanguageTag("pt-PT")

/** Bytes as megabytes with one decimal, e.g. «3,4». */
internal fun megabytes(bytes: Long): String = String.format(Portuguese, "%.1f", bytes / 1_000_000.0)
