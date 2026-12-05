package pt.walintel.ui.transactions

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.core.analysis.MonthTotal
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatMonthYear
import pt.walintel.core.format.formatShortDay
import pt.walintel.core.format.formatShortMonth
import pt.walintel.data.db.RuleEntity
import pt.walintel.data.db.TransactionEntity
import pt.walintel.ui.components.MiniBars
import pt.walintel.ui.components.SectionCard
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.components.personShareText
import pt.walintel.ui.rules.label
import java.time.LocalDate
import kotlin.math.abs

/**
 * Shows [content] for [value], growing in and out as it comes and goes; while it shrinks away it
 * keeps showing the last value.
 */
@Composable
internal fun <T : Any> Appearing(value: T?, content: @Composable (T) -> Unit) {
    val motion = MaterialTheme.motionScheme
    val last = remember { mutableStateOf(value) }
    val shown = value ?: last.value
    SideEffect { last.value = shown }
    AnimatedVisibility(
        visible = value != null,
        enter = fadeIn(motion.defaultEffectsSpec()) + expandVertically(motion.defaultSpatialSpec()),
        exit = fadeOut(motion.fastEffectsSpec()) + shrinkVertically(motion.defaultSpatialSpec()),
    ) {
        shown?.let { content(it) }
    }
}

/** A block's title, a heading for screen readers. */
@Composable
private fun BlockTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
}

/** «De onde vem isto?»: «É reembolso de…» ([onRefund]) or «É rendimento» ([onIncome]). */
@Composable
internal fun RefundQuestion(onRefund: () -> Unit, onIncome: () -> Unit) {
    SectionCard(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.refund_question),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 4.dp).semantics { heading() },
            )
            // One under the other, so both labels fit with large text.
            Answer("group", stringResource(R.string.refund_is_refund), onRefund)
            Answer("savings", stringResource(R.string.refund_is_income), onIncome)
        }
    }
}

@Composable
private fun Answer(icon: String, text: String, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Symbol(icon, size = 20.dp)
        Text(text, modifier = Modifier.padding(start = 8.dp))
    }
}

/** «Regra: «texto» → Categoria», with «Editar» ([onEdit]) to open it in the Regras. */
@Composable
internal fun RuleBlock(rule: RuleEntity, categoryName: String, onEdit: () -> Unit) {
    val kind = rule.kind?.let { stringResource(it.label) }
    val text = when {
        kind == null -> rule.text
        rule.text.isEmpty() -> kind
        else -> stringResource(R.string.detail_rule_text_kind, rule.text, kind)
    }
    SectionCard(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Symbol("auto_awesome", tint = MaterialTheme.colorScheme.primary)
            Text(
                stringResource(R.string.detail_rule, text, categoryName),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            val label = stringResource(R.string.detail_rule_edit_label)
            TextButton(onClick = onEdit, modifier = Modifier.semantics { contentDescription = label }) {
                Text(stringResource(R.string.detail_rule_edit))
            }
        }
    }
}

