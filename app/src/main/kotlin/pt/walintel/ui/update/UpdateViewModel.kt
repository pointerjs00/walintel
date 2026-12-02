package pt.walintel.ui.update

import android.util.Log
import android.content.ActivityNotFoundException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pt.walintel.update.DownloadVerificationException
import pt.walintel.update.Downloader
import pt.walintel.update.InstallEvents
import pt.walintel.update.InstallOutcome
import pt.walintel.update.Installer
import pt.walintel.update.UpdateCheck
import pt.walintel.update.UpdateConfig
import pt.walintel.update.UpdatePolicy
import pt.walintel.update.UpdateSource
import javax.inject.Inject

enum class DownloadFailure { NETWORK, VERIFICATION }

/** What the update dialog shows; null when it is closed. */
sealed interface UpdateDialogState {
    data class UpToDate(val current: String) : UpdateDialogState

    data class Available(val version: String, val notes: String) : UpdateDialogState

    /** A newer release exists, but without an APK to install yet. */
    data class AvailableWithoutApk(val version: String) : UpdateDialogState

    data class Downloading(val version: String, val downloaded: Long, val total: Long) : UpdateDialogState

    /**
     * Handed to the system; waiting for its confirmation or result. It can be closed: the
     * result may never come (e.g. the user leaves the system's confirmation with Home).
     */
    data class Installing(val version: String) : UpdateDialogState

    data object NeedsPermission : UpdateDialogState

    data object CheckFailed : UpdateDialogState

    data class DownloadFailed(val reason: DownloadFailure) : UpdateDialogState

    /**
     * The details (often system text in English) go to the log; the user sees a generic message.
     */
    data object InstallFailed : UpdateDialogState
}

data class UpdateUiState(
    /** The version Início's banner tells about, or null for no banner. */
    val banner: String? = null,
    val dialog: UpdateDialogState? = null,
    /** A manual check is running. */
    val checking: Boolean = false,
)

/**
 * The updater's state for the whole app. It belongs to the activity (not to a screen), so a
 * download goes on when the user leaves Definições, and Início's banner, Definições' row and the
 * dialog all see the same state.
 *
 * Checks on open are silent: a failure shows nothing. Manual checks always answer.
 */
