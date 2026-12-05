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
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatMonthName
import pt.walintel.core.format.formatMonthYear
import pt.walintel.core.format.formatRelativeDay
import pt.walintel.data.TransactionFilter
import pt.walintel.data.db.CategoryEntity
import pt.walintel.ui.charts.PaceChart
import pt.walintel.ui.components.ProgressRing
import pt.walintel.ui.components.ringStateText
import pt.walintel.ui.components.ringTone
import pt.walintel.ui.tips.counterpartName
import pt.walintel.ui.tips.inlineEuros
import pt.walintel.core.analysis.MerchantTotal
import androidx.compose.runtime.key
import androidx.compose.ui.text.style.TextOverflow
import pt.walintel.ui.components.AmountText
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
import pt.walintel.ui.transactions.DayCardRow
import pt.walintel.ui.transactions.TransactionRow

/**
 * Where the category detail goes: back, the movements tab with a filter (also «Ver todos nesta
 * loja» from a movement's detail), and the Regras with a rule's editor open ([openRule]).
 */
class CategoryDetailNavigation(
    val onBack: () -> Unit,
    val openTransactions: (TransactionFilter) -> Unit,
    val openRule: (Long) -> Unit = {},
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
    TransactionDetail(
        detailViewModel,
        snackbar,
        onOpenRule = navigation.openRule,
        onSeeMerchant = { name -> navigation.openTransactions(TransactionFilter(text = name)) },
    )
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
        ScreenHeader(
            title = category?.name.orEmpty(),
            onBack = onBack,
            modifier = Modifier.padding(top = top),
            actions = {
                if (state.loaded && !state.failed && state.canBudget) {
                    TextButton(onClick = { editingBudget = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.category_detail_budget_button), style = MaterialTheme.typography.labelLarge)
                    }
                }
            },
        )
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
            Hero(state, category, color, inset.padding(bottom = 12.dp).entrance(stagger(0)))
        }
        if (state.canBudget && state.daily.isNotEmpty()) {
            item(key = "pace") {
                Pace(state, inset.padding(bottom = 12.dp).entrance(stagger(1)))
            }
        }
        if (state.merchants.isNotEmpty()) {
            item(key = "merchants") {
                Merchants(state.merchants, inset.padding(bottom = 12.dp).entrance(stagger(2)))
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
                DayCardRow(
                    position = i,
                    count = items.size,
                    modifier = Modifier
                        .animateItem(fadeInSpec = null, placementSpec = motion.defaultSpatialSpec(), fadeOutSpec = motion.fastEffectsSpec())
                        .entrance(stagger(first + i)),
                ) {
                    TransactionRow(
                        item,
                        day = formatRelativeDay(day, state.today),
                        onClick = { onOpenMovement(item.transaction.id) },
                    )
                }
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

/** The month's total as a whole euro amount, "63 €". */
private fun wholeEuros(cents: Long): String = formatEuros(cents).removeSuffix(",00 €") + " €"

/**
 * The hero. With a budget: a ring with the share used and «gasto / limite», beside what is left
 * (or «Passaste X»), the per-day figure and the average. An expense category without one:
 * the month's total and, beside it, the average and the difference to it. Income and neutral
 * categories: the avatar and the (signed, for neutral) total, no ring.
 */
@Composable
private fun Hero(state: CategoryDetailUiState, category: CategoryEntity, color: Color, modifier: Modifier) {
    val colors = WalTheme.colors
    val budget = state.budget
    val average = state.averageCents
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (budget != null && budget.limitCents > 0) {
        val percent = (budget.spentCents * 100 / budget.limitCents).toInt().coerceAtLeast(0)
        val over = budget.spentCents > budget.limitCents
        val description = stringResource(
            R.string.category_detail_ring_description,
            formatEuros(budget.spentCents), formatEuros(budget.limitCents), percent,
        )
        // Colour alone does not say it: above, at or close to the limit is read out too.
        val level = ringStateText(budget.spentCents, budget.limitCents)?.let { stringResource(it) }
        SectionCard(modifier) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                ProgressRing(
                    fraction = budget.spentCents.toFloat() / budget.limitCents,
                    tone = ringTone(budget.spentCents, budget.limitCents),
                    size = 128.dp,
                    modifier = Modifier.clearAndSetSemantics {
                        contentDescription = description
                        if (level != null) stateDescription = level
                    },
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$percent%", style = MaterialTheme.typography.headlineSmall.tabular())
                        Text(
                            formatEuros(budget.spentCents),
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = muted,
                        )
                        Text(
                            "/ " + formatEuros(budget.limitCents),
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = muted,
                        )
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (over) {
                        Text(
                            stringResource(R.string.category_detail_over, formatEuros(budget.spentCents - budget.limitCents)),
                            style = MaterialTheme.typography.titleMedium.tabular(),
                            color = colors.expense,
                        )
                    } else {
                        Figure(stringResource(R.string.category_detail_available), formatEuros(budget.limitCents - budget.spentCents))
                    }
                    state.perDayLeftCents?.let {
                        Figure(stringResource(R.string.category_detail_per_day), formatEuros(it))
                    }
                    if (average != null) Figure(stringResource(R.string.category_detail_average), formatEuros(average))
                }
            }
        }
    } else if (state.canBudget) {
        Row(
            modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(formatMonthYear(state.month), style = MaterialTheme.typography.labelLarge, color = muted)
                AmountText(cents = state.totalCents, style = MaterialTheme.typography.displaySmall)
            }
            if (average != null) {
                val diff = state.totalCents - average
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.category_detail_average), style = MaterialTheme.typography.labelMedium, color = muted)
                    Text(formatEuros(average), style = MaterialTheme.typography.titleMedium.tabular())
                    if (diff != 0L) {
                        Text(
                            if (diff > 0) {
                                stringResource(R.string.category_detail_above_average, formatEuros(diff))
                            } else {
                                stringResource(R.string.category_detail_below_average, formatEuros(-diff))
                            },
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            color = if (diff > 0) colors.expense else colors.income,
                        )
                    }
                }
            }
        }
    } else {
        Row(
            modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CategoryAvatar(icon = category.icon, color = color, size = 64.dp)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(formatMonthYear(state.month), style = MaterialTheme.typography.labelLarge, color = muted)
                AmountText(cents = state.totalCents, style = MaterialTheme.typography.displaySmall, signed = state.signedTotal)
            }
        }
    }
}

