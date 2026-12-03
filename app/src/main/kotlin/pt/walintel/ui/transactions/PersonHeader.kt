package pt.walintel.ui.transactions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.ui.components.AmountText
import pt.walintel.ui.components.SectionCard
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.components.settleText

/**
 * Over one person's movements: where the user stands with them («A Mãe deve-te 23,40 €»), what
 * their purchases add up to and what they paid, over their whole history. The menu offers «Apagar
 * pessoa» ([onDelete]), enabled only for a person without movements.
 */
@Composable
fun PersonHeader(summary: PersonSummary, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    val name = summary.person.name
    SectionCard(
        modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PersonAvatar(name)
            Text(
                settleText(name, summary.balance.balanceCents),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            PersonMenu(canDelete = !summary.hasMovements, onDelete = onDelete)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Total(stringResource(R.string.person_total_purchases), summary.balance.owedCents, Modifier.weight(1f))
            Total(stringResource(R.string.person_total_paid), summary.balance.paidCents, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Total(label: String, cents: Long, modifier: Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AmountText(cents, MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun PersonMenu(canDelete: Boolean, onDelete: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val more = stringResource(R.string.person_more)
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = more }) {
            Symbol("more_vert")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.person_delete)) },
                onClick = {
                    open = false
                    onDelete()
                },
                enabled = canDelete,
                leadingIcon = { Symbol("delete") },
            )
        }
    }
}
