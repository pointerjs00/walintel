package pt.walintel.ui.components

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class NavItem(val icon: String, @StringRes val label: Int)

private data class ItemBounds(val x: Int, val width: Int)

private val ItemHeight = 48.dp

/**
 * The floating pill navigation bar (the M3 Expressive horizontal floating toolbar). The selected
 * item shows a filled icon and its label; the indicator slides from item to item.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WalIntelNavBar(items: List<NavItem>, selected: Int, onSelect: (Int) -> Unit) {
    val bounds = remember { mutableStateMapOf<Int, ItemBounds>() }
    HorizontalFloatingToolbar(
        expanded = true,
        colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
            toolbarContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            toolbarContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        contentPadding = PaddingValues(6.dp),
    ) {
        Box {
            SlidingIndicator(bounds[selected])
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items.forEachIndexed { index, item ->
                    NavBarItem(
                        item = item,
                        selected = index == selected,
                        onClick = { onSelect(index) },
                        modifier = Modifier.onPlaced {
                            // Written only when the item really moved or resized (e.g. its label
                            // expanding), not on every placement pass.
                            val placed = ItemBounds(it.positionInParent().x.toInt(), it.size.width)
                            if (bounds[index] != placed) bounds[index] = placed
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SlidingIndicator(target: ItemBounds?) {
    if (target == null) return
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val x = remember { Animatable(target.x.toFloat()) }
    val width = remember { Animatable(target.width.toFloat()) }
    LaunchedEffect(target) {
        launch { x.animateTo(target.x.toFloat(), spec) }
        width.animateTo(target.width.toFloat(), spec)
    }
    val density = LocalDensity.current
    Box(
        Modifier
            .offset { IntOffset(x.value.roundToInt(), 0) }
            .width(with(density) { width.value.toDp() })
            .height(ItemHeight)
            .background(MaterialTheme.colorScheme.primary, CircleShape),
    )
}

@Composable
private fun NavBarItem(item: NavItem, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(item.label)
    val contentColor =
        if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    val spatial = MaterialTheme.motionScheme.fastSpatialSpec<IntSize>()
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    Row(
        modifier
            .height(ItemHeight)
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            // The label is only drawn when selected; the description names every item.
            .clearAndSetSemantics { contentDescription = label }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Symbol(item.icon, filled = selected, tint = contentColor)
        AnimatedVisibility(
            visible = selected,
            enter = expandHorizontally(spatial) + fadeIn(effects),
            exit = shrinkHorizontally(spatial) + fadeOut(effects),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.size(8.dp))
                Text(label, style = MaterialTheme.typography.labelLarge, color = contentColor, maxLines = 1)
            }
        }
    }
}
