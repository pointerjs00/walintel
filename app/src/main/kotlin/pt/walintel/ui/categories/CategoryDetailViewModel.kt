package pt.walintel.ui.categories

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.walintel.analysis.AnalysisRepository
import pt.walintel.analysis.BudgetProgress
import pt.walintel.core.analysis.MonthTotal
import pt.walintel.core.rules.CategoryType
import pt.walintel.data.BudgetRepository
import pt.walintel.data.CategoryRepository
import pt.walintel.data.TransactionFilter
import pt.walintel.data.TransactionRepository
import pt.walintel.data.db.CategoryEntity
import pt.walintel.data.db.TransactionWithCategory
import pt.walintel.di.ApplicationScope
import pt.walintel.ui.navigation.CategoryDetailRoute
import pt.walintel.ui.transactions.daysOf
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth

/**
 * One category in [month]. [totalCents] is the month's total in the category's own direction (as
 * in the month summary: refunds offset); [averageCents] the average of up to 3 earlier comparable
 * months, null without history, when it is not positive, or for a category that is not an expense;
 * [history] the 6 months
 * ending at [month]. Only expense categories have a [budget]: null when none is set. A neutral
 * category's total is its signed net amount ([signedTotal]). When the analysis could not be
 * computed, [failed] is true (it tries again by itself) and [category] still has the name; a
 * category that no longer exists (a stale route) is a failure too, with no [category]. Nothing
 * shows until [loaded].
 */
data class CategoryDetailUiState(
    val month: YearMonth,
    val loaded: Boolean = false,
    val failed: Boolean = false,
    val category: CategoryEntity? = null,
    val totalCents: Long = 0,
    val averageCents: Long? = null,
    val history: List<MonthTotal> = emptyList(),
    val budget: BudgetProgress? = null,
    /** The category's movements in [month], newest first. */
    val movements: List<TransactionWithCategory> = emptyList(),
    val today: LocalDate = LocalDate.MIN,
) {
    /** Budgets are monthly limits on spending, so only expense categories have one. */
    val canBudget: Boolean get() = category?.type == CategoryType.EXPENSE

    /** A neutral category moves money both ways, so its total shows its sign. */
    val signedTotal: Boolean get() = category?.type == CategoryType.NEUTRAL

    /** «Ver todos em Movimentos»: the category's movements in [month]. */
    val seeAllFilter: TransactionFilter get() = TransactionFilter(categoryId = category?.id, month = month)
}

/**
 * The detail of the category and month of [route]: the shared analysis of the month (average and
 * budget), the category's 6 months and its movements, kept up to date. Budgets are written in
 * the app scope, so leaving the screen right after «Gravar» still saves.
 */
@HiltViewModel(assistedFactory = CategoryDetailViewModel.Factory::class)
class CategoryDetailViewModel @AssistedInject constructor(
    @Assisted private val route: CategoryDetailRoute,
    transactions: TransactionRepository,
    categories: CategoryRepository,
    analysis: AnalysisRepository,
    private val budgets: BudgetRepository,
    clock: Clock,
    @ApplicationScope private val appScope: CoroutineScope,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(route: CategoryDetailRoute): CategoryDetailViewModel
    }

    val state: StateFlow<CategoryDetailUiState> = combine(
        // Archived too: an old month may open a category that is no longer listed.
        categories.observeAll(includeArchived = true),
        analysis.observe(route.month),
        analysis.observeCategoryHistory(route.categoryId, route.month),
        transactions.observe(TransactionFilter(categoryId = route.categoryId, month = route.month)),
        daysOf(clock),
    ) { all, month, history, movements, today ->
        val analysed = month.getOrNull()
        val totals = history.getOrNull()
        val category = all.firstOrNull { it.id == route.categoryId }
        val isExpense = category?.type == CategoryType.EXPENSE
        CategoryDetailUiState(
            month = route.month,
            loaded = true,
            failed = category == null || analysed == null || totals == null,
            category = category,
            totalCents = totals?.lastOrNull()?.cents ?: 0L,
            // As on Início: an average that is not positive (refunds outweighed spending) is not shown.
            averageCents = if (isExpense) analysed?.averages?.get(route.categoryId)?.takeIf { it > 0 } else null,
            history = totals.orEmpty(),
            budget = if (isExpense) analysed?.budgets?.firstOrNull { it.categoryId == route.categoryId } else null,
            movements = movements,
            today = today,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoryDetailUiState(route.month))

    /** Sets the category's monthly limit; nothing that is not above zero is written. */
    fun setBudget(limitCents: Long): Job = appScope.launch {
        if (limitCents > 0) budgets.set(route.categoryId, limitCents)
    }

    fun removeBudget(): Job = appScope.launch { budgets.remove(route.categoryId) }
}
