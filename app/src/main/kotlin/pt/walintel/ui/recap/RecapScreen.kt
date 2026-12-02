package pt.walintel.ui.recap

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.analysis.MonthAnalysis
import pt.walintel.core.analysis.RecurringState
import pt.walintel.core.format.formatMonthName
import pt.walintel.core.format.formatMonthYear
import pt.walintel.platform.rememberXlsxPicker
import pt.walintel.ui.components.AmountText
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.components.entrance
import pt.walintel.ui.home.AnalysisFailed
import pt.walintel.ui.navigation.RecapRoute
import pt.walintel.ui.theme.WalTheme
import pt.walintel.ui.theme.tabular
import pt.walintel.ui.tips.inlineEuros
import java.time.YearMonth
import kotlin.math.absoluteValue

/** Where the recap can lead: back, or Análise on a month (null for the latest). */
@Immutable
class RecapNavigation(val onClose: () -> Unit, val openAnalysis: (YearMonth?) -> Unit)

/** The recap wired to its view model (scoped to the back-stack entry). */
@Composable
fun RecapDestination(
    route: RecapRoute,
    contentPadding: PaddingValues,
    navigation: RecapNavigation,
    onImport: () -> Unit = rememberXlsxPicker(),
    viewModel: RecapViewModel = hiltViewModel<RecapViewModel, RecapViewModel.Factory>(
        creationCallback = { factory -> factory.create(route.month) },
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    RecapScreen(
        state = state,
        contentPadding = contentPadding,
        onClose = navigation.onClose,
        onSeeAnalysis = { navigation.openAnalysis(route.month.takeIf { it != state.lastMonth }) },
        onImport = onImport,
    )
}

private const val CARDS = 4

/**
 * The month recap: four cards that advance with a tap, a swipe or «Seguinte», and «Ver a análise»
 * on the last. A card without data says so in words. Nothing shows until the month is computed.
 * When the month is not closed, the request for the statement opens the file picker ([onImport]):
 * the import sheet draws over the recap, and the recap follows the new data.
 */
@Composable
fun RecapScreen(
    state: RecapUiState,
    contentPadding: PaddingValues,
    onClose: () -> Unit,
    onSeeAnalysis: () -> Unit,
    modifier: Modifier = Modifier,
    onImport: () -> Unit = {},
) {
    val close = stringResource(R.string.recap_close)
    Column(modifier.fillMaxSize().padding(contentPadding)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                formatMonthYear(state.month),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onClose, modifier = Modifier.semantics { contentDescription = close }) { Symbol("close") }
        }
        val analysis = state.analysis
        when {
            analysis != null -> Cards(analysis, onSeeAnalysis, onImport, Modifier.weight(1f))
            state.failed -> AnalysisFailed()
        }
    }
}

@Composable
private fun Cards(analysis: MonthAnalysis, onSeeAnalysis: () -> Unit, onImport: () -> Unit, modifier: Modifier) {
    val pager = rememberPagerState { CARDS }
    val scope = rememberCoroutineScope()
    val spring = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    // From the card being gone to, so tapping faster than the animation skips none.
    val next: () -> Unit = {
        val target = (pager.targetPage + 1).coerceAtMost(CARDS - 1)
        scope.launch { pager.animateScrollToPage(target, animationSpec = spring) }
    }
    val nextLabel = stringResource(R.string.recap_next)
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp),
            pageSpacing = 16.dp,
        ) { page ->
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainer,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxSize()
                    .entrance(0)
                    .graphicsLayer {
                        // The card leaving (or arriving) steps back a little.
                        val away = (pager.currentPage - page + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
                        scaleX = 1f - 0.08f * away
                        scaleY = scaleX
                        alpha = 1f - 0.4f * away
                    },
            ) {
                Column(
                    Modifier
                        .then(if (page < CARDS - 1) Modifier.clickable(onClickLabel = nextLabel, onClick = next) else Modifier)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                ) {
                    when (page) {
                        0 -> TotalsCard(analysis, onImport)
                        1 -> RiseCard(analysis)
                        2 -> TopCategoryCard(analysis)
                        else -> HabitsCard(analysis)
                    }
                }
            }
        }
        PageIndicator(pager, Modifier.padding(vertical = 20.dp))
        val last = pager.targetPage == CARDS - 1
        PrimaryButton(
            text = stringResource(if (last) R.string.recap_see_analysis else R.string.recap_next),
            onClick = if (last) onSeeAnalysis else next,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        )
    }
}

