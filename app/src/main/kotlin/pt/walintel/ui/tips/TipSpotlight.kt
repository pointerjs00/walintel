package pt.walintel.ui.tips

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import pt.walintel.R
import pt.walintel.core.tips.Tip
import pt.walintel.data.db.CategoryEntity
import pt.walintel.ui.components.SpotlightCard
import pt.walintel.ui.components.SpotlightFamily
import java.time.YearMonth

/**
 * [tip] as an amber highlight card, as Início and Análise show it. Tapping it is «Ver»: the
 * category's detail ([openCategory]) for the tips about one, [openOther] (may be null) for the
 * others. ✕ calls [onDismiss].
 */
@Composable
internal fun TipSpotlight(
    tip: Tip,
    categories: Map<Long, CategoryEntity>,
    openCategory: (categoryId: Long, month: YearMonth) -> Unit,
    openOther: (() -> Unit)?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val target = tip.categoryTarget()
    val onView: (() -> Unit)? = when {
        target != null -> { { openCategory(target.first, target.second) } }
        else -> openOther
    }
    SpotlightCard(
        family = SpotlightFamily.AMBER,
        eyebrow = tipEyebrow(tip),
        title = tipText(tip, categories),
        detail = null,
        onClick = onView,
        modifier = modifier,
        onDismiss = onDismiss,
        dismissLabel = stringResource(R.string.tip_dismiss),
        onClickLabel = stringResource(R.string.tip_view),
    )
}
