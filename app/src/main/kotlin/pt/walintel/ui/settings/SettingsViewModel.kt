package pt.walintel.ui.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pt.walintel.core.tips.TipThresholds
import pt.walintel.data.ImportRepository
import pt.walintel.data.SettingsRepository
import pt.walintel.data.TipRepository
import pt.walintel.data.db.ImportEntity
import pt.walintel.ui.theme.ThemeMode
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject

data class SettingsUiState(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val importCount: Int = 0,
    val thresholds: TipThresholds = TipThresholds(),
    val dismissedTips: Int = 0,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    imports: ImportRepository,
    private val tips: TipRepository,
) : ViewModel() {
    val state: StateFlow<SettingsUiState> = combine(
        settings.themeMode,
        imports.observeAll(),
        settings.tipThresholds,
        tips.observeDismissedCount(),
    ) { mode, all, thresholds, dismissed ->
        SettingsUiState(themeMode = mode, importCount = all.size, thresholds = thresholds, dismissedTips = dismissed)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    fun setThemeMode(mode: ThemeMode): Job = viewModelScope.launch { settings.setThemeMode(mode) }

    fun setSmallSpend(cents: Long) = write { settings.updateTipThresholds { it.copy(smallSpendCents = cents) } }

    fun setPaceMinAverage(cents: Long) = write { settings.updateTipThresholds { it.copy(paceMinAverageCents = cents) } }

    /** [tenths]: 18 is 1,8×. */
    fun setWeekdayFactor(tenths: Int) = write { settings.updateTipThresholds { it.copy(weekdayFactor = tenths / 10.0) } }

    fun resetTips() = write { tips.resetAll() }

    /**
     * Goes on if the user leaves right away. What cannot be stored is logged and stays as it was.
     */
    private fun write(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(NonCancellable) { block() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("WalIntel", "Could not change the tip settings", e)
            }
        }
    }
}

/** One import in the history, with the day it happened in the device's time zone. */
data class ImportRow(
    val id: Long,
    val fileName: String,
    val day: LocalDate,
    val added: Int,
    val duplicates: Int,
)

data class ImportsUiState(
    /** Newest first. */
    val rows: List<ImportRow> = emptyList(),
    val loaded: Boolean = false,
)

@HiltViewModel
class ImportsViewModel @Inject constructor(imports: ImportRepository, clock: Clock) : ViewModel() {
    val state: StateFlow<ImportsUiState> = imports.observeAll()
        .map { all -> ImportsUiState(rows = all.map { it.toRow(clock) }, loaded = true) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ImportsUiState())
}

private fun ImportEntity.toRow(clock: Clock) = ImportRow(
    id = id,
    fileName = fileName,
    day = Instant.ofEpochMilli(importedAt).atZone(clock.zone).toLocalDate(),
    added = added,
    duplicates = duplicates,
)
