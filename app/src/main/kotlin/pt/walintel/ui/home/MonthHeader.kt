package pt.walintel.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.core.format.formatMonthYear
import pt.walintel.ui.components.Symbol
import java.time.YearMonth

/**
 * Início's top row: `‹ <month> ›` and the settings button. The month slides in from the side it
 * comes from. With no [month] (nothing imported yet) only the settings button shows.
 */
@Composable
fun MonthHeader(
    month: YearMonth?,
    canGoBack: Boolean,
    canGoForward: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenSettings: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val settings = stringResource(R.string.settings_title)
    Row(
        modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (month != null) {
            val previous = stringResource(R.string.home_previous_month)
            val next = stringResource(R.string.home_next_month)
            IconButton(
                onClick = onPrevious,
                enabled = canGoBack,
                modifier = Modifier.semantics { contentDescription = previous },
            ) { Symbol("chevron_left") }
            MonthTitle(month, Modifier.weight(1f))
            IconButton(
                onClick = onNext,
                enabled = canGoForward,
                modifier = Modifier.semantics { contentDescription = next },
            ) { Symbol("chevron_right") }
        } else {
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f).padding(start = 12.dp).semantics { heading() },
            )
        }
        if (onOpenSettings != null) {
            IconButton(onClick = onOpenSettings, modifier = Modifier.semantics { contentDescription = settings }) {
                Symbol("settings")
            }
        }
    }
}

@Composable
private fun MonthTitle(month: YearMonth, modifier: Modifier) {
    val motion = MaterialTheme.motionScheme
    AnimatedContent(
        targetState = month,
        modifier = modifier,
        contentAlignment = Alignment.Center,
        transitionSpec = {
            // A later month comes in from the right, as the pager moves.
            val direction = if (targetState > initialState) 1 else -1
            (slideInHorizontally(motion.defaultSpatialSpec<IntOffset>()) { direction * it / 2 } + fadeIn(motion.defaultEffectsSpec()))
                .togetherWith(slideOutHorizontally(motion.defaultSpatialSpec<IntOffset>()) { -direction * it / 2 } + fadeOut(motion.fastEffectsSpec()))
                .using(SizeTransform(clip = false))
        },
        label = "monthTitle",
    ) { m ->
        Text(
            formatMonthYear(m),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.fillMaxWidth().semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            },
        )
    }
}
