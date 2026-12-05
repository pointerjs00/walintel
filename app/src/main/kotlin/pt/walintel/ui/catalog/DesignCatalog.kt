package pt.walintel.ui.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.core.analysis.MonthFlow
import pt.walintel.ui.charts.BalanceChart
import pt.walintel.ui.charts.CalendarHeat
import pt.walintel.ui.charts.MonthsChart
import pt.walintel.ui.charts.PaceChart
import pt.walintel.ui.charts.WeekdayChart
import pt.walintel.ui.components.AmountText
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.components.EmptyState
import pt.walintel.ui.components.EntryTile
import pt.walintel.ui.components.MiniBars
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.components.ProgressRing
import pt.walintel.ui.components.RingTone
import pt.walintel.ui.components.SectionCard
import pt.walintel.ui.components.SpotlightCard
import pt.walintel.ui.components.SpotlightFamily
import pt.walintel.ui.components.entrance
import pt.walintel.ui.theme.WalIntelTheme
import pt.walintel.ui.theme.WalTheme
import java.time.DayOfWeek
import java.time.YearMonth

/** Every piece of the design system on one page; the screenshot tests capture it in both themes. */
@Composable
fun DesignCatalog(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(R.string.catalog_title),
            style = MaterialTheme.typography.headlineMedium,
            color = colors.onBackground,
        )
        CatalogSection(R.string.catalog_colors, index = 0) { ColorSwatches() }
        CatalogSection(R.string.catalog_typography, index = 1) { TypographySamples() }
        CatalogSection(R.string.catalog_amounts, index = 2) {
            AmountText(cents = 431240, style = MaterialTheme.typography.displayMedium)
            AmountText(cents = 116800, style = MaterialTheme.typography.titleLarge, signed = true, color = WalTheme.colors.income)
            AmountText(cents = -6200, style = MaterialTheme.typography.titleLarge, color = WalTheme.colors.expense)
        }
        CatalogSection(R.string.catalog_avatars, index = 3) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                val categories = WalTheme.colors.categories
                CategoryAvatar(icon = "restaurant", color = categories[3])
                CategoryAvatar(icon = "shopping_cart", color = categories[1])
                CategoryAvatar(icon = null, color = null)
                CategoryAvatar(icon = "savings", color = categories[2], size = 56.dp)
            }
        }
        CatalogSection(R.string.catalog_buttons, index = 4) {
            PrimaryButton(text = stringResource(R.string.action_import), onClick = {}, icon = "add")
            PrimaryButton(text = stringResource(R.string.action_import), onClick = {}, enabled = false)
        }
        CatalogSection(R.string.catalog_empty, index = 5) {
            EmptyState(
                icon = "inbox",
                title = stringResource(R.string.catalog_empty_title),
                text = stringResource(R.string.catalog_empty_text),
                action = { PrimaryButton(text = stringResource(R.string.action_import), onClick = {}, icon = "upload_file") },
            )
        }
        CatalogSection(R.string.catalog_charts, index = 6, modifier = Modifier.testTag(CATALOG_CHARTS_TAG)) { ChartSamples() }
        CatalogSection(R.string.catalog_cards, index = 7, modifier = Modifier.testTag(CATALOG_CARDS_TAG)) { CardSamples() }
    }
}

/** Tag of the charts section, so the screenshot tests can capture it on its own. */
const val CATALOG_CHARTS_TAG = "catalog_charts"

/** Tag of the cards section (rings, spotlight cards, tiles, mini bars). */
const val CATALOG_CARDS_TAG = "catalog_cards"

@Composable
private fun CatalogSection(
    title: Int,
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    SectionCard(modifier.entrance(index)) {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        content()
    }
}

@Composable
private fun ColorSwatches() {
    val colors = MaterialTheme.colorScheme
    val wal = WalTheme.colors
    Caption(R.string.catalog_brand)
    Box(Modifier.fillMaxWidth().height(40.dp).background(wal.brand, CircleShape))
    Caption(R.string.catalog_surfaces)
    SwatchRow(listOf(colors.background, colors.surfaceContainerLow, colors.surfaceContainerHigh, colors.surfaceContainerHighest))
    Caption(R.string.catalog_semantic)
    SwatchRow(listOf(wal.income, wal.expense, wal.warning))
    Caption(R.string.catalog_categories)
    SwatchRow(wal.categories.take(6))
    SwatchRow(wal.categories.drop(6))
}

// Synthetic sample data for the charts (made up, no real statement behind it).
private val SampleMonth = YearMonth.of(2026, 11)
private val SampleDaily = listOf(
    1250L, 0, 4320, 890, 0, 12000, 2310, 560, 0, 0, 7845, 1500, 320, 0, 6400,
    2200, 0, 980, 15600, 430, 0, 3100, 2750, 0, 8900, 1200, 640, 0, 5300, 2100,
)
private val SamplePrevious = listOf(
    900L, 2100, 0, 5400, 1300, 800, 0, 9800, 450, 2600, 0, 3300, 7100, 1200, 0,
    600, 4800, 2200, 0, 3900, 1500, 0, 11200, 700, 2400, 0, 3600, 900, 0, 4100, 1800,
)

private fun List<Long>.cumulative(): List<Long> = runningReduce { acc, v -> acc + v }

