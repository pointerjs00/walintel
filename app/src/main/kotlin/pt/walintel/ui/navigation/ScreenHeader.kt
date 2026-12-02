package pt.walintel.ui.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.ui.components.Symbol

/**
 * The top row of a pushed screen: back, the title (shared with the row that opened the screen,
 * under [sharedKey]) and optional [actions] on the right.
 */
@Composable
fun ScreenHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    sharedKey: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val back = stringResource(R.string.action_back)
    Row(
        modifier.fillMaxWidth().height(64.dp).padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconButton(onClick = onBack, modifier = Modifier.semantics { contentDescription = back }) {
            Symbol("arrow_back")
        }
        Text(
            title,
            style = MaterialTheme.typography.headlineMedium,
            maxLines = 1,
            modifier = Modifier
                .semantics { heading() }
                .then(if (sharedKey != null) Modifier.sharedTitle(sharedKey) else Modifier),
        )
        Spacer(Modifier.weight(1f))
        actions()
    }
}
