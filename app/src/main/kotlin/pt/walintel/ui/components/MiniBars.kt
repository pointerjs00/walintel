package pt.walintel.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Small rounded vertical bars, one per value, with its label under it; the last one in the
 * primary colour when [highlightLast]. The whole thing is one node reading [description], which
 * should carry the numbers.
 */
@Composable
fun MiniBars(
    values: List<Long>,
    labels: List<String>,
    highlightLast: Boolean,
    description: String,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val normal = scheme.primary.copy(alpha = 0.3f)
    val highlight = scheme.primary
    val max = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
    Column(
        modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Canvas(Modifier.fillMaxWidth().height(64.dp)) {
            if (values.isEmpty()) return@Canvas
            val gap = 8.dp.toPx()
            val barWidth = (size.width - gap * (values.size - 1)) / values.size
            val radius = CornerRadius(minOf(6.dp.toPx(), barWidth / 2))
            values.forEachIndexed { i, v ->
                val h = (size.height * v.coerceAtLeast(0L) / max).coerceAtLeast(4.dp.toPx())
                val color = if (highlightLast && i == values.lastIndex) highlight else normal
                drawRoundRect(
                    color,
                    topLeft = Offset(i * (barWidth + gap), size.height - h),
                    size = Size(barWidth, h),
                    cornerRadius = radius,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            labels.forEach { label ->
                Text(
                    label,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}
