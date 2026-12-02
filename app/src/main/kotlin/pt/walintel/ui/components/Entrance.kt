package pt.walintel.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.min

private const val STAGGER_MS = 40L
private const val MAX_STAGGERED = 10

/**
 * Fades the element in while it slides up 12 dp. Items in a list cascade: each one starts
 * `min(index, 10) × 40 ms` after the first.
 *
 * - The delay and the springs follow the system animation scale. With animations off the
 *   element shows at once, with no wait.
 * - The entrance plays once. The "played" flag is saved with `rememberSaveable`, so an item of
 *   a `LazyColumn` that scrolls out and back keeps it (the lazy list saves item state by key —
 *   give the items stable `key`s), and so does a screen coming back from the back stack.
 */
fun Modifier.entrance(index: Int): Modifier = composed {
    val motion = MaterialTheme.motionScheme
    var played by rememberSaveable { mutableStateOf(false) }
    val alpha = remember { Animatable(if (played) 1f else 0f) }
    val offset = remember { Animatable(if (played) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (played) return@LaunchedEffect
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (scale > 0f) {
            delay((min(index, MAX_STAGGERED) * STAGGER_MS * scale).toLong())
            launch { alpha.animateTo(1f, motion.defaultEffectsSpec()) }
            offset.animateTo(0f, motion.defaultSpatialSpec())
        } else {
            alpha.snapTo(1f)
            offset.snapTo(0f)
        }
        played = true
    }
    graphicsLayer {
        this.alpha = alpha.value
        translationY = offset.value * 12.dp.toPx()
    }
}

/**
 * For a lazy list's [entrance]: maps an item's position to its stagger index, but only during
 * the list's first frame (the screenful shown on load). Items revealed later by scrolling get 0,
 * so they fade in at once instead of waiting their turn. Remember one per list (wrap it in `key`
 * to start over, e.g. for new results).
 */
@Composable
fun rememberFirstScreenfulStagger(): (Int) -> Int {
    // Not a state: flipping it must not recompose the items.
    val firstFrame = remember { booleanArrayOf(true) }
    LaunchedEffect(Unit) {
        withFrameNanos {}
        firstFrame[0] = false
    }
    return remember { { index -> if (firstFrame[0]) index else 0 } }
}
