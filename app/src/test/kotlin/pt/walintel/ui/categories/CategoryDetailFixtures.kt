package pt.walintel.ui.categories

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import pt.walintel.analysis.BudgetProgress
import pt.walintel.core.analysis.MerchantTotal
import pt.walintel.core.analysis.MonthTotal
import pt.walintel.core.analysis.monthEndProjection
import pt.walintel.core.analysis.perDayLeft
import pt.walintel.data.db.TransactionWithCategory
import pt.walintel.ui.navigation.CategoryDetailRoute
import pt.walintel.ui.transactions.Groceries
import pt.walintel.ui.transactions.Today
import pt.walintel.ui.transactions.sampleItems
import pt.walintel.ui.transactions.tx
import java.time.YearMonth

// Synthetic data only: invented merchants.

internal val DetailMonth: YearMonth = YearMonth.of(2026, 11)

/**
 * Supermercado in November: three purchases (61,10 €), an average of 52,40 € and six months of
 * history.
 */
internal fun sampleDetailState(budget: BudgetProgress? = null): CategoryDetailUiState {
    val movements = listOf(
        sampleItems().first { it.transaction.id == 1L },
        TransactionWithCategory(tx(10, Today.minusDays(6), "CONTINENTE BOM DIA", -2_890, Groceries.id), Groceries),
        TransactionWithCategory(tx(11, Today.minusDays(15), "LIDL LISBOA", -870, Groceries.id), Groceries),
    )
    val day = Today.dayOfMonth
    val daysInMonth = DetailMonth.lengthOfMonth()
    // Purchases on the 14th (8,70 €), 23rd (28,90 €) and the 29th (23,50 €).
    val spends = mapOf(14 to 870L, 23 to 2_890L, 29 to 2_350L)
    val daily = (1..daysInMonth).runningFold(0L) { acc, d -> acc + (spends[d] ?: 0L) }.drop(1)
    val previousDaily = (1..30).map { d -> d * 180L }
    return CategoryDetailUiState(
        loaded = true,
        month = DetailMonth,
        category = Groceries,
        totalCents = 6_110,
        averageCents = 5_240,
        history = listOf(4_820L, 5_510L, 3_960L, 6_430L, 5_330L, 6_110L).mapIndexed { i, cents ->
            MonthTotal(DetailMonth.minusMonths(5L - i), cents)
        },
        budget = budget,
        daily = daily,
        previousDaily = previousDaily,
        day = day,
        projectionCents = monthEndProjection(6_110, day, daysInMonth),
        perDayLeftCents = budget?.let { perDayLeft(it.limitCents, it.spentCents, daysInMonth - day) },
        merchants = listOf(
            MerchantTotal("M:CONTINENTE BOM DIA", 2_890, 1, 2_890),
            MerchantTotal("M:PINGO DOCE M", 2_350, 1, 2_350),
            MerchantTotal("M:LIDL LISBOA", 870, 1, 870),
        ),
        movements = movements,
        today = Today,
    )
}

/** The detail screen showing [state], with every action counted by the caller's lambdas. */
internal fun staticCategoryDetail(
    state: CategoryDetailUiState = sampleDetailState(),
): @Composable (CategoryDetailRoute, PaddingValues, CategoryDetailNavigation) -> Unit = { _, padding, nav ->
    CategoryDetailScreen(
        state = state,
        contentPadding = padding,
        onBack = nav.onBack,
        onOpenMovement = {},
        onSeeAll = { nav.openTransactions(state.seeAllFilter) },
        onSaveBudget = {},
        onRemoveBudget = {},
    )
}

internal val NearBudget = BudgetProgress(Groceries.id, spentCents = 6_110, limitCents = 7_000)
