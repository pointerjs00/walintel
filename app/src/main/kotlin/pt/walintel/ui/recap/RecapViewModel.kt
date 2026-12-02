package pt.walintel.ui.recap

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import pt.walintel.analysis.AnalysisRepository
import pt.walintel.analysis.MonthAnalysis
import java.time.YearMonth

/**
 * The recap of [month]. [analysis] is null until it is computed, or when it could not be
 * ([failed]; it is tried again by itself). [lastMonth] is the latest month with movements.
 */
data class RecapUiState(
    val month: YearMonth,
    val analysis: MonthAnalysis? = null,
    val failed: Boolean = false,
    val lastMonth: YearMonth? = null,
)

@HiltViewModel(assistedFactory = RecapViewModel.Factory::class)
class RecapViewModel @AssistedInject constructor(
    @Assisted month: YearMonth,
    analysis: AnalysisRepository,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(month: YearMonth): RecapViewModel
    }

    val state: StateFlow<RecapUiState> = combine(analysis.observe(month), analysis.observeLatestMonth()) { result, last ->
        RecapUiState(month, analysis = result.getOrNull(), failed = result.isFailure, lastMonth = last)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RecapUiState(month))
}
