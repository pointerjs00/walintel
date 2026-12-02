package pt.walintel.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import pt.walintel.core.format.formatEuros
import pt.walintel.ui.theme.tabular

/**
 * An amount in euros whose characters roll to the new value one by one: digits come up from
 * below when the amount grows and drop from above when it shrinks.
 */
@Composable
fun AmountText(
    cents: Long,
    style: TextStyle,
    modifier: Modifier = Modifier,
    signed: Boolean = false,
    color: Color = Color.Unspecified,
) {
    val text = formatEuros(cents, signed)
    // The value before this composition; read by the transitions that start now.
    val previous = remember { longArrayOf(cents) }
    val growing = cents >= previous[0]
    SideEffect { previous[0] = cents }

    val motion = MaterialTheme.motionScheme
    val slide = motion.fastSpatialSpec<IntOffset>()
    val fade = motion.fastEffectsSpec<Float>()
    val tabularStyle = style.tabular()

    Row(modifier.clearAndSetSemantics { this.text = AnnotatedString(text) }) {
        text.forEachIndexed { index, char ->
            // Keyed from the right, so units stay in place when the number gains a digit.
            key(text.length - index) {
                AnimatedContent(
                    targetState = char,
                    transitionSpec = {
                        val direction = if (growing) 1 else -1
                        (slideInVertically(slide) { direction * it } + fadeIn(fade))
                            .togetherWith(slideOutVertically(slide) { -direction * it } + fadeOut(fade))
                    },
                    label = "amountChar",
                ) { c ->
                    Text(c.toString(), style = tabularStyle, color = color)
                }
            }
        }
    }
}
