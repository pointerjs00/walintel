package pt.walintel.ui.transactions

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
    val categoryName = item.category?.name ?: stringResource(R.string.transactions_uncategorized)
    val description = stringResource(R.string.transactions_row_description, name, categoryName, amount, day)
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    // Shrinks before the indicator does.
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (tx.account == Account.MEAL_CARD) MealCardIndicator()
            }
            Text(
                categoryName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            amount,
            style = MaterialTheme.typography.titleMedium.tabular(),
            color = if (credit) WalTheme.colors.income else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

/** Marks a meal card movement: a small symbol, read as «Cartão refeição». */
@Composable
private fun MealCardIndicator() {
    val description = stringResource(Account.MEAL_CARD.label)
    Box(Modifier.semantics { contentDescription = description }) {
        Symbol(MEAL_CARD_SYMBOL, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 16.dp)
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
    val palette = WalTheme.colors.categories
    CategoryAvatar(
        icon = category?.icon,
        color = category?.let { palette[it.colorIndex.mod(palette.size)] },
    )
}
