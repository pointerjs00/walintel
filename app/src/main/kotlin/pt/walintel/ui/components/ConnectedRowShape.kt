package pt.walintel.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * The shape of row [position] of [count] rows that read as one connected card (the Expressive
 * segmented list): big outer corners on the first and last rows, small ones between rows.
 */
fun connectedRowShape(position: Int, count: Int): RoundedCornerShape {
    val big = 24.dp
    val small = 6.dp
    val first = position == 0
    val last = position == count - 1
    return RoundedCornerShape(
        topStart = if (first) big else small,
        topEnd = if (first) big else small,
        bottomStart = if (last) big else small,
        bottomEnd = if (last) big else small,
    )
}
