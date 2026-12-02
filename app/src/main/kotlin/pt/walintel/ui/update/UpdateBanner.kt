package pt.walintel.ui.update

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.ui.components.Symbol

/**
 * Início's strip «Há uma versão nova: x» with «Atualizar» and a close button (which stops that
 * version being announced again). It grows in and out with the motion scheme's springs.
 */
@Composable
fun UpdateBanner(
    version: String?,
    onUpdate: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = MaterialTheme.motionScheme
    // The text stays while the strip shrinks away.
    val shown = remember { arrayOfNulls<String>(1) }
    if (version != null) shown[0] = version
    AnimatedVisibility(
        visible = version != null,
        enter = expandVertically(motion.defaultSpatialSpec<IntSize>()) + fadeIn(motion.defaultEffectsSpec()),
        exit = shrinkVertically(motion.defaultSpatialSpec<IntSize>()) + fadeOut(motion.fastEffectsSpec()),
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            // Inside the animation, so padding the caller asks for goes away with the strip.
            modifier = modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    stringResource(R.string.update_banner, shown[0].orEmpty()),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                )
                // Filled, so it reads clearly on the tinted strip in both themes.
                Button(onClick = onUpdate, contentPadding = PaddingValues(horizontal = 16.dp)) {
                    Text(stringResource(R.string.update_action))
                }
                val dismiss = stringResource(R.string.update_banner_dismiss)
                IconButton(onClick = onDismiss, modifier = Modifier.semantics { contentDescription = dismiss }) {
                    Symbol("close", size = 20.dp)
                }
            }
        }
    }
}
