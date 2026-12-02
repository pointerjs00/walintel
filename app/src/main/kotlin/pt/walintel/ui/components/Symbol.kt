package pt.walintel.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pt.walintel.R

private fun symbolsFamily(fill: Float) = FontFamily(
    Font(
        R.font.material_symbols_rounded,
        variationSettings = FontVariation.Settings(
            FontVariation.Setting("FILL", fill),
            FontVariation.weight(400),
            FontVariation.Setting("GRAD", 0f),
            FontVariation.Setting("opsz", 24f),
        ),
    ),
)

private val Outlined = symbolsFamily(0f)
private val Filled = symbolsFamily(1f)

/**
 * A Material Symbols Rounded glyph, drawn from the font's ligature for [name] (e.g. `"home"`).
 * Switching [filled] cross-fades between the outlined and filled variants. Decorative: it adds
 * nothing to the semantics tree, so callers give the meaning (label or content description).
 */
@Composable
fun Symbol(
    name: String,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    tint: Color = LocalContentColor.current,
    size: Dp = 24.dp,
) {
    val fontSize = with(LocalDensity.current) { size.toSp() }
    Crossfade(
        targetState = filled,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        modifier = modifier.size(size).clearAndSetSemantics {},
        label = "symbolFill",
    ) { isFilled ->
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Text(
                text = name,
                color = tint,
                style = TextStyle(
                    fontFamily = if (isFilled) Filled else Outlined,
                    fontSize = fontSize,
                    textAlign = TextAlign.Center,
                ),
                maxLines = 1,
                softWrap = false,
                // The font's line is 1.2 em tall with the glyph in its middle: measured whole and
                // centred over the box, the glyph fills the box. Squeezed into it, it would be
                // drawn 0.1 em low and cut at the bottom.
                modifier = Modifier.wrapContentSize(unbounded = true),
            )
        }
    }
}