@Composable
private fun Figure(label: String, value: String) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium.tabular())
    }
}

/** «Ritmo do mês»: the cumulative spend against last month, the budget or average as reference, and the projection. */
@Composable
private fun Pace(state: CategoryDetailUiState, modifier: Modifier) {
    SectionCard(modifier) {
        Text(
            stringResource(R.string.category_detail_pace),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        PaceChart(
            current = state.daily,
            previous = state.previousDaily,
            day = state.day,
            reference = state.budget?.limitCents ?: state.averageCents,
            projection = state.projectionCents,
        )
        state.projectionCents?.let {
            Text(
                stringResource(R.string.category_detail_projection, wholeEuros(it)),
                style = MaterialTheme.typography.bodyLarge.tabular(),
                color = if (state.budget != null && it > state.budget.limitCents) WalTheme.colors.expense else Color.Unspecified,
            )
        }
    }
}

/** «Onde mais gastas»: the category's top merchants of the month. */
@Composable
private fun Merchants(merchants: List<MerchantTotal>, modifier: Modifier) {
    SectionCard(modifier) {
        Text(
            stringResource(R.string.category_detail_top_merchants),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        merchants.forEach { merchant ->
            key(merchant.key) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) {},
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(counterpartName(merchant.key), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            pluralStringResource(R.plurals.analysis_merchant_visits, merchant.visits, merchant.visits, inlineEuros(merchant.averageCents)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    AmountText(merchant.totalCents, MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}
