package pt.walintel.ui.analysis

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.analysis.RefundsSummary
import pt.walintel.core.analysis.BettingBalance
import pt.walintel.core.analysis.MerchantTotal
import pt.walintel.core.analysis.MonthFlow
import pt.walintel.core.analysis.Recurring
import pt.walintel.core.analysis.RecurringState
import pt.walintel.core.analysis.SmallSpends
import pt.walintel.core.analysis.WeekdayPattern
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatMonthName
import pt.walintel.core.format.formatShortDay
import pt.walintel.core.statement.Account
import pt.walintel.core.summary.MonthSummary
import pt.walintel.core.tips.Tip
import pt.walintel.data.TransactionFilter
import pt.walintel.data.db.CategoryEntity
import pt.walintel.ui.charts.BalanceChart
import pt.walintel.ui.charts.CalendarHeat
import pt.walintel.ui.charts.MonthsChart
import pt.walintel.ui.charts.WeekdayChart
import pt.walintel.ui.components.AmountText
import pt.walintel.ui.components.SectionCard
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.components.label
import pt.walintel.ui.theme.WalTheme
import pt.walintel.ui.theme.tabular
import pt.walintel.ui.tips.TipCard
import pt.walintel.ui.tips.categoryTarget
import pt.walintel.ui.tips.counterpartName
import pt.walintel.ui.tips.inlineEuros
import pt.walintel.ui.tips.rememberHiddenTips
import pt.walintel.ui.tips.tipIcon
import pt.walintel.ui.tips.tipText
import java.time.LocalDate
import java.time.YearMonth

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
}

/** A small heading inside a section, read out before the chart under it. */
@Composable
private fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A button whose text is short («Confirmar»), read out with the fixed cost's name. */
private fun Modifier.describedAs(description: String): Modifier = semantics { contentDescription = description }

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

/** How many tips show before «Ver todas». */
private const val TIPS_SHOWN = 3

/**
 * «Dicas»: the month's tips, the first [TIPS_SHOWN] and the rest behind «Ver todas (N)». ✕ hides
 * one at once (it shrinks away, and the next comes up) and dismisses it for good. «Ver» opens the
 * category of the tips about one; the others are about this screen already. The section's title
 * says they are tips, so the cards leave out their own «Dica» label. With [expanded] (the page
 * of tips) all show, under no title of their own.
 */
