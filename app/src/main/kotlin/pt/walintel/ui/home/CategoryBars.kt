package pt.walintel.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import pt.walintel.R
import pt.walintel.core.format.formatEuros
import pt.walintel.core.summary.CategoryBar
import pt.walintel.data.db.CategoryEntity
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.theme.WalTheme
import pt.walintel.ui.theme.tabular
import kotlin.math.abs
import kotlin.math.min

private const val STAGGER_MS = 40L
private val AverageMarkWidth = 2.dp
private val AverageMarkOverhang = 3.dp

/** What a bar stands for, and so what tapping it shows. */
sealed interface BarTarget {
    data class Category(val id: Long) : BarTarget
    data object Uncategorized : BarTarget
    data object Others : BarTarget
}

val CategoryBar.target: BarTarget
    get() {
        val id = categoryId
        return when {
            isOthers -> BarTarget.Others
            id == null -> BarTarget.Uncategorized
            else -> BarTarget.Category(id)
        }
    }

/**
 * «Por categoria»: one row per [bars] entry, with the category, the amount and a bar drawn on a
 * canvas. Widths are relative to the largest absolute total. The bars grow with the spatial
 * spring, one after the other. A negative total (more came back than went out) is green with
 * `+`. A bar with an average of earlier months ([CategoryBar.averageCents]) gets a 2 dp vertical
 * mark across its track at the average, on the same scale as the bars (past the end it sits at
 * the end). Each row reads as one element («Supermercado, 320,00 €, 41%, média 280,00 €») and
 * tapping it calls [onOpen]. The bars, their shares and averages come from `:core`
 * ([categoryBars][pt.walintel.core.summary.categoryBars]).
 */
@Composable
fun CategoryBars(
    bars: List<CategoryBar>,
    categories: Map<Long, CategoryEntity>,
    onOpen: (BarTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    val largest = bars.maxOfOrNull { abs(it.totalCents) }?.takeIf { it > 0 } ?: return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        bars.forEachIndexed { index, bar ->
            key(bar.target) {
                BarRow(
                    bar = bar,
                    fraction = abs(bar.totalCents).toFloat() / largest,
                    averageFraction = bar.averageCents?.let { (it.toFloat() / largest).coerceIn(0f, 1f) },
                    category = (bar.target as? BarTarget.Category)?.let { categories[it.id] },
                    index = index,
                    onClick = { onOpen(bar.target) },
                )
            }
        }
    }
}

@Composable
private fun BarRow(
    bar: CategoryBar,
    fraction: Float,
    averageFraction: Float?,
    category: CategoryEntity?,
    index: Int,
    onClick: () -> Unit,
) {
    val colors = WalTheme.colors
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val gained = bar.totalCents < 0
    val (name, icon, tint) = when (bar.target) {
        is BarTarget.Category -> Triple(
            // Not loaded yet (or just deleted): no name rather than a wrong one.
            category?.name.orEmpty(),
            category?.icon ?: "category",
            category?.let { colors.categories[it.colorIndex.mod(colors.categories.size)] },
        )
        BarTarget.Uncategorized -> Triple(stringResource(R.string.home_uncategorized_bar), null, null)
        BarTarget.Others -> Triple(stringResource(R.string.home_other_categories), "more_horiz", colors.categories.last())
    }
    val barColor = when {
        gained -> colors.income
        icon == null -> muted
        else -> tint ?: muted
    }
    val amount = if (gained) formatEuros(-bar.totalCents, signed = true) else formatEuros(bar.totalCents)
    val share = bar.share
    val average = bar.averageCents?.let(::formatEuros)
    val description = when {
        share != null && average != null -> stringResource(R.string.home_bar_description_average, name, amount, share, average)
        share != null -> stringResource(R.string.home_bar_description, name, amount, share)
        average != null -> stringResource(R.string.home_bar_description_no_share_average, name, amount, average)
        else -> stringResource(R.string.home_bar_description_no_share, name, amount)
    }
    val openLabel = stringResource(
        if (bar.target is BarTarget.Category) R.string.home_open_category else R.string.home_open_movements,
    )
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val mark = MaterialTheme.colorScheme.onSurface

    val spring = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val progress = remember { Animatable(0f) }
    LaunchedEffect(fraction) {
        // The first growth waits its turn; later changes move at once. Both follow the system
        // animation scale (with animations off the bar is drawn full at once).
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (progress.value == 0f && scale > 0f) delay((min(index, 10) * STAGGER_MS * scale).toLong())
        progress.animateTo(fraction, spring)
    }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClickLabel = openLabel, role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { contentDescription = description }
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CategoryAvatar(icon = icon, color = tint, size = 36.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                Text(
                    amount,
                    style = MaterialTheme.typography.labelLarge.tabular(),
                    color = if (gained) colors.income else Color.Unspecified,
                )
            }
            Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                val radius = CornerRadius(size.height / 2)
                drawRoundRect(track, cornerRadius = radius)
                // The spring may overshoot a little; the bar never leaves its track.
                val width = size.width * progress.value.coerceIn(0f, 1f)
                if (width > 0f) drawRoundRect(barColor, size = Size(width.coerceAtLeast(size.height), size.height), cornerRadius = radius)
                if (averageFraction != null) {
                    // The average: a 2 dp mark standing a little above and below the track, kept inside it.
                    val half = AverageMarkWidth.toPx() / 2
                    val x = (size.width * averageFraction).coerceIn(half, size.width - half)
                    val overhang = AverageMarkOverhang.toPx()
                    drawLine(
                        color = mark,
                        start = Offset(x, -overhang),
                        end = Offset(x, size.height + overhang),
                        strokeWidth = half * 2,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}
