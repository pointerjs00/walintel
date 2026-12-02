package pt.walintel.ui.charts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatMonthYear
import pt.walintel.core.format.formatShortDay
import pt.walintel.core.format.formatShortWeekday
import pt.walintel.ui.theme.tabular
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

private val CELL_HEIGHT = 48.dp

/**
 * The month as a calendar (weeks start on Monday) where each day's colour gets stronger with
 * what was spent that day, relative to the most expensive day. Days with nothing spent (or with
 * more coming back than going out) stay neutral. Every day is a cell that reads as
 * «3 dez: 12,50 €» and calls [onDay] when tapped; the calendar itself reads «Gasto por dia em
 * Novembro 2026».
 *
 * Touch targets: cells are 48 dp tall, but their width is the calendar width ÷ 7, a little under
 * 48 dp on narrow phones (Compose still widens the touch area of small targets).
 */
@Composable
fun CalendarHeat(
    month: YearMonth,
    spend: Map<LocalDate, Long>,
    onDay: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val length = month.lengthOfMonth()
    val leading = month.atDay(1).dayOfWeek.value - 1
    val weeks = (leading + length + 6) / 7
    val top = (1..length).maxOf { spend[month.atDay(it)] ?: 0L }

    val colors = MaterialTheme.colorScheme
    val heat = colors.primary
    val neutral = colors.surfaceContainerHighest
    val card = colors.surfaceContainer
    val (lightText, darkText) = textExtremes()
    val dayStyle = MaterialTheme.typography.labelMedium.tabular()
    val onNeutral = colors.onSurfaceVariant
    val measurer = rememberTextMeasurer()
    val progress = rememberChartEntrance()
    val openLabel = stringResource(R.string.chart_day_open)
    val calendarDescription = stringResource(R.string.chart_calendar_description, formatMonthYear(month))

    Column(
        modifier.fillMaxWidth().semantics { contentDescription = calendarDescription },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
            DayOfWeek.entries.forEach { day ->
                Text(
                    formatShortWeekday(day),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Box(Modifier.fillMaxWidth()) {
            Spacer(
                Modifier.fillMaxWidth().height(CELL_HEIGHT * weeks).drawWithCache {
                    // Colours, positions and the 31 text layouts are built once per size and data.
                    val cellWidth = size.width / 7
                    val cellHeight = CELL_HEIGHT.toPx()
                    val inset = 2.dp.toPx()
                    val cellSize = Size(cellWidth - inset * 2, cellHeight - inset * 2)
                    val corner = CornerRadius(10.dp.toPx())
                    val cells = (1..length).map { dayOfMonth ->
                        val slot = leading + dayOfMonth - 1
                        val left = cellWidth * (slot % 7)
                        val rowTop = cellHeight * (slot / 7)
                        val spent = spend[month.atDay(dayOfMonth)] ?: 0L
                        val intensity = if (spent <= 0 || top <= 0) 0f else spent.toFloat() / top
                        val fill = if (intensity == 0f) neutral else heat.copy(alpha = 0.28f + 0.72f * intensity)
                        // Light text on the strong (or dark) cells, dark text on the pale ones.
                        val textColor = when {
                            intensity == 0f -> onNeutral
                            fill.compositeOver(card).luminance() < 0.3f -> lightText
                            else -> darkText
                        }
                        val center = Offset(left + cellWidth / 2, rowTop + cellHeight / 2)
                        val label = measurer.measure(dayOfMonth.toString(), dayStyle.copy(color = textColor))
                        Cell(
                            topLeft = Offset(left + inset, rowTop + inset),
                            center = center,
                            fill = fill,
                            label = label,
                            labelAt = Offset(center.x - label.size.width / 2f, center.y - label.size.height / 2f),
                        )
                    }
                    onDrawBehind {
                        val p = progress.value
                        val alpha = p.coerceIn(0f, 1f)
                        for (cell in cells) {
                            // Each cell grows in with the spring (it may overshoot a little).
                            scale(0.6f + 0.4f * p, pivot = cell.center) {
                                drawRoundRect(cell.fill, cell.topLeft, cellSize, corner, alpha = alpha)
                            }
                            drawText(cell.label, topLeft = cell.labelAt, alpha = alpha)
                        }
                    }
                },
            )
            // Transparent touch targets over the drawing, one per day.
            Column(Modifier.matchParentSize()) {
                for (week in 0 until weeks) {
                    Row(Modifier.fillMaxWidth().weight(1f)) {
                        for (weekday in 0 until 7) {
                            val dayOfMonth = week * 7 + weekday - leading + 1
                            if (dayOfMonth in 1..length) {
                                val date = month.atDay(dayOfMonth)
                                val description = stringResource(
                                    R.string.chart_day_description,
                                    formatShortDay(date),
                                    formatEuros(spend[date] ?: 0L),
                                )
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(MaterialTheme.shapes.small)
                                        .clickable(onClickLabel = openLabel, role = Role.Button) { onDay(date) }
                                        .semantics { contentDescription = description },
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

private class Cell(val topLeft: Offset, val center: Offset, val fill: Color, val label: TextLayoutResult, val labelAt: Offset)
