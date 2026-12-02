package pt.walintel.ui.tips

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.ui.components.Symbol

/**
 * One tip: its [icon], the «Dica» label (unless [showLabel] is false, e.g. under a «Dicas»
 * title), the [text], «Ver» (only when [onView] is not null) and ✕, which calls [onDismiss]. The
 * caller animates the card out. [viewLabel] and [dismissLabel] replace the texts of the two
 * buttons.
 */
@Composable
fun TipCard(
    text: String,
    icon: String,
    onView: (() -> Unit)?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
    viewLabel: String = stringResource(R.string.tip_view),
    dismissLabel: String = stringResource(R.string.tip_dismiss),
) {
    val primary = MaterialTheme.colorScheme.primary
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, end = 4.dp, bottom = 4.dp)) {
            Box(
                Modifier.padding(top = 4.dp).size(40.dp).clip(CircleShape).background(primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Symbol(icon, tint = primary, size = 22.dp)
            }
            Column(
                Modifier.weight(1f).padding(start = 12.dp, top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (showLabel) {
                    Text(stringResource(R.string.tip_label), style = MaterialTheme.typography.labelMedium, color = primary)
                }
                Text(text, style = MaterialTheme.typography.bodyMedium)
                if (onView != null) {
                    // Lined up with the text: the button's own padding hangs to the left.
                    TextButton(onClick = onView, modifier = Modifier.offset(x = (-12).dp)) {
                        Text(viewLabel)
                    }
                } else {
                    Box(Modifier.padding(bottom = 12.dp))
                }
            }
            IconButton(onClick = onDismiss, modifier = Modifier.semantics { contentDescription = dismissLabel }) {
                Symbol("close", size = 20.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