/**
 * Four dots, the current one stretched into a pill; read out as «Cartão 2 de 4» when it changes.
 */
@Composable
private fun PageIndicator(pager: PagerState, modifier: Modifier) {
    val motion = MaterialTheme.motionScheme
    val current = pager.targetPage
    val description = stringResource(R.string.recap_page, current + 1, CARDS)
    Row(
        modifier.clearAndSetSemantics {
            contentDescription = description
            liveRegion = LiveRegionMode.Polite
        },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        repeat(CARDS) { page ->
            val width by animateDpAsState(if (page == current) 28.dp else 8.dp, motion.defaultSpatialSpec(), label = "dotWidth")
            val color by animateColorAsState(
                if (page == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                motion.defaultEffectsSpec(),
                label = "dotColor",
            )
            Box(Modifier.height(8.dp).width(width.coerceAtLeast(0.dp)).clip(CircleShape).background(color))
        }
    }
}

@Composable
private fun CardTitle(text: String) {
    Text(text, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
}

@Composable
private fun Detail(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** An amount that rolls up from zero the first time its card shows. */
@Composable
private fun RollingAmount(cents: Long, style: TextStyle, color: Color = Color.Unspecified) {
    var shown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    AmountText(if (shown) cents else 0L, style, color = color)
}

/**
 * Card 1: Entrou, Saiu and Sobrou, under the request for the statement when the month is not
 * closed; the request is a button that opens the file picker ([onImport]).
 */
@Composable
private fun TotalsCard(analysis: MonthAnalysis, onImport: () -> Unit) {
    val recap = analysis.recap
    val month = formatMonthName(recap.month)
    CardTitle(stringResource(R.string.recap_totals_title, month))
    if (recap.needsImport) {
        val warning = WalTheme.colors.warning
        Row(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .background(warning.copy(alpha = 0.14f))
                .clickable(role = Role.Button, onClick = onImport)
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Symbol("upload_file", tint = warning)
            Text(
                stringResource(R.string.recap_needs_import, month),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Symbol("chevron_right")
        }
    }
    if (analysis.lastDay == null) {
        NoMovements(analysis)
        return
    }
    val colors = WalTheme.colors
    Total(stringResource(R.string.home_in), recap.inCents, MaterialTheme.typography.headlineLarge, colors.income)
    Total(stringResource(R.string.home_out), recap.outCents, MaterialTheme.typography.headlineLarge, colors.expense)
    Total(
        stringResource(R.string.recap_saved),
        recap.savedCents,
        // The largest style that still fits a negative five-digit amount on a 360 dp phone.
        MaterialTheme.typography.displaySmall,
        if (recap.savedCents < 0) colors.expense else MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun Total(label: String, cents: Long, style: TextStyle, color: Color) {
    Column {
        Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        RollingAmount(cents, style, color)
    }
}

/** Card 2: the expense category that went up the most over the previous month. */
@Composable
private fun RiseCard(analysis: MonthAnalysis) {
    val previous = analysis.month.minusMonths(1)
    val rise = analysis.recap.biggestRise
    val category = rise?.let { analysis.categories[it.first] }
    CardTitle(stringResource(R.string.recap_rise_title))
    if (analysis.lastDay == null) {
        NoCardData("trending_flat")
        NoMovements(analysis)
        return
    }
    if (rise == null || category == null) {
        NoCardData("trending_flat")
        val hasPrevious = analysis.history.any { it.month == previous && (it.inCents != 0L || it.outCents != 0L) }
        val text = when {
            !hasPrevious -> R.string.recap_rise_no_previous
            !analysis.previousComparable -> R.string.recap_rise_incomplete
            else -> R.string.recap_rise_none
        }
        val name = formatMonthName(previous)
        // «Outubro não está completo…» starts the sentence with the month.
        Detail(stringResource(text, if (text == R.string.recap_rise_incomplete) name.replaceFirstChar { it.uppercase() } else name))
        return
    }
    CategoryAvatar(category.icon, WalTheme.colors.categories[category.colorIndex], size = 88.dp)
    Text(category.name, style = MaterialTheme.typography.titleLarge)
    Text(
        stringResource(R.string.recap_rise_percent, rise.second),
        style = MaterialTheme.typography.displayLarge.tabular(),
        color = WalTheme.colors.expense,
    )
    Detail(
        stringResource(
            R.string.recap_rise_detail,
            inlineEuros(spentIn(analysis, category.id)),
            rise.second,
            formatMonthName(previous),
        ),
    )
}

/** Card 3: the expense category with the largest total. */
@Composable
private fun TopCategoryCard(analysis: MonthAnalysis) {
    val recap = analysis.recap
    val month = formatMonthName(recap.month)
    val category = recap.topCategory?.let(analysis.categories::get)
    CardTitle(stringResource(R.string.recap_top_title))
    if (category == null) {
        NoCardData("help")
        if (analysis.lastDay == null) {
            NoMovements(analysis)
            return
        }
        Detail(stringResource(if (recap.outCents > 0) R.string.recap_top_uncategorized else R.string.recap_top_none, month))
        return
    }
    val spent = spentIn(analysis, category.id)
    CategoryAvatar(category.icon, WalTheme.colors.categories[category.colorIndex], size = 88.dp)
    Text(category.name, style = MaterialTheme.typography.titleLarge)
    RollingAmount(spent, MaterialTheme.typography.displaySmall)
    // Refunds elsewhere can leave less out in all than in this category: no share then.
    val share = if (recap.outCents > 0) (spent * 100 / recap.outCents).toInt() else 0
    if (share in 1..100) Detail(stringResource(R.string.recap_top_share, share, month))
}

/** Card 4: the small purchases, and what the confirmed fixed costs take every month. */
@Composable
private fun HabitsCard(analysis: MonthAnalysis) {
    CardTitle(stringResource(R.string.recap_habits_title))
    val small = analysis.small
    val limit = inlineEuros(analysis.smallLimitCents)
    Habit(R.string.analysis_small, "local_cafe", small.totalCents.takeIf { small.count > 0 }) {
        if (analysis.lastDay == null) {
            NoMovements(analysis)
        } else if (small.count == 0) {
            Detail(stringResource(R.string.recap_small_none, limit, formatMonthName(analysis.month)))
        } else {
            Detail(pluralStringResource(R.plurals.recap_small_detail, small.count, small.count, limit))
            small.annualProjectionCents?.takeIf { it > 0 }?.let {
                Detail(stringResource(R.string.analysis_small_projection, inlineEuros(it)))
            }
        }
    }
    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
    val confirmed = analysis.recurring.filter { it.second == RecurringState.CONFIRMED }.map { it.first }
    val candidates = analysis.recurring.count { it.second == RecurringState.CANDIDATE }
    Habit(R.string.analysis_recurring, "event_repeat", confirmed.sumOf { it.monthlyCents }.takeIf { confirmed.isNotEmpty() }) {
        Detail(
            when {
                confirmed.isNotEmpty() -> pluralStringResource(R.plurals.recap_fixed_detail, confirmed.size, confirmed.size)
                candidates > 0 -> pluralStringResource(R.plurals.recap_fixed_unconfirmed, candidates, candidates)
                else -> stringResource(R.string.recap_fixed_none)
            },
        )
    }
}

@Composable
private fun Habit(title: Int, icon: String, cents: Long?, detail: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Symbol(icon, tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        }
        if (cents != null) RollingAmount(cents, MaterialTheme.typography.headlineLarge)
        detail()
    }
}

/** Says the month has no movements yet, rather than that nothing was spent. */
@Composable
private fun NoMovements(analysis: MonthAnalysis) {
    Detail(stringResource(R.string.recap_no_movements, formatMonthName(analysis.month)))
}

/** The picture of a card with nothing to show. */
@Composable
private fun NoCardData(icon: String) {
    CategoryAvatar(icon, MaterialTheme.colorScheme.primary, size = 88.dp)
}

private fun spentIn(analysis: MonthAnalysis, categoryId: Long): Long =
    analysis.summary.expenses.firstOrNull { it.categoryId == categoryId }?.totalCents ?: 0L
