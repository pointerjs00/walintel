package pt.walintel.ui.analysis

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.core.analysis.PersonBalance
import pt.walintel.ui.components.SectionCard
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.components.settleText
import pt.walintel.ui.theme.WalTheme
import pt.walintel.ui.transactions.PersonAvatar

/**
 * «Acertos»: where the user stands with each person over the whole history («A Mãe deve-te
 * 23,40 €», «Contas certas com a Mãe», «Deves 5,00 € à Mãe»). A person opens their movements
 * ([onOpen]).
 */
@Composable
internal fun SettleSection(
    people: List<PersonBalance>,
    names: Map<Long, String>,
    onOpen: (personId: Long) -> Unit,
    modifier: Modifier,
) {
    val open = stringResource(R.string.analysis_merchant_open)
    SectionCard(modifier) {
        Text(
            stringResource(R.string.analysis_settle),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Column {
            for (person in people) {
                val name = names[person.personId] ?: continue
                key(person.personId) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .clickable(onClickLabel = open, role = Role.Button) { onOpen(person.personId) }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PersonAvatar(name)
                        Text(
                            settleText(name, person.balanceCents),
                            style = MaterialTheme.typography.bodyLarge,
                            color = when {
                                person.balanceCents < 0 -> WalTheme.colors.warning
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.weight(1f),
                        )
                        Symbol("chevron_right", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
