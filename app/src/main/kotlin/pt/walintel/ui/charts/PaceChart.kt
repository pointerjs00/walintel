package pt.walintel.ui.charts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.core.format.formatEuros
import pt.walintel.ui.theme.WalTheme
import pt.walintel.ui.theme.tabular
import kotlin.math.max
import kotlin.math.min

/**
 * The month's pace: cumulative spend per day. [current] and [previous] are cumulative lists
 * (index 0 is day 1, as from `dailyCumulativeSpend`). The current month is the solid brand line
 * up to [day], ending in a dot; the whole previous month is the faded dashed line. Without
 * [previous] (not enough history) only the current line is drawn. The scale starts at the lowest
 * value or 0, so a negative total (more came back than went out) sits below the zero baseline.
 * Reads as one node with the numbers of [day]. Optionally [reference] draws a horizontal dashed
 * line (a budget or an average) and [projection] a dashed line from the last day to the end of
 * the month; both enter the scale.
 */
@Composable
fun PaceChart(
    current: List<Long>,
    previous: List<Long>?,
    day: Int,
    modifier: Modifier = Modifier,
    reference: Long? = null,
    projection: Long? = null,
) {
    val shown = day.coerceIn(0, current.size)
    val comparison = previous?.takeIf { it.isNotEmpty() }
    val description = when {
        shown == 0 -> stringResource(R.string.chart_pace_empty)
        comparison == null -> stringResource(R.string.chart_pace_description_no_previous, shown, formatEuros(current[shown - 1]))
        else -> stringResource(
            R.string.chart_pace_description,
            shown,
            formatEuros(current[shown - 1]),
            formatEuros(comparison[minOf(shown, comparison.size) - 1]),
        )
    }
    val drawn = current.take(shown)
    val days = max(current.size, comparison?.size ?: 0)
    val extra = listOfNotNull(reference, projection)
    val high = max(max(max(drawn.maxOrNull() ?: 0L, comparison?.maxOrNull() ?: 0L), extra.maxOrNull() ?: 0L), 0L)
    val low = min(min(min(drawn.minOrNull() ?: 0L, comparison?.minOrNull() ?: 0L), extra.minOrNull() ?: 0L), 0L)

    val colors = MaterialTheme.colorScheme
    val brand = WalTheme.colors.brand
    val muted = colors.onSurfaceVariant
    val baseline = colors.outline
    val ring = colors.surfaceContainer
    val dot = colors.secondary
    val progress = rememberChartEntrance()

    Column(
        modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LegendItem(stringResource(R.string.chart_this_month), color = colors.primary, brush = brand)
            if (comparison != null) LegendItem(stringResource(R.string.chart_previous_month), color = muted, dashed = true)
        }
        Spacer(
            Modifier.fillMaxWidth().height(140.dp).drawWithCache {
                // Geometry is built once per size and data; a frame only clips and fades.
                val pad = 6.dp.toPx()
                val left = pad
                val right = size.width - pad
                val top = pad
                val bottom = size.height - pad
                val range = (high - low).toFloat()
                fun x(index: Int) = if (days <= 1) (left + right) / 2 else left + (right - left) * index / (days - 1)
                fun y(value: Long) = if (range <= 0f) bottom else bottom - (bottom - top) * ((value - low) / range)
                fun line(values: List<Long>) = Path().apply {
                    values.forEachIndexed { i, v -> if (i == 0) moveTo(x(i), y(v)) else lineTo(x(i), y(v)) }
                }
                val previousLine = comparison?.takeIf { it.size > 1 }?.let { line(it) }
                val currentLine = drawn.takeIf { it.size > 1 }?.let { line(it) }
                val dashed = Stroke(2.dp.toPx(), cap = StrokeCap.Round, pathEffect = dashes(5.dp.toPx(), 4.dp.toPx()))
                val solid = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val zeroY = y(0)
                val end = if (shown > 0) Offset(x(shown - 1), y(drawn.last())) else null
                val faded = muted.copy(alpha = 0.55f)
                val referenceY = reference?.let { y(it) }
                val projectionLine = if (projection != null && shown > 0 && days > 1) {
                    Path().apply { moveTo(x(shown - 1), y(drawn.last())); lineTo(x(days - 1), y(projection)) }
                } else {
                    null
                }
                val ringRadius = 6.dp.toPx()
                val dotRadius = 4.dp.toPx()
                onDrawBehind {
                    drawBaseline(baseline, zeroY)
                    referenceY?.let { drawLine(muted, Offset(left, it), Offset(right, it), strokeWidth = 1.5.dp.toPx(), pathEffect = dashes(2.dp.toPx(), 4.dp.toPx())) }
                    val p = progress.value.coerceIn(0f, 1f)
                    val reveal = left + (size.width - left) * p
                    clipRect(right = reveal) {
                        previousLine?.let { drawPath(it, faded, style = dashed) }
                        projectionLine?.let { drawPath(it, colors.primary.copy(alpha = 0.7f), style = dashed) }
                        currentLine?.let { drawPath(it, brand, style = solid) }
                    }
                    // The dot shows once the line has reached it.
                    if (end != null && reveal >= end.x) {
                        drawCircle(ring, radius = ringRadius, center = end)
                        drawCircle(dot, radius = dotRadius, center = end)
                    }
                }
            },
        )
        if (days > 1) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val style = MaterialTheme.typography.labelSmall.tabular()
                Text("1", style = style, color = muted)
                Text(days.toString(), style = style, color = muted)
            }
        }
    }
}
