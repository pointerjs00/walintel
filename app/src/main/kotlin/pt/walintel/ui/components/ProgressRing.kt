package pt.walintel.ui.components

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.ui.theme.WalTheme

/** How the ring reads: no limit set, within it, close to it, or past it. */
enum class RingTone { NEUTRAL, OK, WARNING, OVER }

/** The share of a limit, in percent, from which a ring turns to the warning colour. */
const val RING_WARNING_PERCENT = 85

/**
 * The tone for [spentCents] of a monthly [limitCents]: neutral without a limit, over as soon as
 * the spending is above it (even by a cent, whatever the rounded percent says), warning from
 * [RING_WARNING_PERCENT] (whole percent, rounded down) up to it.
 */
fun ringTone(spentCents: Long, limitCents: Long?): RingTone = when {
    limitCents == null || limitCents <= 0 -> RingTone.NEUTRAL
    spentCents > limitCents -> RingTone.OVER
    spentCents * 100 / limitCents >= RING_WARNING_PERCENT -> RingTone.WARNING
    else -> RingTone.OK
}

/**
 * What a screen reader says about a budget ring beyond its numbers (colour alone does not say
 * it): above, at or close to the limit; null below that or without a limit.
 */
@StringRes
fun ringStateText(spentCents: Long, limitCents: Long?): Int? = when {
    limitCents == null || limitCents <= 0 -> null
    spentCents > limitCents -> R.string.home_budget_over
    spentCents == limitCents -> R.string.home_budget_at_limit
    ringTone(spentCents, limitCents) == RingTone.WARNING -> R.string.home_budget_near
    else -> null
}

/**
 * A circular progress: a track and a rounded arc from 12 o'clock, [fraction] of the way round
 * (clamped to 0..1 for drawing), with [center] in the middle. It only draws: the caller says the
 * numbers to screen readers.
 */
@Composable
fun ProgressRing(
    fraction: Float,
    tone: RingTone,
    size: Dp,
    modifier: Modifier = Modifier,
    center: @Composable () -> Unit = {},
) {
    val colors = WalTheme.colors
    val scheme = MaterialTheme.colorScheme
    val arcColor = when (tone) {
        RingTone.NEUTRAL -> scheme.secondary
        RingTone.OK -> scheme.primary
        RingTone.WARNING -> colors.warning
        RingTone.OVER -> colors.expense
    }
    val track = scheme.surfaceContainerHighest
    val target = fraction.coerceIn(0f, 1f)
    val progress by animateFloatAsState(target, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "ring")
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val stroke = (this.size.minDimension * 0.12f).coerceAtLeast(4.dp.toPx())
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(track, 0f, 360f, useCenter = false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(stroke))
            // The spring may overshoot a little; the arc never goes past a full turn.
            val sweep = 360f * progress.coerceIn(0f, 1f)
            if (sweep > 0f) {
                drawArc(
                    arcColor, -90f, sweep, useCenter = false, topLeft = Offset(inset, inset), size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
        }
        center()
    }
}
