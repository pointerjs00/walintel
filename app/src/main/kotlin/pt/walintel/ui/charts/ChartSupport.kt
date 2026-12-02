package pt.walintel.ui.charts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/**
 * The entrance of a chart: 0 → 1 on the slow spatial spring of the motion scheme, like
 * [entrance][pt.walintel.ui.components.entrance]. Read `.value` only while drawing, so a frame
 * redraws without recomposing.
 *
 * - With the system animations off it snaps to 1 at once.
 * - It plays once: the "played" flag is saved with `rememberSaveable`, so a chart that scrolls
 *   out of a lazy list and back (or a screen coming back from the back stack) starts drawn.
 */
@Composable
internal fun rememberChartEntrance(): Animatable<Float, AnimationVector1D> {
    val spec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    var played by rememberSaveable { mutableStateOf(false) }
    val progress = remember { Animatable(if (played) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (played) return@LaunchedEffect
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (scale > 0f) progress.animateTo(1f, spec) else progress.snapTo(1f)
        played = true
    }
    return progress
}

/** The thin line at the bottom of an empty (or flat) chart, so it still reads as a chart. */
internal fun DrawScope.drawBaseline(color: Color, y: Float = size.height) {
    val stroke = 1.dp.toPx()
    drawLine(color, Offset(0f, y - stroke / 2), Offset(size.width, y - stroke / 2), strokeWidth = stroke)
}

/**
 * A bar with rounded top corners standing on [bottom], drawn with [path] (rewound, not
 * reallocated).
 */
internal fun DrawScope.drawBar(path: Path, color: Color, centerX: Float, width: Float, height: Float, bottom: Float) {
    if (height <= 0f) return
    val radius = CornerRadius(minOf(width / 2, 6.dp.toPx(), height))
    path.rewind()
    path.addRoundRect(
        RoundRect(
            left = centerX - width / 2,
            top = bottom - height,
            right = centerX + width / 2,
            bottom = bottom,
            topLeftCornerRadius = radius,
            topRightCornerRadius = radius,
            bottomRightCornerRadius = CornerRadius.Zero,
            bottomLeftCornerRadius = CornerRadius.Zero,
        ),
    )
    drawPath(path, color)
}

internal fun dashes(on: Float, off: Float) = PathEffect.dashPathEffect(floatArrayOf(on, off))

/** The lighter and the darker of the two text colours of the scheme (onSurface and its inverse). */
@Composable
internal fun textExtremes(): Pair<Color, Color> {
    val a = MaterialTheme.colorScheme.onSurface
    val b = MaterialTheme.colorScheme.inverseOnSurface
    return if (a.luminance() > b.luminance()) a to b else b to a
}

/**
 * One legend entry: a short sample of the line (in [brush] when given, else [color]) or a square,
 * and its name.
 */
@Composable
internal fun LegendItem(text: String, color: Color, brush: Brush? = null, dashed: Boolean = false, square: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(width = if (square) 10.dp else 16.dp, height = 10.dp)) {
            if (square) {
                drawRoundRect(color, size = Size(size.width, size.height), cornerRadius = CornerRadius(2.dp.toPx()))
            } else {
                val y = size.height / 2
                val stroke = 2.5.dp.toPx()
                val effect = if (dashed) dashes(3.dp.toPx(), 2.dp.toPx()) else null
                if (brush != null) {
                    drawLine(brush, Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round, pathEffect = effect)
                } else {
                    drawLine(color, Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round, pathEffect = effect)
                }
            }
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
