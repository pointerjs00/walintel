package pt.walintel.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A category's icon on a nine-sided cookie, the shape tinted with the category colour at 20%.
 * No icon means "uncategorised": a grey `help` symbol.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CategoryAvatar(icon: String?, color: Color?, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    val tint = if (icon == null) grey else color ?: grey
    Box(
        modifier
            .size(size)
            .clip(MaterialShapes.Cookie9Sided.toShape())
            .background(tint.copy(alpha = 0.2f)),
        contentAlignment = Alignment.Center,
    ) {
        Symbol(name = icon ?: "help", tint = tint, size = size * 0.55f, filled = true)
    }
}
