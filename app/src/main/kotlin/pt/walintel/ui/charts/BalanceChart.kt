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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatShortDay
import pt.walintel.ui.theme.WalTheme
import pt.walintel.ui.theme.tabular
import java.time.LocalDate

/**
 * The account balance at the end of each day: a brand line over a faded area, with the lowest
 * point (in the Saiu colour) and the highest (in the Entrou colour) marked with their amounts
 * once the line reaches them. When the balance crosses zero a dashed zero line shows. Reads as
 * one node: the period, the minimum and maximum with their days, and the last balance.
 */
@Composable
fun BalanceChart(points: List<Pair<LocalDate, Long>>, modifier: Modifier = Modifier) {
    val minIndex = points.indices.minByOrNull { points[it].second }
    val maxIndex = points.indices.maxByOrNull { points[it].second }
    val description = if (minIndex == null || maxIndex == null) {
        stringResource(R.string.chart_balance_empty)
    } else {
        stringResource(
            R.string.chart_balance_description,
            formatShortDay(points.first().first),
            formatShortDay(points.last().first),
            formatEuros(points[minIndex].second),
            formatShortDay(points[minIndex].first),
            formatEuros(points[maxIndex].second),
            formatShortDay(points[maxIndex].first),
            formatEuros(points.last().second),
        )
    }

    val colors = MaterialTheme.colorScheme
    val wal = WalTheme.colors
    val brand = wal.brand
    val area = colors.primary
    val baseline = colors.outline
    val ring = colors.surfaceContainer
    val labelStyle = MaterialTheme.typography.labelSmall.tabular().copy(color = colors.onSurfaceVariant)
    val measurer = rememberTextMeasurer()
    val progress = rememberChartEntrance()

    Column(
        modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Spacer(
            Modifier.fillMaxWidth().height(150.dp).drawWithCache {
                if (minIndex == null || maxIndex == null) {
                    return@drawWithCache onDrawBehind { drawBaseline(baseline) }
                }
                // Room for the amount above the maximum and below the minimum (clear of the baseline).
                val pad = 6.dp.toPx()
                val left = pad
                val right = size.width - pad
                val top = 22.dp.toPx()
                val bottom = size.height - 30.dp.toPx()
                val low = points[minIndex].second
                val high = points[maxIndex].second
                val range = (high - low).toFloat()
                fun x(i: Int) = if (points.size <= 1) (left + right) / 2 else left + (right - left) * i / (points.size - 1)
                fun y(value: Long) = if (range <= 0f) (top + bottom) / 2 else bottom - (bottom - top) * ((value - low) / range)

                val line = Path()
                points.forEachIndexed { i, (_, v) -> if (i == 0) line.moveTo(x(i), y(v)) else line.lineTo(x(i), y(v)) }
                val fill = Path().apply {
                    addPath(line)
                    lineTo(x(points.lastIndex), size.height)
                    lineTo(x(0), size.height)
                    close()
                }
                val fillBrush = Brush.verticalGradient(listOf(area.copy(alpha = 0.30f), area.copy(alpha = 0f)), startY = top, endY = size.height)
                val stroke = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val zeroY = if (low < 0 && high > 0) y(0) else null
                val zeroDashes = dashes(4.dp.toPx(), 4.dp.toPx())
                val highMark = Mark(Offset(x(maxIndex), y(high)), wal.income, measurer.measure(formatEuros(high), labelStyle), above = true)
                val lowMark = if (minIndex != maxIndex && low != high) {
                    Mark(Offset(x(minIndex), y(low)), wal.expense, measurer.measure(formatEuros(low), labelStyle), above = false)
                } else {
                    null
                }
                onDrawBehind {
                    zeroY?.let { drawLine(baseline, Offset(0f, it), Offset(size.width, it), 1.dp.toPx(), pathEffect = zeroDashes) }
                    val reveal = left + (size.width - left) * progress.value.coerceIn(0f, 1f)
                    if (points.size > 1) {
                        clipRect(right = reveal) {
                            drawPath(fill, fillBrush)
                            drawPath(line, brand, style = stroke)
                        }
                    }
                    drawBaseline(baseline)
                    // Each mark shows once the line has reached it.
                    if (reveal >= highMark.point.x) drawMark(highMark, ring)
                    if (lowMark != null && reveal >= lowMark.point.x) drawMark(lowMark, ring)
                }
            },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (points.isNotEmpty()) {
                val style = MaterialTheme.typography.labelSmall.tabular()
                Text(formatShortDay(points.first().first), style = style, color = colors.onSurfaceVariant)
                if (points.size > 1) Text(formatShortDay(points.last().first), style = style, color = colors.onSurfaceVariant)
            }
        }
    }
}

/** A marked point: its dot and its amount, above or below it. */
private class Mark(val point: Offset, val color: Color, val label: TextLayoutResult, val above: Boolean)

private fun DrawScope.drawMark(mark: Mark, ring: Color) {
    drawCircle(ring, radius = 6.dp.toPx(), center = mark.point)
    drawCircle(mark.color, radius = 4.dp.toPx(), center = mark.point)
    val width = mark.label.size.width
    val gap = 8.dp.toPx()
    // Kept inside the canvas horizontally.
    val x = (mark.point.x - width / 2f).coerceIn(0f, (size.width - width).coerceAtLeast(0f))
    val y = if (mark.above) mark.point.y - gap - mark.label.size.height else mark.point.y + gap
    drawText(mark.label, topLeft = Offset(x, y))
}
