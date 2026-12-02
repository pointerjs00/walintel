package pt.walintel.ui.transactions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.core.analysis.REFUND_WINDOW_DAYS
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatRelativeDay
import pt.walintel.data.db.TransactionWithCategory
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.components.connectedRowShape
import pt.walintel.ui.theme.WalTheme
import pt.walintel.ui.theme.tabular
import java.time.LocalDate

/**
 * Chooses the expense a received transfer refunds, among [candidates] (closest in time first).
 * The sheet slides away before [onPick] runs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefundSheet(
    candidates: List<TransactionWithCategory>,
    today: LocalDate,
    onPick: (expenseId: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // Once only: a second tap while the sheet slides away does nothing.
    val hiding = remember { booleanArrayOf(false) }
    val pick: (Long) -> Unit = { id ->
        if (!hiding[0]) {
            hiding[0] = true
            scope.launch { sheetState.hide() }.invokeOnCompletion { onPick(id) }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Text(
            stringResource(R.string.refund_is_refund),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
        )
        Text(
            if (candidates.isEmpty()) {
                stringResource(R.string.refund_no_candidates, REFUND_WINDOW_DAYS)
            } else {
                stringResource(R.string.refund_choose_expense)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
        )
        LazyColumn(
            modifier = Modifier.navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(candidates, key = { _, item -> item.transaction.id }) { index, item ->
                Surface(
                    shape = connectedRowShape(index, candidates.size),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Candidate(item, today, onClick = { pick(item.transaction.id) })
                }
            }
        }
    }
}

@Composable
private fun Candidate(item: TransactionWithCategory, today: LocalDate, onClick: () -> Unit) {
    val tx = item.transaction
    val palette = WalTheme.colors.categories
    val name = remember(tx.kind, tx.merchant, tx.counterparty) { displayName(tx) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CategoryAvatar(icon = item.category?.icon, color = item.category?.let { palette[it.colorIndex.mod(palette.size)] })
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(
                    R.string.refund_candidate_detail,
                    formatRelativeDay(tx.bookingDate, today),
                    item.category?.name ?: stringResource(R.string.transactions_uncategorized),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(formatEuros(tx.amountCents), style = MaterialTheme.typography.titleMedium.tabular(), maxLines = 1)
    }
}
