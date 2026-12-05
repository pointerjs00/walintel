package pt.walintel.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pt.walintel.R
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatMonthName
import pt.walintel.core.format.formatRelativeDay
import pt.walintel.core.format.formatShortDay
import pt.walintel.core.summary.shareOf
import pt.walintel.core.tips.budgetPercent
import pt.walintel.data.TransactionFilter
import pt.walintel.data.db.CategoryEntity
import pt.walintel.ui.charts.PaceChart
import pt.walintel.ui.components.AmountText
import pt.walintel.ui.components.MEAL_CARD_SYMBOL
import pt.walintel.ui.components.ProgressRing
import pt.walintel.ui.components.ringStateText
import pt.walintel.ui.components.SectionCard
import pt.walintel.ui.components.SpotlightCard
import pt.walintel.ui.components.SpotlightFamily
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.theme.WalTheme
import pt.walintel.ui.theme.tabular
import pt.walintel.ui.tips.inlineEuros
import pt.walintel.ui.tips.TipSpotlight
import pt.walintel.ui.tips.rememberHiddenTips
import pt.walintel.analysis.toLinkFilter
import pt.walintel.ui.transactions.TransactionRow
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

// The blocks of Início, from the balances down: HomeScreen lays them out in this order.

/** The checking account's balance, large, and the meal card's beside it when there is one. */
@Composable
internal fun BalanceCard(state: HomeUiState, modifier: Modifier = Modifier) {
    val cents = state.balanceCents
    val date = state.balanceDate
    if (cents == null || date == null) return
    val card = state.cardBalanceCents?.let { value -> state.cardBalanceDate?.let { value to it } }
    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    // With the card too, each balance says its account.
                    stringResource(
                        if (card == null) R.string.home_balance else R.string.home_balance_checking,
                        formatShortDay(date, state.today),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AmountText(cents, MaterialTheme.typography.headlineMedium)
            }
            if (card != null) {
                Column(
                    Modifier.weight(1f).semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Symbol(MEAL_CARD_SYMBOL, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 16.dp)
                        Text(
                            stringResource(R.string.home_balance_meal_card, formatShortDay(card.second, state.today)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    AmountText(card.first, MaterialTheme.typography.headlineMedium)
                }
            }
        }
    }
}

/**
 * The month's card: «Gastaste» with the amount, how it compares with the previous month up to the
 * same day, the pace chart and what came in and was left.
 */
