package pt.walintel.ui.recap

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pt.walintel.data.SettingsRepository
import pt.walintel.data.TipRepository
import pt.walintel.recap.RecapScheduler
import javax.inject.Inject

data class RecapSetupUiState(
    val loaded: Boolean = false,
    /** The stored setting; whether a notification would really show is the system's to say. */
    val enabled: Boolean = true,
    val cardDismissed: Boolean = false,
    /** Whether the notification permission was ever asked for. */
    val asked: Boolean = false,
)

/** Turns the month recap on and off, for the switch in Definições and the card in Análise. */
@HiltViewModel
class RecapSetupViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val tips: TipRepository,
    private val scheduler: RecapScheduler,
) : ViewModel() {
    val state: StateFlow<RecapSetupUiState> = combine(
        settings.recapNotifications,
        tips.observeDismissed(),
        settings.notificationsAsked,
    ) { enabled, dismissed, asked ->
        RecapSetupUiState(loaded = true, enabled = enabled, cardDismissed = TipRepository.RECAP_CARD_KEY in dismissed, asked = asked)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RecapSetupUiState())

    fun setEnabled(enabled: Boolean) {
        // Leaving the screen must not stop it between the setting and the schedule.
        launchLogging { withContext(NonCancellable) { scheduler.setEnabled(enabled) } }
    }

    fun markAsked() {
        launchLogging { settings.markNotificationsAsked() }
    }

    fun dismissCard() {
        launchLogging { tips.dismiss(TipRepository.RECAP_CARD_KEY) }
    }

    /**
     * A setting that cannot be stored or scheduled is logged, and the screen keeps the stored
     * state.
     */
    private fun launchLogging(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("WalIntel", "Could not change the month recap", e)
            }
        }
    }
}