/** «Nesta loja»: the spending of each month of [history] in bars, and this month's [visits] and [totalCents]. */
@Composable
internal fun MerchantBlock(history: List<MonthTotal>, visits: Int, totalCents: Long) {
    val items = history.map { stringResource(R.string.chart_months_single_bar, formatMonthYear(it.month), formatEuros(it.cents)) }
    SectionCard(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        BlockTitle(stringResource(R.string.detail_merchant))
        MiniBars(
            values = history.map { it.cents },
            labels = history.map { formatShortMonth(it.month) },
            highlightLast = true,
            description = stringResource(R.string.detail_merchant_chart, items.joinToString(", ")),
        )
        Text(
            stringResource(R.string.detail_merchant_month, visits, formatEuros(totalCents)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * The split of a purchase that is partly someone's: whose, the bar «a tua parte / Pessoa», what
 * was paid and what is left to receive, with «Mudar parte» ([onChangeShare]) and «Já não é de
 * ninguém» ([onClear]).
 */
@Composable
internal fun PurchaseSplit(
    info: PersonInfo.Purchase,
    tx: TransactionEntity,
    today: LocalDate,
    onChangeShare: () -> Unit,
    onClear: () -> Unit,
) {
    val name = info.person.name
    val own = info.amountCents - info.shareCents
    SectionCard(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            PersonAvatar(name)
            Text(
                stringResource(R.string.person_of, name),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
        }
        SplitBar(own, info.shareCents, description = personShareText(name, info.shareCents))
        Legend(stringResource(R.string.detail_your_part), own, name, info.shareCents)
        Column {
            TimelineStep(
                title = stringResource(R.string.detail_paid),
                detail = formatShortDay(tx.bookingDate, today),
                cents = info.amountCents,
                first = true,
                last = false,
            )
            TimelineStep(
                title = stringResource(R.string.detail_person_part, name),
                detail = null,
                cents = info.shareCents,
                first = false,
                last = true,
                open = true,
            )
        }
        Row(Modifier.align(Alignment.End)) {
            TextButton(onClick = onChangeShare) { Text(stringResource(R.string.person_change_share)) }
            TextButton(onClick = onClear) { Text(stringResource(R.string.person_clear)) }
        }
    }
}

/** A payment from someone: whose, and «Já não é de ninguém» ([onClear]). */
@Composable
internal fun PaymentOf(info: PersonInfo.Payment, onClear: () -> Unit) {
    SectionCard(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            PersonAvatar(info.person.name)
            Text(
                stringResource(R.string.person_of, info.person.name),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
        }
        TextButton(onClick = onClear, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.person_clear)) }
    }
}

/**
 * An expense with credits linked: the bar «a tua parte / recebido», then what was paid and each
 * credit received, each with «Desligar» ([onUnlink] with its id).
 */
@Composable
internal fun RefundSplit(info: RefundInfo.Split, tx: TransactionEntity, today: LocalDate, onUnlink: (Long) -> Unit) {
    val own = info.shareCents.coerceAtLeast(0)
    val summary = stringResource(
        if (info.shareCents < 0) R.string.refund_surplus else R.string.refund_split,
        formatEuros(info.paidCents),
        formatEuros(info.receivedCents),
        formatEuros(abs(info.shareCents)),
    )
    SectionCard(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        BlockTitle(stringResource(R.string.detail_split))
        SplitBar(own, info.receivedCents, description = summary)
        Legend(stringResource(R.string.detail_your_part), own, stringResource(R.string.detail_received), info.receivedCents)
        Column {
            TimelineStep(
                title = stringResource(R.string.detail_paid),
                detail = formatShortDay(tx.bookingDate, today),
                cents = info.paidCents,
                first = true,
                last = info.credits.isEmpty(),
            )
            info.credits.forEachIndexed { i, credit ->
                TimelineStep(
                    title = displayName(credit),
                    detail = formatShortDay(credit.bookingDate, today),
                    cents = credit.amountCents,
                    signed = true,
                    first = false,
                    last = i == info.credits.lastIndex,
                ) {
                    TextButton(onClick = { onUnlink(credit.id) }) { Text(stringResource(R.string.refund_unlink)) }
                }
            }
        }
        // More came back than was paid: the bar cannot say by how much.
        if (info.shareCents < 0) {
            Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A credit linked to the expense it refunds: which, and «Desligar» ([onUnlink]). */
@Composable
internal fun RefundOfBlock(info: RefundInfo.RefundOf, today: LocalDate, onUnlink: () -> Unit) {
    val expense = info.expense
    val name = remember(expense) { displayName(expense) }
    // Non-breaking, so the day stays in one piece at the end of a line.
    val day = formatShortDay(expense.bookingDate, today).replace(' ', ' ')
    SectionCard(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Symbol("link", tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.refund_of, name, day), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        }
        TextButton(onClick = onUnlink, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.refund_unlink)) }
    }
}

/** One horizontal bar: [ownCents] in the primary colour, then [otherCents]. Reads [description]. */
@Composable
private fun SplitBar(ownCents: Long, otherCents: Long, description: String) {
    val own = MaterialTheme.colorScheme.primary
    val other = MaterialTheme.colorScheme.tertiary
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(12.dp)
            .clearAndSetSemantics { contentDescription = description },
    ) {
        val radius = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = radius)
        val total = (ownCents + otherCents).coerceAtLeast(1)
        val gap = 3.dp.toPx()
        val ownWidth = size.width * ownCents / total
        if (ownCents > 0) drawRoundRect(own, size = Size(ownWidth, size.height), cornerRadius = radius)
        if (otherCents > 0) {
            val start = if (ownCents > 0) ownWidth + gap else 0f
            drawRoundRect(other, topLeft = Offset(start, 0f), size = Size(size.width - start, size.height), cornerRadius = radius)
        }
    }
}

/** What the bar's two colours are: [ownLabel] [ownCents] on the left, [otherLabel] [otherCents] on the right. */
@Composable
private fun Legend(ownLabel: String, ownCents: Long, otherLabel: String, otherCents: Long) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LegendItem(ownLabel, ownCents, MaterialTheme.colorScheme.primary, Modifier.weight(1f), Alignment.Start)
        LegendItem(otherLabel, otherCents, MaterialTheme.colorScheme.tertiary, Modifier.weight(1f), Alignment.End)
    }
}

@Composable
private fun LegendItem(label: String, cents: Long, color: Color, modifier: Modifier, alignment: Alignment.Horizontal) {
    Column(modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = alignment) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(8.dp).background(color, CircleShape))
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(formatEuros(cents), style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * One step of a money timeline: a dot joined to the steps before ([first] false) and after
 * ([last] false), [title] and [detail], and [cents]. An [open] step (still to happen) has a ring
 * instead of a dot. [actions] go under it.
 */
@Composable
private fun TimelineStep(
    title: String,
    detail: String?,
    cents: Long,
    first: Boolean,
    last: Boolean,
    signed: Boolean = false,
    open: Boolean = false,
    actions: (@Composable () -> Unit)? = null,
) {
    val line = MaterialTheme.colorScheme.outline
    val dot = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Canvas(Modifier.width(24.dp).fillMaxHeight()) {
            val x = size.width / 2
            val y = 14.dp.toPx()
            val stroke = 2.dp.toPx()
            if (!first) drawLine(line, Offset(x, 0f), Offset(x, y), stroke)
            if (!last) drawLine(line, Offset(x, y), Offset(x, size.height), stroke)
            val r = 5.dp.toPx()
            if (open) {
                drawCircle(dot, r, Offset(x, y), style = Stroke(stroke))
            } else {
                drawCircle(dot, r, Offset(x, y))
            }
        }
        Column(Modifier.weight(1f).padding(start = 8.dp, bottom = if (last) 0.dp else 12.dp)) {
            Row(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.bodyLarge)
                    if (detail != null) {
                        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(formatEuros(cents, signed), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
            }
            actions?.let { Box(Modifier.align(Alignment.End)) { it() } }
        }
    }
}

/** One of the sheet's actions: a whole-width row, at least 48 dp tall, with [icon] and [text]. */
@Composable
internal fun ActionRow(icon: String, text: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Symbol(icon, tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Symbol("chevron_right", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
