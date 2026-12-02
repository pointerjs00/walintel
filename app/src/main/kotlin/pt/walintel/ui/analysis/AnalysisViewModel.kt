package pt.walintel.ui.analysis

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.walintel.analysis.AnalysisRepository
import pt.walintel.analysis.MonthAnalysis
import pt.walintel.core.analysis.RecurringState
import pt.walintel.data.RecurringRepository
import pt.walintel.data.TipRepository
import pt.walintel.data.TransactionRepository
import java.time.YearMonth

/**
 * Análise. [month] is the month on screen, between [firstMonth] and [lastMonth] (the first and
 * last with data). [analysis] is the newest analysis computed, which for a moment after a month
 * change may still be the previous month's (the screen keeps it rather than going blank). When
 * the month could not be analysed, [failed] is true (the analysis tries again by itself). Nothing
 * shows until [loaded], so "no data" never flashes.
 */
data class AnalysisUiState(
    val loaded: Boolean = false,
    val hasData: Boolean = false,
    val month: YearMonth? = null,
    val firstMonth: YearMonth? = null,
    val lastMonth: YearMonth? = null,
    val analysis: MonthAnalysis? = null,
    val failed: Boolean = false,
)

private data class Range(val first: YearMonth, val last: YearMonth, val month: YearMonth)

/** [result] is null while the month is still being computed. */
private data class Loaded(val range: Range?, val result: Result<MonthAnalysis>?)

/**
 * Análise's data. It opens on [initialMonth] (the month Início had on screen), or follows the
 * latest month with data when it is null; [showMonth] moves it, and choosing the latest month
 * goes back to following it (e.g. into a new import). Fixed costs are confirmed, ignored and
 * reactivated here, and tips dismissed for good.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = AnalysisViewModel.Factory::class)
class AnalysisViewModel @AssistedInject constructor(
    @Assisted initialMonth: YearMonth?,
    transactions: TransactionRepository,
    analysis: AnalysisRepository,
    private val recurring: RecurringRepository,
    private val tips: TipRepository,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(initialMonth: YearMonth?): AnalysisViewModel
    }

    /** Chosen by the user; null follows the latest month. */
    private val selected = MutableStateFlow(initialMonth)

    /** The latest month with data, as last seen. */
    @Volatile
    private var latest: YearMonth? = null

    private val range: Flow<Range?> = combine(transactions.observeMonthsWithData(), selected) { months, chosen ->
        val first = months.firstOrNull() ?: return@combine null
        val last = months.last()
        latest = last
        Range(first, last, (chosen ?: last).coerceIn(first, last))
    }.distinctUntilChanged()

    private val loaded: Flow<Loaded> = range.flatMapLatest { r ->
        if (r == null) {
            flowOf(Loaded(null, null))
        } else {
            // The new month shows in the header at once; its analysis follows.
            analysis.observe(r.month).map { Loaded(r, it) }.onStart { emit(Loaded(r, null)) }
        }
    }

    val state: StateFlow<AnalysisUiState> = loaded
        .scan(AnalysisUiState()) { previous, l ->
            AnalysisUiState(
                loaded = true,
                hasData = l.range != null,
                month = l.range?.month,
                firstMonth = l.range?.first,
                lastMonth = l.range?.last,
                analysis = when {
                    l.range == null -> null
                    else -> l.result?.getOrNull() ?: previous.analysis.takeIf { l.result == null }
                },
                failed = l.result?.isFailure == true,
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AnalysisUiState())

    fun showMonth(month: YearMonth) {
        selected.value = month.takeIf { it != latest }
    }

    /** Shows the shared [month], or follows the latest month when it is null. */
    fun showShared(month: YearMonth?) {
        selected.value = month
    }

    /** Sets what the user says about the fixed cost with [key] (Confirmar, Ignorar or Reativar). */
    fun setRecurringState(key: String, state: RecurringState) {
        viewModelScope.launch { recurring.setState(key, state) }
    }

    /** Dismisses the tip with [key]: it does not come back for its month. */
    fun dismissTip(key: String) {
        viewModelScope.launch { tips.dismiss(key) }
    }
}
