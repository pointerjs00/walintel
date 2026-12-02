package pt.walintel.ui.categories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.components.EuroSheet

/**
 * Sets the monthly budget of a category in an [EuroSheet]. With a [currentCents] budget the field
 * starts with it and «Remover orçamento» shows. The sheet slides away before [onSave] or
 * [onRemove] runs, then calls [onDismiss].
 */
@Composable
fun BudgetSheet(
    categoryName: String,
    icon: String?,
    color: Color?,
    currentCents: Long?,
    onSave: (limitCents: Long) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    EuroSheet(
        label = stringResource(R.string.budget_amount),
        currentCents = currentCents,
        onSave = onSave,
        onDismiss = onDismiss,
        removeLabel = if (currentCents != null) stringResource(R.string.budget_remove) else null,
        onRemove = onRemove,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CategoryAvatar(icon = icon, color = color, size = 48.dp)
            Column {
                Text(stringResource(R.string.budget_title), style = MaterialTheme.typography.titleLarge)
                Text(
                    categoryName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
