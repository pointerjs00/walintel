package pt.walintel.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import pt.walintel.core.tips.BudgetLevel
import pt.walintel.core.tips.budgetLevel
import pt.walintel.ui.theme.WalTheme

/**
 * How much of a monthly limit is spent, as a rounded bar that grows with the spatial spring: in
 * [tint] below 80%, in the warning colour from 80% and in the expense colour from 100% (see
 * [budgetLevel]). It only draws: the caller says the numbers and the level to screen readers.
 */
@Composable
fun BudgetBar(spentCents: Long, limitCents: Long, tint: Color, modifier: Modifier = Modifier) {
    val colors = WalTheme.colors
    val barColor = when (budgetLevel(spentCents, limitCents)) {
        BudgetLevel.OVER_100, BudgetLevel.AT_LIMIT -> colors.expense
        BudgetLevel.WARN_80 -> colors.warning
        null -> tint
    }
    val fraction = if (limitCents > 0) (spentCents.toFloat() / limitCents).coerceIn(0f, 1f) else 0f
    val progress by animateFloatAsState(fraction, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "budget")
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(modifier.fillMaxWidth().height(8.dp)) {
        val radius = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = radius)
        // The spring may overshoot a little; the bar never leaves its track.
        val width = size.width * progress.coerceIn(0f, 1f)
        if (width > 0f) {
            drawRoundRect(barColor, size = Size(width.coerceAtLeast(size.height), size.height), cornerRadius = radius)
        }
    }
}
