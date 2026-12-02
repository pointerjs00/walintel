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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatShortWeekday
import pt.walintel.ui.theme.WalTheme
import pt.walintel.ui.theme.tabular
import java.time.DayOfWeek

/**
 * Average spend per weekday, Monday to Sunday: seven bars, the [peak] in the warning colour and
 * labelled with its amount (without a peak, the tallest bar gets the label). A missing weekday
 * counts as zero. Reads as one node with every average and, when there is one, the most
 * expensive day.
 */
@Composable
fun WeekdayChart(averages: Map<DayOfWeek, Long>, peak: DayOfWeek?, modifier: Modifier = Modifier) {
    val values = DayOfWeek.entries.map { (averages[it] ?: 0L).coerceAtLeast(0) }
    val top = values.max()
    val list = DayOfWeek.entries.mapIndexed { i, day ->
        stringResource(R.string.chart_weekday_item, formatShortWeekday(day), formatEuros(values[i]))
    }.joinToString(", ")
    val description = when {
        top <= 0 -> stringResource(R.string.chart_weekday_empty)
        peak != null -> stringResource(R.string.chart_weekday_description_peak, list, formatShortWeekday(peak))
        else -> stringResource(R.string.chart_weekday_description, list)
    }

    val colors = MaterialTheme.colorScheme
    val warning = WalTheme.colors.warning
    val normal = colors.primary
    val baseline = colors.outline
    val labelStyle = MaterialTheme.typography.labelSmall.tabular().copy(color = colors.onSurfaceVariant)
    val measurer = rememberTextMeasurer()
    val progress = rememberChartEntrance()
    val labelled = peak?.let { it.value - 1 } ?: values.indexOf(top)

    Column(
        modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Spacer(
            Modifier.fillMaxWidth().height(120.dp).drawWithCache {
                val labelSpace = 18.dp.toPx()
                val bottom = size.height
                val height = bottom - labelSpace
                val column = size.width / values.size
                val barWidth = minOf(column * 0.5f, 28.dp.toPx())
                val full = values.map { if (top <= 0) 0f else height * (it.toFloat() / top) }
                val barColors = DayOfWeek.entries.map {
                    if (it == peak) warning else normal.copy(alpha = if (peak == null) 0.85f else 0.5f)
                }
                val barPath = Path()
                val label = values[labelled].takeIf { it > 0 }?.let { amount ->
                    val layout = measurer.measure(formatEuros(amount), labelStyle)
                    val cx = column * labelled + column / 2
                    val x = (cx - layout.size.width / 2f).coerceIn(0f, (size.width - layout.size.width).coerceAtLeast(0f))
                    val y = bottom - full[labelled] - layout.size.height - 2.dp.toPx()
                    layout to Offset(x, y)
                }
                onDrawBehind {
                    val p = progress.value
                    for (i in values.indices) {
                        drawBar(barPath, barColors[i], column * i + column / 2, barWidth, (full[i] * p).coerceIn(0f, height), bottom)
                    }
                    drawBaseline(baseline)
                    label?.let { (layout, at) -> drawText(layout, topLeft = at, alpha = p.coerceIn(0f, 1f)) }
                }
            },
        )
        Row(Modifier.fillMaxWidth()) {
            DayOfWeek.entries.forEach { day ->
                val isPeak = day == peak
                Text(
                    formatShortWeekday(day),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isPeak) FontWeight.SemiBold else null,
                    color = if (isPeak) warning else colors.onSurfaceVariant,
                )
            }
        }
    }
}
