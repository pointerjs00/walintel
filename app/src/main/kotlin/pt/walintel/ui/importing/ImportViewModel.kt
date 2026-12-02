package pt.walintel.ui.importing

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pt.walintel.analysis.BudgetLine
import pt.walintel.analysis.BudgetLines
import pt.walintel.core.importing.ImportError
import pt.walintel.core.importing.ImportException
import pt.walintel.importing.ImportResult
import pt.walintel.importing.Importer
import pt.walintel.platform.IncomingFile
import java.time.YearMonth
import javax.inject.Inject

sealed interface ImportUiState {
    /** No import to show: the sheet is closed. */
    data object Idle : ImportUiState

    data object Reading : ImportUiState

    /** [budgets]: the budgets at 80% or more in the month of the last imported movement. */
    data class Done(val result: ImportResult, val budgets: List<BudgetLine> = emptyList()) : ImportUiState

    /** The file could not be imported; a null [error] means something unexpected went wrong. */
    data class Failed(val error: ImportError?) : ImportUiState
}

/**
 * The import flow: reads a file with [importer], then adds the [budgetLines] of the month of the
 * file's last movement to the summary. Without them (none set, or they could not be read) the
 * summary shows the rest.
 */
@HiltViewModel
class ImportViewModel @Inject constructor(
    private val importer: Importer,
    private val budgetLines: BudgetLines,
) : ViewModel() {
    /** For tests of the import alone: no budget lines. */
    constructor(importer: Importer) : this(importer, BudgetLines { emptyList() })

    private val _state = MutableStateFlow<ImportUiState>(ImportUiState.Idle)
    val state: StateFlow<ImportUiState> = _state.asStateFlow()

    private var job: Job? = null

    /** Imports [file]. A file that arrives while another is being read replaces it on screen. */
    fun import(file: IncomingFile) {
        job?.cancel()
        _state.value = ImportUiState.Reading
        job = viewModelScope.launch {
            _state.value = try {
                val result = importer.import(file.bytes, file.name)
                ImportUiState.Done(result, budgetsOf(result))
            } catch (e: ImportException) {
                ImportUiState.Failed(e.error)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // E.g. a database failure. The importer writes in one transaction, so nothing was saved.
                Log.e("WalIntel", "Import failed unexpectedly", e)
                ImportUiState.Failed(null)
            }
        }
    }

    /** The budget lines of the month of [result]'s last movement; none if they cannot be read. */
    private suspend fun budgetsOf(result: ImportResult): List<BudgetLine> {
        val month = result.to?.let(YearMonth::from) ?: return emptyList()
        return try {
            budgetLines.of(month)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The import itself is saved; the summary goes without the budget lines.
            Log.e("WalIntel", "Budget lines failed", e)
            emptyList()
        }
    }

    fun dismiss() {
        job?.cancel()
        job = null
        _state.value = ImportUiState.Idle
    }
}
