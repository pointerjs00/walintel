package pt.walintel.ui.importing

import androidx.annotation.PluralsRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.analysis.BudgetLine
import pt.walintel.core.importing.ImportError
import pt.walintel.core.statement.InvalidReason
import pt.walintel.core.statement.InvalidRow
import pt.walintel.importing.ImportResult
import pt.walintel.platform.IncomingFiles
import pt.walintel.platform.rememberXlsxPicker
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.components.entrance
import pt.walintel.ui.components.label
import pt.walintel.ui.theme.WalTheme
import pt.walintel.ui.theme.tabular
import kotlin.math.roundToInt

/**
 * The import flow's bottom sheet: the shape-morphing indicator while the file is read, then the
 * summary (counts that roll up, rows that cascade in) or the reason the file could not be read.
 * Shows nothing in [ImportUiState.Idle]. It cannot be dismissed while reading.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportSheet(
    state: ImportUiState,
    onClassify: () -> Unit,
    onPickAnother: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (state == ImportUiState.Idle) return
    val reading by rememberUpdatedState(state == ImportUiState.Reading)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || !reading },
    )
    val scope = rememberCoroutineScope()
    // Slide the sheet away first, then act, so it never vanishes without its exit animation.
    // Once only: a second tap while it slides away is ignored.
    val hiding = remember { booleanArrayOf(false) }
    val hideThen: (() -> Unit) -> Unit = { action ->
        if (!hiding[0]) {
            hiding[0] = true
            scope.launch { sheetState.hide() }.invokeOnCompletion { action() }
        }
    }
    val motion = MaterialTheme.motionScheme

    // While reading, back and the scrim do nothing (confirmValueChange keeps the sheet up, and a
    // dismiss request is ignored), so the import is never cancelled silently and its summary shows.
    ModalBottomSheet(onDismissRequest = { if (!reading) onDismiss() }, sheetState = sheetState) {
        AnimatedContent(
            targetState = state,
            transitionSpec = {
                (fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultSpatialSpec(), initialScale = 0.94f))
                    .togetherWith(fadeOut(motion.fastEffectsSpec()))
                    .using(SizeTransform(clip = false) { _, _ -> motion.defaultSpatialSpec() })
            },
            label = "importSheetContent",
        ) { shown ->
            when (shown) {
                ImportUiState.Idle -> Unit
                ImportUiState.Reading -> ReadingContent()
                is ImportUiState.Done -> DoneContent(
                    result = shown.result,
                    budgets = shown.budgets,
                    onClassify = { hideThen(onClassify) },
                    onDone = { hideThen(onDismiss) },
                )
                is ImportUiState.Failed -> FailedContent(shown.error, onPickAnother)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ReadingContent() {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 24.dp, bottom = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        LoadingIndicator(Modifier.size(80.dp))
        Text(
            stringResource(R.string.import_reading),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
    }
}

private data class SummaryLine(
    val key: String,
    val icon: String,
    @param:PluralsRes val text: Int,
    val count: Int,
    val tint: Color,
)

@Composable
private fun DoneContent(result: ImportResult, budgets: List<BudgetLine>, onClassify: () -> Unit, onDone: () -> Unit) {
    val colors = WalTheme.colors
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val lines = listOf(
        SummaryLine("duplicates", "history", R.plurals.import_duplicates, result.duplicates, muted),
        SummaryLine("categorized", "auto_awesome", R.plurals.import_categorized, result.categorized, colors.income),
        SummaryLine("uncategorized", "sell", R.plurals.import_uncategorized, result.uncategorized, colors.warning),
    ).filter { it.count > 0 }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.entrance(0), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Beside the avatar, so the sheet is no taller than with one account.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CategoryAvatar(icon = "task_alt", color = colors.income, size = 56.dp)
                Text(
                    stringResource(result.account.label),
                    style = MaterialTheme.typography.titleMedium,
                    color = muted,
                )
            }
            CountText(
                text = R.plurals.import_added,
                count = result.added,
                style = MaterialTheme.typography.headlineMedium,
            )
        }

        if (lines.isNotEmpty() || budgets.isNotEmpty() || result.invalid.isNotEmpty()) {
            // One level above the sheet (which sits on the first surface level).
            Surface(
                modifier = Modifier.fillMaxWidth().entrance(1),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                // Explicit: this scheme's surfaceContainerHigh equals surfaceVariant, which would
                // otherwise pick the muted text colour.
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Column(
                    Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    lines.forEachIndexed { index, line ->
                        Row(
                            Modifier.entrance(index + 2).heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Symbol(line.icon, tint = line.tint)
                            CountText(line.text, line.count, MaterialTheme.typography.bodyLarge)
                        }
                    }
                    budgets.forEachIndexed { index, budget ->
                        BudgetRow(budget, Modifier.entrance(lines.size + index + 2))
                    }
                    if (result.invalid.isNotEmpty()) {
                        InvalidRows(result.invalid, Modifier.entrance(lines.size + budgets.size + 2))
                    }
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        if (result.uncategorized > 0) {
            PrimaryButton(
                text = stringResource(R.string.import_classify_now),
                onClick = onClassify,
                icon = "sell",
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(
                onClick = onDone,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            ) {
                Text(stringResource(R.string.import_done), style = MaterialTheme.typography.labelLarge)
            }
        } else {
            PrimaryButton(
                text = stringResource(R.string.import_done),
                onClick = onDone,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** «Refeições: 84% do orçamento», in the warning colour, or the expense colour from 100%. */