@Composable
internal fun MonthHero(page: MonthPage, month: YearMonth, modifier: Modifier = Modifier) {
    val colors = WalTheme.colors
    val summary = page.summary
    val pace = page.pace
    SectionCard(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.home_spent),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AmountText(summary.outCents, MaterialTheme.typography.displaySmall)
            }
            if (pace != null) {
                val previous = formatMonthName(month.minusMonths(1))
                val change = pace.changePercent
                // Without a comparable previous month (or with nothing spent in it) there is no percentage.
                val comparison = when {
                    change == null || pace.previousCents == null -> null
                    change < 0 -> stringResource(R.string.home_hero_less, -change, previous) to colors.income
                    change > 0 -> stringResource(R.string.home_hero_more, change, previous) to colors.expense
                    else -> stringResource(R.string.home_hero_same, previous) to MaterialTheme.colorScheme.onSurfaceVariant
                }
                Column(
                    Modifier.weight(1f).padding(top = 4.dp).semantics(mergeDescendants = true) {},
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (comparison != null) {
                        Text(
                            comparison.first,
                            style = MaterialTheme.typography.labelLarge,
                            color = comparison.second,
                            textAlign = TextAlign.End,
                        )
                    }
                    Text(
                        stringResource(R.string.home_hero_day, pace.day),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (pace != null) {
            PaceChart(
                current = page.dailyCumulative,
                previous = page.previousDailyCumulative,
                day = pace.day,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val saved = summary.savedCents
        Text(
            // No negative amount: spending more than came in says so in words.
            if (saved < 0) {
                stringResource(R.string.home_in_overspent, inlineEuros(summary.inCents))
            } else {
                stringResource(R.string.home_in_left, inlineEuros(summary.inCents), inlineEuros(saved))
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * «Para rever»: what is left to classify and the credits left to link, each a row that opens the
 * movements, and the import button. With nothing to review it shrinks to one line with the day
 * of the last statement.
 */
@Composable
internal fun ReviewCard(
    uncategorized: Int,
    toLink: Int,
    lastImportDate: LocalDate?,
    today: LocalDate,
    month: YearMonth,
    actions: PageActions,
    modifier: Modifier = Modifier,
) {
    val nothing = uncategorized == 0 && toLink == 0
    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = if (nothing) 8.dp else 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (nothing) {
                    Symbol("check_circle", tint = MaterialTheme.colorScheme.primary, size = 20.dp)
                    Text(
                        if (lastImportDate != null) {
                            stringResource(R.string.home_review_done, formatShortDay(lastImportDate, today))
                        } else {
                            stringResource(R.string.home_review_done_plain)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Text(
                        stringResource(R.string.home_review_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                }
                FilledTonalButton(onClick = actions.import) {
                    Text(stringResource(R.string.transactions_import_statement))
                }
            }
            if (uncategorized > 0) {
                ReviewRow(
                    text = pluralStringResource(R.plurals.home_uncategorized, uncategorized, uncategorized),
                    onClick = { actions.openTransactions(TransactionFilter(uncategorizedOnly = true)) },
                    icon = { Symbol("help", tint = WalTheme.colors.warning, size = 20.dp) },
                )
            }
            if (toLink > 0) {
                ReviewRow(
                    text = pluralStringResource(R.plurals.home_to_link, toLink, toLink),
                    onClick = { actions.openTransactions(toLinkFilter(month)) },
                    icon = { Symbol("link", tint = MaterialTheme.colorScheme.primary, size = 20.dp) },
                )
            }
        }
    }
}

@Composable
private fun ReviewRow(text: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        icon()
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Symbol("chevron_right", tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 20.dp)
    }
}

/** The width of a card when the highlights scroll sideways. */
private val HighlightWidth = 296.dp

/**
 * «Destaques»: a row of soft cards, the tip first and then who owes the user or is owed. Nothing
 * to show leaves no row. ✕ hides the tip at once and dismisses it for good.
 */
@Composable
internal fun Highlights(
    page: MonthPage,
    categories: Map<Long, CategoryEntity>,
    month: YearMonth,
    actions: PageActions,
    modifier: Modifier = Modifier,
) {
    var hidden by rememberHiddenTips(listOfNotNull(page.tip))
    val tip = page.tip?.takeIf { it.key !in hidden }
    if (tip == null && page.people.isEmpty()) return
    val cards = buildList<@Composable (Modifier) -> Unit> {
        if (tip != null) {
            add { cardModifier ->
                TipSpotlight(
                    tip = tip,
                    categories = categories,
                    openCategory = actions.openCategory,
                    openOther = actions.openAnalysis?.let { open -> { open(month) } },
                    onDismiss = {
                        hidden = hidden + tip.key
                        actions.dismissTip(tip.key)
                    },
                    modifier = cardModifier,
                )
            }
        }
        page.people.forEach { (name, balance) ->
            add { cardModifier ->
                val owes = balance > 0
                val amount = inlineEuros(abs(balance))
                SpotlightCard(
                    family = if (owes) SpotlightFamily.GREEN else SpotlightFamily.VIOLET,
                    eyebrow = stringResource(R.string.home_spotlight_settle),
                    title = stringResource(if (owes) R.string.home_person_owes else R.string.home_you_owe, name, amount),
                    detail = null,
                    onClick = { actions.openSettle(month) },
                    modifier = cardModifier,
                )
            }
        }
    }
    // Several cards scroll sideways across the whole width, past the page's padding.
    Column((if (cards.size > 1) modifier.bleed(16.dp) else modifier).animateContentSize()) {
        if (cards.size == 1) {
            cards.single()(Modifier)
        } else {
            Row(
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                cards.forEach { card -> card(Modifier.width(HighlightWidth).fillMaxHeight()) }
            }
        }
    }
}

/**
 * «Categorias»: the biggest expense categories as rings in a 2×2 grid, and «Ver todas (N)», which
 * opens the whole list of bars under it.
 */
@Composable
internal fun CategoriesBlock(
    page: MonthPage,
    categories: Map<Long, CategoryEntity>,
    month: YearMonth,
    actions: PageActions,
    modifier: Modifier = Modifier,
) {
    if (page.bars.isEmpty() && page.ring.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BlockHeader(
            title = stringResource(R.string.home_categories),
            action = stringResource(if (expanded) R.string.home_see_fewer else R.string.home_see_all, page.bars.size),
            onAction = { expanded = !expanded },
        )
        page.ring.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { ring ->
                    CategoryCell(
                        ring = ring,
                        category = categories[ring.categoryId],
                        limitCents = page.budgets.firstOrNull { it.categoryId == ring.categoryId }?.limitCents,
                        outCents = page.summary.outCents,
                        onClick = { actions.openCategory(ring.categoryId, month) },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
                expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()),
            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec()),
        ) {
            SectionCard {
                CategoryBars(
                    bars = page.bars,
                    categories = categories,
                    onOpen = { target ->
                        when (target) {
                            is BarTarget.Category -> actions.openCategory(target.id, month)
                            BarTarget.Uncategorized ->
                                actions.openTransactions(TransactionFilter(uncategorizedOnly = true, month = month))
                            BarTarget.Others -> actions.openTransactions(TransactionFilter(month = month))
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun BlockHeader(title: String, action: String, onAction: () -> Unit) {
    Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        TextButton(onClick = onAction) { Text(action) }
    }
}

/**
 * One cell of the grid: the ring (the share of the budget, or of the month's spending without
 * one), the name and the amount. It reads as one element and opens the category.
 */
@Composable
private fun CategoryCell(
    ring: CategoryRing,
    category: CategoryEntity?,
    limitCents: Long?,
    outCents: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasBudget = limitCents != null && limitCents > 0
    val percent = (if (hasBudget) budgetPercent(ring.spentCents, limitCents!!) else shareOf(ring.spentCents, outCents)) ?: 0
    val name = category?.name.orEmpty()
    val spent = formatEuros(ring.spentCents)
    val description = if (hasBudget) {
        stringResource(R.string.home_ring_description_budget, name, spent, formatEuros(limitCents!!), percent)
    } else {
        stringResource(R.string.home_bar_description, name, spent, percent)
    }
    // Colour alone does not say it: the level is read out too.
    val state = ringStateText(ring.spentCents, limitCents)?.let { stringResource(it) }
    Surface(
        modifier,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            Modifier
                .clickable(onClickLabel = stringResource(R.string.home_open_category), role = Role.Button, onClick = onClick)
                .clearAndSetSemantics {
                    contentDescription = description
                    if (state != null) stateDescription = state
                }
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ProgressRing(ring.fraction, ring.tone, size = 56.dp) {
                    Text(
                        "$percent%",
                        // Three digits (116%) would touch the stroke at the larger size.
                        style = (if (percent >= 100) MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 0.sp) else MaterialTheme.typography.labelMedium).tabular(),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Column(Modifier.weight(1f)) {
                    AmountText(ring.spentCents, MaterialTheme.typography.titleSmall)
                    Text(
                        if (hasBudget) {
                            stringResource(R.string.home_ring_of, formatEuros(limitCents!!))
                        } else {
                            stringResource(R.string.home_ring_share)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** «Recentes»: the month's last movements and «Ver todos», which opens the month's movements. */
@Composable
internal fun RecentBlock(
    page: MonthPage,
    month: YearMonth,
    today: LocalDate,
    actions: PageActions,
    modifier: Modifier = Modifier,
) {
    if (page.recent.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BlockHeader(
            title = stringResource(R.string.home_recent),
            action = stringResource(R.string.home_see_all_recent),
            onAction = { actions.openTransactions(TransactionFilter(month = month)) },
        )
        Surface(
            Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(Modifier.padding(vertical = 4.dp)) {
                page.recent.forEach { item ->
                    TransactionRow(
                        item,
                        day = formatRelativeDay(item.transaction.bookingDate, today),
                        onClick = { actions.openTransaction(item.transaction.id, month) },
                    )
                }
            }
        }
    }
}

/** Lets the content run [by] past the parent's horizontal padding on both sides. */
private fun Modifier.bleed(by: androidx.compose.ui.unit.Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx() * 2
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth + extra))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
}
