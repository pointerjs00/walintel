package pt.walintel.ui.charts

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.core.analysis.MonthFlow
import pt.walintel.core.analysis.MonthTotal
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatMonthYear
import pt.walintel.core.format.formatShortMonth
import pt.walintel.ui.theme.WalTheme
import java.time.YearMonth
import kotlin.math.max

private const val DIMMED = 0.45f

/**
 * The last months side by side: a bar for what went out (Saiu) and a line for what came in
 * (Entrou), oldest on the left. The [selected] month is highlighted, and a new selection fades
 * across with the effects spring. Each month is a full-height column that reads as one button
 * («Novembro 2026: saíram 1.200,00 €, entraram 1.500,00 €») and calls [onSelect]; the chart
 * itself reads «Últimos 6 meses».
 *
 * Touch targets: a column is the chart width ÷ the number of months. With the 6 months the
 * analysis shows, that is at least 48 dp on a phone; more months would make them narrower.
 */
@Composable
fun MonthsChart(
    history: List<MonthFlow>,
    selected: YearMonth,
    onSelect: (YearMonth) -> Unit,
    modifier: Modifier = Modifier,
) = MonthsChart(history, selected, onSelect, single = null, modifier)

/**
 * The single-series mode: one bar per month for [totals] (e.g. one category's), in [color], with
 * no line and no legend, oldest on the left; the [selected] month is highlighted. Each month reads
 * «Novembro 2026: 32,00 €»; it is a button only with [onSelect].
 */
@Composable
fun MonthsChart(
    totals: List<MonthTotal>,
    selected: YearMonth,
    color: Color,
    modifier: Modifier = Modifier,
    onSelect: ((YearMonth) -> Unit)? = null,
) = MonthsChart(
    history = remember(totals) { totals.map { MonthFlow(it.month, inCents = 0, outCents = it.cents) } },
    selected = selected,
    onSelect = onSelect,
    single = color,
    modifier = modifier,
)

/** Both modes: with a [single] colour, only the bars of [MonthFlow.outCents], in that colour. */
@Composable
private fun MonthsChart(
    history: List<MonthFlow>,
    selected: YearMonth,
    onSelect: ((YearMonth) -> Unit)?,
    single: Color?,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val wal = WalTheme.colors
    val out = single ?: wal.expense
    val inLine = wal.income
    val withLine = single == null
    val highlight = colors.surfaceContainerHighest
    val baseline = colors.outline
    val ring = colors.surfaceContainer
    val top = history.maxOfOrNull { if (withLine) max(it.inCents, it.outCents) else it.outCents }?.coerceAtLeast(0) ?: 0L
    val selectedIndex = history.indexOfFirst { it.month == selected }
    val progress = rememberChartEntrance()
    val openLabel = stringResource(R.string.chart_months_open)
    val chartDescription = pluralStringResource(R.plurals.chart_months_description, history.size, history.size)
    val emphasisSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    // 1 for the selected month (or every month when none is selected), 0 for the others.
    val emphasis: List<State<Float>> = history.mapIndexed { i, flow ->
        key(flow.month) {
            animateFloatAsState(if (selectedIndex < 0 || i == selectedIndex) 1f else 0f, emphasisSpec, label = "emphasis")
        }
    }

    Column(
        modifier.fillMaxWidth().semantics { contentDescription = chartDescription },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (withLine) {
            Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LegendItem(stringResource(R.string.home_out), color = out, square = true)
                LegendItem(stringResource(R.string.home_in), color = inLine)
            }
        }
        Box(Modifier.fillMaxWidth()) {
            Column {
                Spacer(
                    Modifier.fillMaxWidth().height(150.dp).drawWithCache {
                        val count = history.size
                        val bottom = size.height
                        val height = bottom - 8.dp.toPx()
                        val column = if (count == 0) size.width else size.width / count
                        fun cx(i: Int) = column * i + column / 2
                        fun h(v: Long) = if (top <= 0) 0f else height * (v.coerceAtLeast(0).toFloat() / top)
                        val points = history.mapIndexed { i, flow -> Offset(cx(i), bottom - h(flow.inCents)) }
                        val inPath = Path().apply {
                            points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
                        }
                        val barPath = Path()
                        val barWidth = minOf(column * 0.42f, 28.dp.toPx())
                        val heights = history.map { h(it.outCents) }
                        val inset = 4.dp.toPx()
                        val highlightSize = Size(column - inset * 2, size.height)
                        val corner = CornerRadius(12.dp.toPx())
                        val lineStroke = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        val ringRadius = 5.dp.toPx()
                        val dotRadius = 3.5.dp.toPx()
                        onDrawBehind {
                            if (count == 0) {
                                drawBaseline(baseline)
                                return@onDrawBehind
                            }
                            val p = progress.value
                            if (selectedIndex >= 0) {
                                for (i in 0 until count) {
                                    val a = emphasis[i].value.coerceIn(0f, 1f)
                                    if (a > 0f) {
                                        drawRoundRect(highlight.copy(alpha = a), Offset(column * i + inset, 0f), highlightSize, corner)
                                    }
                                }
                            }
                            for (i in 0 until count) {
                                val alpha = DIMMED + (1f - DIMMED) * emphasis[i].value.coerceIn(0f, 1f)
                                // The spring may overshoot a little; a bar never leaves the chart.
                                drawBar(barPath, out.copy(alpha = alpha), cx(i), barWidth, (heights[i] * p).coerceIn(0f, height), bottom)
                            }
                            drawBaseline(baseline)
                            if (!withLine) return@onDrawBehind
                            val reveal = size.width * p.coerceIn(0f, 1f)
                            if (count > 1) clipRect(right = reveal) { drawPath(inPath, inLine, style = lineStroke) }
                            for (point in points) {
                                if (point.x > reveal) break
                                drawCircle(ring, radius = ringRadius, center = point)
                                drawCircle(inLine, radius = dotRadius, center = point)
                            }
                        }
                    },
                )
                Row(Modifier.fillMaxWidth().padding(top = 6.dp).clearAndSetSemantics {}) {
                    history.forEachIndexed { i, flow ->
                        val isSelected = i == selectedIndex
                        Text(
                            formatShortMonth(flow.month),
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else null,
                            color = if (isSelected) colors.onSurface else colors.onSurfaceVariant,
                        )
                    }
                }
            }
            // Transparent touch targets over the drawing: one full-height column per month.
            Row(Modifier.matchParentSize()) {
                history.forEachIndexed { i, flow ->
                    val description = if (withLine) {
                        stringResource(
                            R.string.chart_months_bar,
                            formatMonthYear(flow.month),
                            formatEuros(flow.outCents),
                            formatEuros(flow.inCents),
                        )
                    } else {
                        stringResource(R.string.chart_months_single_bar, formatMonthYear(flow.month), formatEuros(flow.outCents))
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(MaterialTheme.shapes.medium)
                            .then(
                                if (onSelect != null) {
                                    Modifier.clickable(onClickLabel = openLabel, role = Role.Button) { onSelect(flow.month) }
                                } else {
                                    Modifier
                                },
                            )
                            .semantics {
                                contentDescription = description
                                this.selected = i == selectedIndex
                            },
                    )
                }
            }
        }
    }
}
