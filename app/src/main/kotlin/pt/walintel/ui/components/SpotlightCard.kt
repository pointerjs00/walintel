package pt.walintel.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pt.walintel.ui.theme.SpotlightColors
import pt.walintel.ui.theme.WalTheme

/** The tint of a [SpotlightCard]. */
enum class SpotlightFamily { AMBER, GREEN, CYAN, VIOLET }

@Composable
internal fun spotlightColors(family: SpotlightFamily): SpotlightColors {
    val palette = WalTheme.colors.spotlight
    return when (family) {
        SpotlightFamily.AMBER -> palette.amber
        SpotlightFamily.GREEN -> palette.green
        SpotlightFamily.CYAN -> palette.cyan
        SpotlightFamily.VIOLET -> palette.violet
    }
}

/**
 * A highlight on a softly tinted card: a small uppercase [eyebrow] in the family's strong colour,
 * a semibold [title] and an optional muted [detail]. It is a button only when [onClick] is set.
 * [onClickLabel] says what the tap does to screen readers. With [onDismiss] the card also has a ✕ (read as [dismissLabel]) that leaves the tap alone.
 */
@Composable
fun SpotlightCard(
    family: SpotlightFamily,
    eyebrow: String,
    title: String,
    detail: String?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null,
    dismissLabel: String = "",
    onClickLabel: String? = null,
) {
    val colors = spotlightColors(family)
    val clickable = if (onClick != null) Modifier.clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick) else Modifier
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = colors.container,
        contentColor = colors.text,
    ) {
        Row {
            Column(
                Modifier
                    .weight(1f)
                    .then(clickable)
                    .heightIn(min = 48.dp)
                    .padding(
                        start = 20.dp,
                        end = if (onDismiss != null) 0.dp else 20.dp,
                        top = 16.dp,
                        bottom = 16.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    eyebrow.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.strong,
                )
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = colors.text)
                if (detail != null) {
                    Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                }
            }
            if (onDismiss != null) {
                IconButton(onClick = onDismiss, modifier = Modifier.semantics { contentDescription = dismissLabel }) {
                    Symbol("close", size = 20.dp, tint = colors.muted)
                }
            }
        }
    }
}
