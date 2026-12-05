package pt.walintel.ui.transactions

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.core.format.formatEuros
import pt.walintel.core.statement.Account
import pt.walintel.data.db.CategoryEntity
import pt.walintel.data.db.TransactionWithCategory
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.components.MEAL_CARD_SYMBOL
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.components.label
import pt.walintel.ui.theme.WalTheme
import pt.walintel.ui.theme.tabular

/**
 * One movement: the category avatar (a grey `?` when uncategorized), the name and category, and
 * the amount (in the income colour when it is a credit). A new category cross-fades the avatar.
 * A meal card movement has a small indicator after its name, read as «Cartão refeição».
 *
 * For accessibility the row is one element, read as "name, category, amount, [day]"; tapping it
 * ([onClick]) opens the movement's detail, and a long press ([onLongClick], «Selecionar») starts
 * selecting. While [selecting], the row is a toggle: [selected] swaps the avatar for a check in the
 * brand colour and tints the row.
 */
@Composable
fun TransactionRow(
    item: TransactionWithCategory,
    day: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    selecting: Boolean = false,
    selected: Boolean = false,
) {
    val tx = item.transaction
    val name = remember(tx.kind, tx.merchant, tx.counterparty) { displayName(tx) }
    val credit = tx.amountCents > 0
    val amount = formatEuros(tx.amountCents, signed = credit)
    val uncategorized = item.category == null
    val categoryName = item.category?.name ?: stringResource(R.string.transactions_uncategorized)
    val baseDescription = stringResource(R.string.transactions_row_description, name, categoryName, amount, day)
    // The tag is plain text, which the row's description replaces for screen readers: say the account.
    val description = if (tx.account == Account.MEAL_CARD) {
        baseDescription + ", " + stringResource(Account.MEAL_CARD.label)
    } else {
        baseDescription
    }
    val openLabel = stringResource(R.string.transactions_open_detail)
    val selectLabel = stringResource(R.string.selection_select)
    val motion = MaterialTheme.motionScheme
    val tint by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent,
        animationSpec = motion.defaultEffectsSpec(),
        label = "rowTint",
    )
    Row(
        modifier
            .fillMaxWidth()
            .drawBehind { drawRect(tint) }
            .combinedClickable(
                onClickLabel = if (selecting) null else openLabel,
                role = if (selecting) Role.Checkbox else null,
                onLongClickLabel = if (selecting || onLongClick == null) null else selectLabel,
                onLongClick = if (selecting) null else onLongClick,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = description
                if (selecting) toggleableState = ToggleableState(selected)
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Crossfade(
            targetState = if (selected) null else AvatarOf(item.category),
            animationSpec = motion.defaultEffectsSpec(),
            label = "rowAvatar",
        ) { avatar -> if (avatar == null) Check() else Avatar(avatar.category) }
        Column(Modifier.weight(1f)) {
            Text(
                name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    categoryName,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (uncategorized) WalTheme.colors.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    // Shrinks before the tag does.
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (tx.account == Account.MEAL_CARD) MealCardTag()
            }
        }
        Text(
            amount,
            style = MaterialTheme.typography.titleMedium.tabular(),
            color = if (credit) WalTheme.colors.income else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

/** Marks a meal card movement: a small tag with the account's name, «Cartão refeição». */
@Composable
private fun MealCardTag() {
    Row(
        Modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(horizontal = 6.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Symbol(MEAL_CARD_SYMBOL, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 12.dp)
        Text(
            stringResource(Account.MEAL_CARD.label),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** What the avatar shows when not selected (a wrapper, so "uncategorized" is not "selected"). */
private data class AvatarOf(val category: CategoryEntity?)

/** A selected row's avatar: a check in a circle of the brand colour. */
@Composable
private fun Check() {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(WalTheme.colors.brand),
        contentAlignment = Alignment.Center,
    ) {
        Symbol("check", tint = MaterialTheme.colorScheme.onPrimary, size = 24.dp)
    }
}

@Composable
private fun Avatar(category: CategoryEntity?) {
    if (category == null) {
        UncategorizedAvatar()
        return
    }
    val palette = WalTheme.colors.categories
    CategoryAvatar(
        icon = category.icon,
        color = palette[category.colorIndex.mod(palette.size)],
    )
}

/** The avatar of a movement still to classify: a dashed outline with a «?», in the warning colour. */
@Composable
private fun UncategorizedAvatar() {
    val warning = WalTheme.colors.warning
    val stroke = 1.5.dp
    Box(
        Modifier
            .size(40.dp)
            .drawBehind {
                drawCircle(
                    color = warning,
                    radius = (size.minDimension - stroke.toPx()) / 2,
                    style = Stroke(
                        width = stroke.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
                    ),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Text("?", style = MaterialTheme.typography.titleMedium, color = warning)
    }
}

/**
 * Wraps one row of a day so the day's rows read as one card (`surfaceContainer`, 22 dp corners on
 * the outer edges): [position] of [count], with a thin divider between rows. For the items of a
 * lazy list, which has no single container for a whole day.
 */
@Composable
fun DayCardRow(position: Int, count: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val corner = 22.dp
    val first = position == 0
    val last = position == count - 1
    val shape = RoundedCornerShape(
        topStart = if (first) corner else 0.dp,
        topEnd = if (first) corner else 0.dp,
        bottomStart = if (last) corner else 0.dp,
        bottomEnd = if (last) corner else 0.dp,
    )
    Column(
        modifier
            .padding(horizontal = 16.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        if (!first) {
            HorizontalDivider(
                Modifier.padding(start = 70.dp, end = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )
        }
        content()
    }
}