@Composable
private fun ChartSamples() {
    Caption(R.string.catalog_chart_pace)
    PaceChart(current = SampleDaily.cumulative(), previous = SamplePrevious.cumulative(), day = 19)
    Caption(R.string.catalog_chart_months)
    MonthsChart(
        history = listOf(
            MonthFlow(YearMonth.of(2026, 6), inCents = 185000, outCents = 142000),
            MonthFlow(YearMonth.of(2026, 7), inCents = 185000, outCents = 198500),
            MonthFlow(YearMonth.of(2026, 8), inCents = 210000, outCents = 121000),
            MonthFlow(YearMonth.of(2026, 9), inCents = 185000, outCents = 156300),
            MonthFlow(YearMonth.of(2026, 10), inCents = 192000, outCents = 171000),
            MonthFlow(SampleMonth, inCents = 185000, outCents = 98760),
        ),
        selected = SampleMonth,
        onSelect = {},
    )
    Caption(R.string.catalog_chart_balance)
    BalanceChart(
        points = SampleDaily.indices.map { i ->
            val balance = 245000L - SampleDaily.take(i + 1).sum() + (if (i >= 24) 185000L else 0L)
            SampleMonth.atDay(i + 1) to balance
        },
    )
    Caption(R.string.catalog_chart_weekday)
    WeekdayChart(
        averages = mapOf(
            DayOfWeek.MONDAY to 1840L, DayOfWeek.TUESDAY to 1210L, DayOfWeek.WEDNESDAY to 2050L,
            DayOfWeek.THURSDAY to 1630L, DayOfWeek.FRIDAY to 5920L, DayOfWeek.SATURDAY to 3480L,
            DayOfWeek.SUNDAY to 940L,
        ),
        peak = DayOfWeek.FRIDAY,
    )
    Caption(R.string.catalog_chart_calendar)
    CalendarHeat(
        month = SampleMonth,
        spend = SampleDaily.withIndex().associate { (i, v) -> SampleMonth.atDay(i + 1) to v },
        onDay = {},
    )
}

@Composable
private fun CardSamples() {
    Row(Modifier.fillMaxWidth()) {
        RingSample(0.62f, RingTone.OK, R.string.catalog_ring_ok, "62 %", Modifier.weight(1f))
        RingSample(0.9f, RingTone.WARNING, R.string.catalog_ring_warning, "90 %", Modifier.weight(1f))
        RingSample(1f, RingTone.OVER, R.string.catalog_ring_over, "120 %", Modifier.weight(1f))
        RingSample(0.4f, RingTone.NEUTRAL, R.string.catalog_ring_neutral, "40 %", Modifier.weight(1f))
    }
    SpotlightCard(
        SpotlightFamily.AMBER,
        stringResource(R.string.catalog_spot_eyebrow_amber),
        stringResource(R.string.catalog_spot_title_amber),
        stringResource(R.string.catalog_spot_detail_amber),
        onClick = {},
    )
    SpotlightCard(
        SpotlightFamily.GREEN,
        stringResource(R.string.catalog_spot_eyebrow_green),
        stringResource(R.string.catalog_spot_title_green),
        detail = null,
        onClick = null,
    )
    SpotlightCard(
        SpotlightFamily.CYAN,
        stringResource(R.string.catalog_spot_eyebrow_cyan),
        stringResource(R.string.catalog_spot_title_cyan),
        stringResource(R.string.catalog_spot_detail_cyan),
        onClick = {},
    )
    SpotlightCard(
        SpotlightFamily.VIOLET,
        stringResource(R.string.catalog_spot_eyebrow_violet),
        stringResource(R.string.catalog_spot_title_violet),
        stringResource(R.string.catalog_spot_detail_violet),
        onClick = null,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        EntryTile(
            "calendar_month",
            stringResource(R.string.catalog_tile_title),
            stringResource(R.string.catalog_tile_summary),
            onClick = {},
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.weight(1f),
        )
        EntryTile(
            "bar_chart",
            stringResource(R.string.catalog_chart_weekday),
            stringResource(R.string.catalog_tile_summary),
            onClick = {},
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.weight(1f),
        )
    }
    MiniBars(
        values = listOf(142000L, 198500, 121000, 156300, 171000, 98760),
        labels = listOf("jun", "jul", "ago", "set", "out", "nov"),
        highlightLast = true,
        description = stringResource(R.string.catalog_bars_description),
    )
}

@Composable
private fun RingSample(fraction: Float, tone: RingTone, label: Int, percent: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ProgressRing(fraction, tone, 64.dp) {
            Text(percent, style = MaterialTheme.typography.labelMedium)
        }
        Text(stringResource(label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun Caption(text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SwatchRow(swatches: List<Color>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        swatches.forEach { swatch ->
            Box(
                Modifier
                    .weight(1f)
                    .aspectRatio(1.6f)
                    .background(swatch, RoundedCornerShape(12.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
            )
        }
    }
}

@Composable
private fun TypographySamples() {
    val type = MaterialTheme.typography
    val onSurface = MaterialTheme.colorScheme.onSurface
    Text(stringResource(R.string.catalog_type_display), style = type.displaySmall, color = onSurface)
    Text(stringResource(R.string.catalog_type_title), style = type.titleLarge, color = onSurface)
    Text(stringResource(R.string.catalog_type_body), style = type.bodyLarge, color = onSurface)
    Text(
        stringResource(R.string.catalog_type_label),
        style = type.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Preview(heightDp = 4000)
@Composable
private fun DesignCatalogPreview() {
    WalIntelTheme { DesignCatalog() }
}
