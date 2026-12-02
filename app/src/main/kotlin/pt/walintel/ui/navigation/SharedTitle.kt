package pt.walintel.ui.navigation

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.navigation3.ui.LocalNavAnimatedContentScope

/** The shell's shared-transition scope; null outside it (e.g. a screen shown alone in a test). */
val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

/**
 * Marks a title that travels between screens: a row's title in Definições and the title of the
 * screen it opens share [key], so on navigation the one grows (or shrinks) into the other. Only
 * for text that wraps its content (not stretched across the row), since the bounds are scaled.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
fun Modifier.sharedTitle(key: String): Modifier = composed {
    val shared = LocalSharedTransitionScope.current ?: return@composed Modifier
    val animated = LocalNavAnimatedContentScope.current
    val motion = MaterialTheme.motionScheme
    with(shared) {
        Modifier.sharedBounds(
            sharedContentState = rememberSharedContentState("title-$key"),
            animatedVisibilityScope = animated,
            boundsTransform = { _, _ -> motion.defaultSpatialSpec() },
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(),
        )
    }
}
