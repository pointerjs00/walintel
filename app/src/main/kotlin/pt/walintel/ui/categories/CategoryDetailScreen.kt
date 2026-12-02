package pt.walintel.ui.categories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.walintel.R
import pt.walintel.analysis.BudgetProgress
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatMonthName
import pt.walintel.core.format.formatMonthYear
import pt.walintel.core.format.formatRelativeDay
import pt.walintel.core.tips.BudgetLevel
import pt.walintel.core.tips.budgetLevel
import pt.walintel.data.TransactionFilter
import pt.walintel.data.db.CategoryEntity
import pt.walintel.ui.charts.MonthsChart
import pt.walintel.ui.components.AmountText
import pt.walintel.ui.components.BudgetBar
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.components.SectionCard
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.components.entrance
import pt.walintel.ui.components.rememberFirstScreenfulStagger
import pt.walintel.ui.home.AnalysisFailed
import pt.walintel.ui.home.TopFade
import pt.walintel.ui.home.fadeTop
import pt.walintel.ui.navigation.CategoryDetailRoute
import pt.walintel.ui.navigation.ScreenHeader
import pt.walintel.ui.theme.WalTheme
import pt.walintel.ui.theme.tabular
import pt.walintel.ui.transactions.DetailViewModel
import pt.walintel.ui.transactions.TransactionDetail
import pt.walintel.ui.transactions.TransactionRow

/** Where the category detail goes: back, and the movements tab with a filter. */
class CategoryDetailNavigation(
    val onBack: () -> Unit,
    val openTransactions: (TransactionFilter) -> Unit,
)

/**
 * The category detail of [route], wired to its view model (one per back-stack entry, created for
 * the route). A movement opens its detail sheet, as in Movimentos.
 */
@Composable
fun CategoryDetailDestination(
    route: CategoryDetailRoute,
    contentPadding: PaddingValues,
    navigation: CategoryDetailNavigation,
    viewModel: CategoryDetailViewModel = hiltViewModel<CategoryDetailViewModel, CategoryDetailViewModel.Factory>(
        creationCallback = { factory -> factory.create(route) },
    ),
    detailViewModel: DetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // The movement's detail reports what categorizing changed here, above the bottom inset.
    val snackbar = remember { SnackbarHostState() }
    Box(Modifier.fillMaxSize()) {
        CategoryDetailScreen(
            state = state,
            contentPadding = contentPadding,
            onBack = navigation.onBack,
            onOpenMovement = detailViewModel::open,
            onSeeAll = { navigation.openTransactions(state.seeAllFilter) },
            onSaveBudget = { viewModel.setBudget(it) },
            onRemoveBudget = { viewModel.removeBudget() },
        )
        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).padding(bottom = contentPadding.calculateBottomPadding()),
        )
    }
    TransactionDetail(detailViewModel, snackbar)
}

/**
 * One category in one month: the avatar, the name, the month's total and the average at the top;
 * its last 6 months as bars; its budget (expense categories only) with its bar, or «Definir
 * orçamento»; its movements of the month, each opening its detail ([onOpenMovement]); and «Ver
 * todos em Movimentos» ([onSeeAll]). The budget opens the [BudgetSheet]. The content scrolls and
 * applies [contentPadding] inside.
 */
@Composable
fun CategoryDetailScreen(
    state: CategoryDetailUiState,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenMovement: (Long) -> Unit,
    onSeeAll: () -> Unit,
    onSaveBudget: (Long) -> Unit,
    onRemoveBudget: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var editingBudget by rememberSaveable { mutableStateOf(false) }
    val direction = LocalLayoutDirection.current
    val top = contentPadding.calculateTopPadding()
    val bottom = contentPadding.calculateBottomPadding()
    val category = state.category
    val palette = WalTheme.colors.categories
    val color = category?.let { palette[it.colorIndex.mod(palette.size)] }

    Column(
        modifier
            .fillMaxSize()
            .padding(
                start = contentPadding.calculateStartPadding(direction),
                end = contentPadding.calculateEndPadding(direction),
            ),
    ) {
        ScreenHeader(title = category?.name.orEmpty(), onBack = onBack, modifier = Modifier.padding(top = top))
        when {
            // Nothing until the first answer, rather than zeros.
            !state.loaded -> Unit
            state.failed -> AnalysisFailed(Modifier.weight(1f).padding(bottom = bottom))
            category != null -> DetailContent(
                state = state,
                category = category,
                color = color ?: MaterialTheme.colorScheme.primary,
                bottom = contentPadding.calculateBottomPadding(),
                onOpenMovement = onOpenMovement,
                onSeeAll = onSeeAll,
                onEditBudget = { editingBudget = true },
            )
        }
    }

    if (editingBudget && category != null && state.canBudget) {
        BudgetSheet(
            categoryName = category.name,
            icon = category.icon,
            color = color,
            currentCents = state.budget?.limitCents,
            onSave = onSaveBudget,
            onRemove = onRemoveBudget,
            onDismiss = { editingBudget = false },
        )
    }
}