@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val source: UpdateSource,
    private val policy: UpdatePolicy,
    private val downloader: Downloader,
    private val installer: Installer,
    private val events: InstallEvents,
    private val config: UpdateConfig,
) : ViewModel() {
    private val _state = MutableStateFlow(UpdateUiState())
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    /** The update the user can install now (from a check or the banner). */
    private var available: UpdateCheck.Available? = null
    private var checkedOnOpen = false
    private var checkJob: Job? = null
    private var downloadJob: Job? = null

    /** The activity is in the foreground: the only time the system's confirmation can open. */
    private var resumed = false

    /** APKs left from an earlier update (installed or not) go when the app starts. */
    private val cleanup: Job = viewModelScope.launch {
        withContext(Dispatchers.IO) { config.dir.listFiles()?.forEach { it.delete() } }
    }

    init {
        viewModelScope.launch {
            events.outcomes.collect { outcome ->
                if (_state.value.dialog !is UpdateDialogState.Installing) return@collect
                _state.update {
                    it.copy(
                        dialog = when (outcome) {
                            InstallOutcome.Succeeded, InstallOutcome.Aborted -> null
                            is InstallOutcome.Failed -> {
                                Log.e("WalIntel", "Install failed: ${outcome.message}")
                                UpdateDialogState.InstallFailed
                            }
                        },
                    )
                }
            }
        }
        // The system asks the user to confirm: open it now if the app is in front, else on resume.
        viewModelScope.launch {
            events.pendingConfirmation.collect { if (it != null && resumed) openPendingConfirmation() }
        }
    }

    internal suspend fun awaitCleanup() = cleanup.join()

    /** The check when the app opens: once per view model, and as [UpdatePolicy] allows. */
    fun checkOnOpen() {
        if (checkedOnOpen) return
        checkedOnOpen = true
        viewModelScope.launch {
            try {
                if (!policy.shouldCheckOnOpen()) return@launch
                val result = source.check(config.currentVersion)
                policy.markChecked()
                if (result is UpdateCheck.Available && policy.shouldNotify(result.version)) {
                    available = result
                    _state.update { it.copy(banner = result.version) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.i("WalIntel", "Update check on open failed", e)
            }
        }
    }

    /** «Procurar atualizações». */
    fun checkNow() {
        if (_state.value.checking || downloadJob?.isActive == true) return
        _state.update { it.copy(checking = true) }
        checkJob = viewModelScope.launch {
            val dialog = try {
                when (val result = source.check(config.currentVersion)) {
                    UpdateCheck.UpToDate -> UpdateDialogState.UpToDate(config.currentVersion)
                    is UpdateCheck.Unavailable -> UpdateDialogState.AvailableWithoutApk(result.version)
                    is UpdateCheck.Available -> {
                        available = result
                        UpdateDialogState.Available(result.version, result.notes)
                    }
                }.also { policy.markChecked() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.i("WalIntel", "Update check failed", e)
                UpdateDialogState.CheckFailed
            }
            _state.update { it.copy(checking = false, dialog = dialog) }
        }
    }

    /** «Atualizar», in the dialog or on Início's banner. */
    fun update() {
        val update = available ?: return
        if (downloadJob?.isActive == true) return
        if (!installer.canInstall()) {
            _state.update { it.copy(banner = null, dialog = UpdateDialogState.NeedsPermission) }
            return
        }
        download(update)
    }

    /** «Dar autorização». If the system's settings cannot be opened, the install fails. */
    fun openPermissionSettings() {
        try {
            installer.openInstallPermissionSettings()
        } catch (e: ActivityNotFoundException) {
            Log.e("WalIntel", "No install permission settings to open", e)
            _state.update { it.copy(dialog = UpdateDialogState.InstallFailed) }
        } catch (e: SecurityException) {
            Log.e("WalIntel", "Install permission settings refused", e)
            _state.update { it.copy(dialog = UpdateDialogState.InstallFailed) }
        }
    }

    /**
     * The activity is in front again: go on if the install permission was just given, and open
     * the system's confirmation if it is waiting.
     */
    fun onResume() {
        resumed = true
        if (_state.value.dialog == UpdateDialogState.NeedsPermission && installer.canInstall()) {
            available?.let { download(it) }
        }
        openPendingConfirmation()
    }

    fun onPause() {
        resumed = false
    }

    private fun openPendingConfirmation() {
        if (_state.value.dialog !is UpdateDialogState.Installing) return
        val confirm = events.takeConfirmation() ?: return
        try {
            installer.openConfirmation(confirm)
        } catch (e: ActivityNotFoundException) {
            Log.w("WalIntel", "No install confirmation to open", e)
            _state.update { it.copy(dialog = UpdateDialogState.InstallFailed) }
        } catch (e: SecurityException) {
            Log.w("WalIntel", "Install confirmation refused", e)
            _state.update { it.copy(dialog = UpdateDialogState.InstallFailed) }
        }
    }

    /** «Cancelar» during the download. */
    fun cancel() {
        downloadJob?.cancel()
        downloadJob = null
        _state.update { it.copy(dialog = null) }
    }

    /**
     * «Agora não», «OK», «Fechar» and closing the dialog. A download only stops with [cancel];
     * closing while installing leaves the APK in place, so «Atualizar» again reuses it.
     */
    fun dismissDialog() {
        when (_state.value.dialog) {
            is UpdateDialogState.Downloading -> return
            is UpdateDialogState.Installing -> {
                downloadJob?.cancel()
                events.takeConfirmation()
            }
            else -> Unit
        }
        _state.update { it.copy(dialog = null) }
    }

    /** Closing Início's banner: that version is not announced again. */
    fun dismissBanner() {
        val version = _state.value.banner ?: return
        _state.update { it.copy(banner = null) }
        viewModelScope.launch { policy.markNotified(version) }
    }

    private fun download(update: UpdateCheck.Available) {
        val total = update.asset.size
        _state.update { it.copy(banner = null, dialog = UpdateDialogState.Downloading(update.version, 0, total)) }
        val previous = downloadJob
        downloadJob = viewModelScope.launch {
            try {
                previous?.cancelAndJoin()
                cleanup.join()
                // A confirmation left from an earlier try belongs to another session.
                events.takeConfirmation()
                val apk = downloader.download(update.asset, config.dir) { done, all ->
                    _state.update { state ->
                        if (state.dialog is UpdateDialogState.Downloading) {
                            state.copy(dialog = UpdateDialogState.Downloading(update.version, done, all))
                        } else {
                            state
                        }
                    }
                }
                _state.update { it.copy(dialog = UpdateDialogState.Installing(update.version)) }
                installer.install(apk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: DownloadVerificationException) {
                Log.w("WalIntel", "Downloaded update rejected", e)
                _state.update { it.copy(dialog = UpdateDialogState.DownloadFailed(DownloadFailure.VERIFICATION)) }
            } catch (e: Exception) {
                Log.e("WalIntel", "Update download or install failed", e)
                val dialog = if (_state.value.dialog is UpdateDialogState.Installing) {
                    UpdateDialogState.InstallFailed
                } else {
                    UpdateDialogState.DownloadFailed(DownloadFailure.NETWORK)
                }
                _state.update { it.copy(dialog = dialog) }
            }
        }
    }
}