@Composable
private fun BudgetRow(budget: BudgetLine, modifier: Modifier = Modifier) {
    val colors = WalTheme.colors
    Row(
        modifier.heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Symbol("savings", tint = if (budget.percent >= 100) colors.expense else colors.warning)
        Text(
            stringResource(R.string.import_budget_line, budget.categoryName, budget.percent),
            style = MaterialTheme.typography.bodyLarge.tabular(),
        )
    }
}

/** The "N lines not read" row, which opens to list each line and why it could not be read. */
@Composable
private fun InvalidRows(rows: List<InvalidRow>, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val motion = MaterialTheme.motionScheme
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = motion.defaultSpatialSpec(),
        label = "invalidChevron",
    )
    Column(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable(role = Role.Button) { expanded = !expanded }
                .semantics {
                    if (expanded) {
                        collapse { expanded = false; true }
                    } else {
                        expand { expanded = true; true }
                    }
                }
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Symbol("error", tint = WalTheme.colors.expense)
            CountText(R.plurals.import_invalid, rows.size, MaterialTheme.typography.bodyLarge, Modifier.weight(1f))
            Symbol("expand_more", modifier = Modifier.rotate(rotation), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(motion.defaultSpatialSpec()) + fadeIn(motion.defaultEffectsSpec()),
            exit = shrinkVertically(motion.fastSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
        ) {
            Column(
                Modifier.padding(start = 36.dp, top = 4.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (row in rows) {
                    Text(
                        stringResource(R.string.import_invalid_row, row.sheetRow, reasonWord(row.reason), row.raw),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun reasonWord(reason: InvalidReason): String = stringResource(
    when (reason) {
        InvalidReason.DATE -> R.string.import_reason_date
        InvalidReason.AMOUNT -> R.string.import_reason_amount
        InvalidReason.BALANCE -> R.string.import_reason_balance
    },
)

@Composable
private fun FailedContent(error: ImportError?, onPickAnother: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 8.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        CategoryAvatar(icon = "error", color = WalTheme.colors.warning, size = 64.dp)
        Text(
            stringResource(error.message()),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        PrimaryButton(
            text = stringResource(R.string.import_pick_another),
            onClick = onPickAnother,
            icon = "folder_open",
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** The message for [this] error; null is an unexpected failure. */
private fun ImportError?.message(): Int = when (this) {
    null -> R.string.import_error_unexpected
    ImportError.NOT_SPREADSHEET -> R.string.import_error_not_spreadsheet
    ImportError.UNKNOWN_FORMAT -> R.string.import_error_unknown_format
    ImportError.EMPTY -> R.string.import_error_empty
    ImportError.NOTHING_READABLE -> R.string.import_error_nothing_readable
}

/**
 * A plural text whose number counts up from zero with the effects spring. Accessibility services
 * and tests read the final text straight away.
 */
@Composable
private fun CountText(
    @PluralsRes text: Int,
    count: Int,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    val spec = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    val animated = remember { Animatable(0f) }
    LaunchedEffect(count) { animated.animateTo(count.toFloat(), spec) }
    val shown = animated.value.roundToInt()
    val final = pluralStringResource(text, count, count)
    Text(
        pluralStringResource(text, shown, shown),
        style = style.tabular(),
        modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(final) },
    )
}

/**
 * Hosts the import flow over the whole app: every file that arrives on [incoming] (Open with,
 * Share or the picker) is taken off the bus and imported, and the sheet shows the outcome.
 * [onClassify] opens the uncategorized movements; the sheet is closed afterwards.
 *
 * Files are taken only while the screen is started, so a window in the background never takes
 * a file the user would not see; it waits on the bus for the visible one (or for this one to
 * come back). [IncomingFiles.take] hands each file to one taker only.
 */
@Composable
fun ImportFlow(
    incoming: IncomingFiles,
    onClassify: () -> Unit,
    viewModel: ImportViewModel = hiltViewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(incoming, viewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            incoming.files.filterNotNull().collect {
                incoming.take()?.let(viewModel::import)
            }
        }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val pickAnother = rememberXlsxPicker()
    ImportSheet(
        state = state,
        onClassify = {
            onClassify()
            viewModel.dismiss()
        },
        onPickAnother = pickAnother,
        onDismiss = viewModel::dismiss,
    )
}