@Composable
private fun DetailContent(
    state: CategoryDetailUiState,
    category: CategoryEntity,
    color: Color,
    bottom: Dp,
    onOpenMovement: (Long) -> Unit,
    onSeeAll: () -> Unit,
    onEditBudget: () -> Unit,
) {
    val stagger = rememberFirstScreenfulStagger()
    val monthName = formatMonthName(state.month)
    // The rows bring their own 16 dp inside; everything else sits 16 dp in, so the avatars line
    // up with the cards' edges.
    val inset = Modifier.padding(horizontal = 16.dp)
    val days = remember(state.movements) { state.movements.groupBy { it.transaction.bookingDate }.toList() }
    LazyColumn(
        // The content fades out as it scrolls under the header, as on Início and Análise.
        Modifier.fillMaxSize().fadeTop(TopFade),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottom + 24.dp),
    ) {
        item(key = "total") {
            Total(state, category, color, inset.padding(bottom = 12.dp).entrance(stagger(0)))
        }
        item(key = "months") {
            SectionCard(inset.padding(bottom = 12.dp).entrance(stagger(1))) {
                Text(
                    stringResource(R.string.analysis_months),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                MonthsChart(totals = state.history, selected = state.month, color = color)
            }
        }
        if (state.canBudget) {
            item(key = "budget") {
                Budget(state.budget, color, onEditBudget, inset.padding(bottom = 12.dp).entrance(stagger(2)))
            }
        }
        item(key = "movementsTitle") {
            Text(
                if (state.movements.isEmpty()) {
                    stringResource(R.string.category_detail_no_movements, monthName)
                } else {
                    pluralStringResource(R.plurals.category_detail_movements, state.movements.size, state.movements.size, monthName)
                },
                style = MaterialTheme.typography.titleMedium,
                modifier = inset
                    .padding(start = 4.dp, top = 12.dp)
                    .semantics { heading() }
                    .entrance(stagger(3)),
            )
        }
        var index = 4
        for ((day, items) in days) {
            val dayIndex = index++
            item(key = "day-$day", contentType = "day") {
                Text(
                    formatRelativeDay(day, state.today),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = inset.padding(start = 4.dp, top = 12.dp, bottom = 2.dp).entrance(stagger(dayIndex)),
                )
            }
            val first = index
            itemsIndexed(items, key = { _, it -> it.transaction.id }, contentType = { _, _ -> "movement" }) { i, item ->
                val motion = MaterialTheme.motionScheme
                TransactionRow(
                    item,
                    day = formatRelativeDay(day, state.today),
                    onClick = { onOpenMovement(item.transaction.id) },
                    modifier = Modifier
                        .animateItem(fadeInSpec = null, placementSpec = motion.defaultSpatialSpec(), fadeOutSpec = motion.fastEffectsSpec())
                        .entrance(stagger(first + i)),
                )
            }
            index += items.size
        }
        item(key = "seeAll") {
            TextButton(
                onClick = onSeeAll,
                modifier = inset.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
            ) {
                Text(stringResource(R.string.category_detail_see_all), style = MaterialTheme.typography.labelLarge)
                Symbol("arrow_forward", size = 18.dp, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** Avatar, month, the month's total (rolling digits) and the average; read together. */
@Composable
private fun Total(state: CategoryDetailUiState, category: CategoryEntity, color: Color, modifier: Modifier) {
    val month = formatMonthYear(state.month)
    val average = state.averageCents
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        CategoryAvatar(icon = category.icon, color = color, size = 64.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(month, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AmountText(cents = state.totalCents, style = MaterialTheme.typography.displaySmall, signed = state.signedTotal)
            if (average != null) {
                Text(
                    stringResource(R.string.category_detail_average, formatEuros(average)),
                    style = MaterialTheme.typography.bodyMedium.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** «Orçamento: X de Y» with its bar, or «Definir orçamento»; either opens the budget sheet. */
@Composable
private fun Budget(budget: BudgetProgress?, color: Color, onEdit: () -> Unit, modifier: Modifier) {
    val colors = WalTheme.colors
    Surface(
        onClick = onEdit,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        if (budget == null) {
            Row(
                Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Symbol("add_circle", tint = MaterialTheme.colorScheme.primary)
                Text(
                    stringResource(R.string.category_detail_set_budget),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        } else {
            val level = budgetLevel(budget.spentCents, budget.limitCents)
            // Colour alone does not say it: the level is read out too.
            val state = when (level) {
                BudgetLevel.OVER_100 -> stringResource(R.string.home_budget_over)
                BudgetLevel.AT_LIMIT -> stringResource(R.string.home_budget_at_limit)
                BudgetLevel.WARN_80 -> stringResource(R.string.home_budget_near)
                null -> null
            }
            val editLabel = stringResource(R.string.category_detail_edit_budget)
            Column(
                Modifier
                    .padding(20.dp)
                    .semantics { if (state != null) stateDescription = state },
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.category_detail_budget, formatEuros(budget.spentCents), formatEuros(budget.limitCents)),
                        style = MaterialTheme.typography.titleMedium.tabular(),
                        color = if (level == BudgetLevel.OVER_100) colors.expense else Color.Unspecified,
                        modifier = Modifier.weight(1f),
                    )
                    Symbol(
                        "edit",
                        size = 20.dp,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clearAndSetSemantics { contentDescription = editLabel },
                    )
                }
                BudgetBar(budget.spentCents, budget.limitCents, tint = color)
            }
        }
    }
}