@Composable
internal fun TipsSection(
    tips: List<Tip>,
    categories: Map<Long, CategoryEntity>,
    actions: SectionActions,
    modifier: Modifier,
    expanded: Boolean = false,
) {
    var hidden by rememberHiddenTips(tips)
    var showAll by rememberSaveable { mutableStateOf(expanded) }
    val remaining = tips.filter { it.key !in hidden }
    if (remaining.isEmpty()) return
    val shown = (if (showAll) remaining else remaining.take(TIPS_SHOWN)).map { it.key }.toSet()
    val motion = MaterialTheme.motionScheme
    SectionCard(modifier) {
        // On its own page ([expanded]) the page title says it already.
        if (!expanded) SectionTitle(stringResource(R.string.analysis_tips))
        Column {
            for (tip in tips) {
                key(tip.key) {
                    AnimatedVisibility(
                        visible = tip.key in shown,
                        enter = fadeIn(motion.defaultEffectsSpec()) + expandVertically(motion.defaultSpatialSpec()),
                        exit = fadeOut(motion.fastEffectsSpec()) + shrinkVertically(motion.defaultSpatialSpec()),
                    ) {
                        val target = tip.categoryTarget()
                        TipCard(
                            text = tipText(tip, categories),
                            icon = tipIcon(tip),
                            onView = target?.let { (id, month) -> { actions.openCategory(id, month) } },
                            onDismiss = {
                                hidden = hidden + tip.key
                                actions.dismissTip(tip.key)
                            },
                            showLabel = false,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                }
            }
            if (!showAll && remaining.size > TIPS_SHOWN) {
                TextButton(onClick = { showAll = true }) {
                    Text(pluralStringResource(R.plurals.analysis_tips_show_all, remaining.size, remaining.size))
                }
            }
        }
    }
}

/** «Resumo do mês»: what came in, what went out and what was left. */
@Composable
internal fun SummaryCard(summary: MonthSummary, modifier: Modifier) {
    SectionCard(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for ((label, cents) in listOf(
                R.string.home_in to summary.inCents,
                R.string.home_out to summary.outCents,
                R.string.recap_saved to summary.savedCents,
            )) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (label == R.string.recap_saved && cents < 0) {
                        // As on Início: no negative amount, spending more than came in says so in words.
                        Text(stringResource(R.string.analysis_summary_overspent), style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Muted(stringResource(label))
                        Text(
                            inlineEuros(cents),
                            style = MaterialTheme.typography.titleMedium.tabular(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** «Últimos 6 meses»: Saiu as bars, Entrou as a line; a month opens it here. */
@Composable
internal fun MonthsSection(history: List<MonthFlow>, month: YearMonth, onSelect: (YearMonth) -> Unit, modifier: Modifier) {
    SectionCard(modifier) {
        SectionTitle(stringResource(R.string.analysis_months))
        MonthsChart(history = history, selected = month, onSelect = onSelect, modifier = Modifier.fillMaxWidth())
    }
}

/**
 * «Onde mais gastas»: the 5 merchants of [month]; one opens that month's movements searched by its
 * name.
 */
@Composable
internal fun MerchantsSection(merchants: List<MerchantTotal>, month: YearMonth, actions: SectionActions, modifier: Modifier) {
    val open = stringResource(R.string.analysis_merchant_open)
    SectionCard(modifier) {
        SectionTitle(stringResource(R.string.analysis_merchants))
        Column {
            merchants.forEachIndexed { i, merchant ->
                key(merchant.key) {
                    val name = counterpartName(merchant.key)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .clickable(onClickLabel = open, role = Role.Button) {
                                actions.openTransactions(TransactionFilter(text = name, month = month), null)
                            }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Rank(i + 1)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                pluralStringResource(
                                    R.plurals.analysis_merchant_visits,
                                    merchant.visits,
                                    merchant.visits,
                                    inlineEuros(merchant.averageCents),
                                ),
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
}

/** The merchant's place, in a small round badge (decorative: the order is the list's). */
@Composable
private fun Rank(place: Int) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.clearAndSetSemantics {},
    ) {
        Text(
            place.toString(),
            style = MaterialTheme.typography.labelLarge.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

/** «Pequenos gastos»: how many small purchases, their total, and the year at this pace. */
@Composable
internal fun SmallSpendsSection(small: SmallSpends, limitCents: Long, modifier: Modifier) {
    SectionCard(modifier) {
        SectionTitle(stringResource(R.string.analysis_small))
        Muted(stringResource(R.string.analysis_small_limit, inlineEuros(limitCents)))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                pluralStringResource(R.plurals.analysis_small_count, small.count, small.count),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            AmountText(small.totalCents, MaterialTheme.typography.titleMedium, color = WalTheme.colors.expense)
        }
        val projection = small.annualProjectionCents
        // Without earlier months there is no pace to project.
        if (projection != null) Muted(stringResource(R.string.analysis_small_projection, inlineEuros(projection)))
    }
}

/**
 * «Pagamentos fixos»: the confirmed ones with their total, the candidates to confirm or ignore,
 * and the ignored ones behind «Ver ignorados», where they can be reactivated.
 */
@Composable
internal fun RecurringSection(
    recurring: List<Pair<Recurring, RecurringState>>,
    onState: (String, RecurringState) -> Unit,
    modifier: Modifier,
) {
    val confirmed = recurring.filter { it.second == RecurringState.CONFIRMED }.map { it.first }
    val candidates = recurring.filter { it.second == RecurringState.CANDIDATE }.map { it.first }
    val ignored = recurring.filter { it.second == RecurringState.IGNORED }.map { it.first }
    var showIgnored by rememberSaveable { mutableStateOf(false) }
    val motion = MaterialTheme.motionScheme
    SectionCard(modifier) {
        SectionTitle(stringResource(R.string.analysis_recurring))
        if (confirmed.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.analysis_recurring_confirmed), style = MaterialTheme.typography.labelLarge)
                Muted(
                    stringResource(
                        R.string.analysis_recurring_total,
                        inlineEuros(confirmed.sumOf { it.monthlyCents }),
                        inlineEuros(confirmed.sumOf { it.annualCents }),
                    ),
                )
            }
            confirmed.forEach { key(it.key) { RecurringRow(it) } }
        }
        if (confirmed.isNotEmpty() && candidates.isNotEmpty()) HorizontalDivider()
        if (candidates.isNotEmpty()) {
            Text(stringResource(R.string.analysis_recurring_candidates), style = MaterialTheme.typography.labelLarge)
            candidates.forEach { item ->
                key(item.key) {
                    val name = counterpartName(item.key)
                    RecurringRow(item) {
                        TextButton(
                            onClick = { onState(item.key, RecurringState.IGNORED) },
                            modifier = Modifier.describedAs(stringResource(R.string.analysis_recurring_ignore_description, name)),
                        ) {
                            Text(stringResource(R.string.analysis_recurring_ignore))
                        }
                        FilledTonalButton(
                            onClick = { onState(item.key, RecurringState.CONFIRMED) },
                            modifier = Modifier.describedAs(stringResource(R.string.analysis_recurring_confirm_description, name)),
                        ) {
                            Text(stringResource(R.string.analysis_recurring_confirm))
                        }
                    }
                }
            }
        }
        if (ignored.isNotEmpty()) {
            TextButton(onClick = { showIgnored = !showIgnored }) {
                Text(
                    stringResource(
                        if (showIgnored) R.string.analysis_recurring_hide_ignored else R.string.analysis_recurring_show_ignored,
                    ),
                )
                Symbol(if (showIgnored) "expand_less" else "expand_more", size = 18.dp, modifier = Modifier.padding(start = 4.dp))
            }
            AnimatedVisibility(
                visible = showIgnored,
                enter = fadeIn(motion.defaultEffectsSpec()) + expandVertically(motion.defaultSpatialSpec()),
                exit = fadeOut(motion.fastEffectsSpec()) + shrinkVertically(motion.defaultSpatialSpec()),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ignored.forEach { item ->
                        key(item.key) {
                            RecurringRow(item, muted = true) {
                                TextButton(
                                    onClick = { onState(item.key, RecurringState.CANDIDATE) },
                                    modifier = Modifier.describedAs(
                                        stringResource(R.string.analysis_recurring_reactivate_description, counterpartName(item.key)),
                                    ),
                                ) {
                                    Text(stringResource(R.string.analysis_recurring_reactivate))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * One fixed cost: its name, a badge when it went up, what it costs a month, and [actions] below.
 */
@Composable
private fun RecurringRow(
    item: Recurring,
    muted: Boolean = false,
    actions: (@Composable () -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // The name takes what the amount leaves, and the badge follows it.
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    counterpartName(item.key),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                item.risePercent?.let { RiseBadge(it) }
            }
            Text(
                stringResource(R.string.analysis_recurring_monthly, inlineEuros(item.monthlyCents)),
                style = MaterialTheme.typography.labelLarge.tabular(),
                color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
            )
        }
        if (actions != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) { actions() }
        }
    }
}

/** «+18%» on a fixed cost whose last amount went up; read out as «Subiu 18%». */
@Composable
private fun RiseBadge(percent: Int) {
    val description = stringResource(R.string.analysis_recurring_rise_description, percent)
    val warning = WalTheme.colors.warning
    Surface(
        shape = MaterialTheme.shapes.small,
        color = warning.copy(alpha = 0.16f),
        contentColor = warning,
        modifier = Modifier.clearAndSetSemantics { contentDescription = description },
    ) {
        Text(
            stringResource(R.string.analysis_recurring_rise, percent),
            style = MaterialTheme.typography.labelMedium.tabular(),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/** «Reembolsos e devoluções»: the linked refunds' total and the credits still to link. */
@Composable
internal fun RefundsSection(refunds: RefundsSummary, onToLink: () -> Unit, modifier: Modifier) {
    SectionCard(modifier) {
        SectionTitle(stringResource(R.string.analysis_refunds))
        if (refunds.receivedCents > 0) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.analysis_refunds_linked), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                AmountText(refunds.receivedCents, MaterialTheme.typography.titleMedium, signed = true, color = WalTheme.colors.income)
            }
        }
        if (refunds.toLinkCount > 0) {
            AssistChip(
                onClick = onToLink,
                label = { Text(pluralStringResource(R.plurals.analysis_refunds_to_link, refunds.toLinkCount, refunds.toLinkCount)) },
                leadingIcon = { Symbol("link", tint = WalTheme.colors.warning, size = AssistChipDefaults.IconSize) },
                trailingIcon = { Symbol("chevron_right", size = AssistChipDefaults.IconSize) },
            )
        }
    }
}

private const val WEEKDAY_WINDOW_DAYS = 90L

/** «Por dia da semana»: the weekday averages (with enough history) and the month's calendar. */
@Composable
internal fun WeekdaySection(
    weekday: WeekdayPattern?,
    month: YearMonth,
    lastDay: LocalDate,
    spend: Map<LocalDate, Long>,
    onDay: (LocalDate) -> Unit,
    modifier: Modifier,
) {
    SectionCard(modifier) {
        SectionTitle(stringResource(R.string.analysis_weekday))
        if (weekday != null) {
            // A history shorter than the 91 days says where the averages start.
            Caption(
                if (weekday.from > lastDay.minusDays(WEEKDAY_WINDOW_DAYS)) {
                    stringResource(R.string.analysis_weekday_average_since, formatShortDay(weekday.from, lastDay))
                } else {
                    stringResource(R.string.analysis_weekday_average)
                },
            )
            WeekdayChart(weekday.averages, weekday.peak, Modifier.fillMaxWidth())
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
        }
        Caption(stringResource(R.string.analysis_weekday_calendar, formatMonthName(month)))
        CalendarHeat(month = month, spend = spend, onDay = onDay, modifier = Modifier.fillMaxWidth())
    }
}

/**
 * «Saldo ao longo do tempo»: one account's end-of-day balance over the 6 months. With both
 * [accounts] a segmented choice switches between them, the checking account first; never a sum.
 * While the card's balance is not valid ([cardValid] false), its line gives way to a note.
 */
@Composable
internal fun BalanceSection(
    balances: Map<Account, List<Pair<LocalDate, Long>>>,
    accounts: List<Account>,
    cardValid: Boolean,
    modifier: Modifier,
) {
    var chosen by rememberSaveable { mutableStateOf(accounts.first()) }
    // The choice may be of an account this month no longer shows.
    val shown = chosen.takeIf { it in accounts } ?: accounts.first()
    val motion = MaterialTheme.motionScheme
    SectionCard(modifier) {
        SectionTitle(stringResource(R.string.analysis_balance))
        if (accounts.size > 1) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                accounts.forEachIndexed { index, account ->
                    SegmentedButton(
                        selected = account == shown,
                        onClick = { chosen = account },
                        shape = SegmentedButtonDefaults.itemShape(index, accounts.size),
                        icon = {
                            SegmentedButtonDefaults.Icon(
                                active = account == shown,
                                activeContent = { Symbol("check", size = SegmentedButtonDefaults.IconSize) },
                            )
                        },
                        label = { Text(stringResource(account.label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }
        AnimatedContent(
            targetState = shown,
            transitionSpec = {
                (fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()))
                    .using(SizeTransform(clip = false) { _, _ -> motion.defaultSpatialSpec() })
            },
            label = "balanceAccount",
        ) { account ->
            if (account == Account.MEAL_CARD && !cardValid) {
                Muted(stringResource(R.string.analysis_balance_card_incomplete), Modifier.fillMaxWidth().padding(vertical = 8.dp))
            } else {
                BalanceChart(balances[account].orEmpty(), Modifier.fillMaxWidth())
            }
        }
    }
}

/** «Apostas»: deposited, withdrawn and the net, this month and since always. */
@Composable
internal fun BettingSection(month: BettingBalance?, allTime: BettingBalance, modifier: Modifier) {
    val thisMonth = month ?: BettingBalance(0, 0)
    val colors = WalTheme.colors
    SectionCard(modifier) {
        SectionTitle(stringResource(R.string.analysis_betting))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BettingRow("", stringResource(R.string.analysis_betting_month), stringResource(R.string.analysis_betting_all_time))
            BettingAmounts(stringResource(R.string.analysis_betting_deposited), -thisMonth.depositedCents, -allTime.depositedCents, signed = true)
            BettingAmounts(stringResource(R.string.analysis_betting_withdrawn), thisMonth.withdrawnCents, allTime.withdrawnCents, signed = true)
            HorizontalDivider()
            BettingAmounts(
                stringResource(R.string.analysis_betting_net),
                thisMonth.netCents,
                allTime.netCents,
                signed = true,
                color = { if (it < 0) colors.expense else if (it > 0) colors.income else Color.Unspecified },
            )
        }
    }
}

@Composable
private fun BettingRow(label: String, month: String, allTime: String) {
    Row(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
        Text(label, Modifier.weight(1.2f))
        listOf(month, allTime).forEach {
            Text(
                it,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun BettingAmounts(
    label: String,
    monthCents: Long,
    allTimeCents: Long,
    signed: Boolean,
    color: (Long) -> Color = { Color.Unspecified },
) {
    val description = stringResource(
        R.string.analysis_betting_description,
        label,
        formatEuros(monthCents, signed),
        formatEuros(allTimeCents, signed),
    )
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1.2f))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
            AmountText(monthCents, MaterialTheme.typography.labelLarge, signed = signed, color = color(monthCents))
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
            AmountText(allTimeCents, MaterialTheme.typography.labelLarge, signed = signed, color = color(allTimeCents))
        }
    }
}

/** «Ver o resumo de outubro»: for a month before the latest one, a link to that month's recap. */
@Composable
internal fun RecapLink(month: YearMonth, onClick: () -> Unit, modifier: Modifier) {
    TextButton(onClick = onClick, modifier = modifier) {
        Symbol("summarize", tint = MaterialTheme.colorScheme.primary, size = 20.dp, modifier = Modifier.padding(end = 8.dp))
        Text(stringResource(R.string.analysis_recap_link, formatMonthName(month)))
    }
}
