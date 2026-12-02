package pt.walintel.ui.transactions

import android.content.res.Resources
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.data.db.CategoryEntity
import pt.walintel.ui.categories.CategoryDraft
import pt.walintel.ui.categories.CategoryEditor
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.theme.WalTheme

/**
 * Takes the place of the Movements title while movements are selected: ✕ ([onClose]), how many
 * are selected, «Selecionar tudo» ([onSelectAll], the movements the list shows now) and
 * «Categorizar» ([onCategorize]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionBar(count: Int, onClose: () -> Unit, onSelectAll: () -> Unit, onCategorize: () -> Unit, modifier: Modifier = Modifier) {
    val close = stringResource(R.string.selection_close)
    val selectAll = stringResource(R.string.selection_select_all)
    Row(
        modifier.fillMaxWidth().height(64.dp).padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose, modifier = Modifier.semantics { contentDescription = close }) { Symbol("close") }
        Text(
            pluralStringResource(R.plurals.selection_count, count, count),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 4.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        // An icon alone: the tooltip names it on long press (and hover).
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
            tooltip = { PlainTooltip { Text(selectAll) } },
            state = rememberTooltipState(),
        ) {
            IconButton(onClick = onSelectAll, modifier = Modifier.semantics { contentDescription = selectAll }) {
                Symbol("select_all")
            }
        }
        // Text only: with an icon the count no longer fits at 400dp.
        Button(onClick = onCategorize, modifier = Modifier.padding(start = 4.dp)) {
            Text(stringResource(R.string.selection_categorize))
        }
    }
}

/**
 * The rest of categorizing a selection in [viewModel]: the category picker (with «Nova»), the rule
 * question and, once written, a snackbar in [snackbar] (see [bulkMessage]). When something changed
 * (a movement or a rule) there is also a confirm vibration and «Desfazer».
 */
@Composable
fun BulkCategorize(viewModel: TransactionsViewModel, categories: List<CategoryEntity>, snackbar: SnackbarHostState) {
    val bulk by viewModel.bulk.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    val resources = LocalResources.current
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is TransactionsEvent.Categorized -> {
                    val ruleLearned = event.undo.rule != null
                    val changed = event.count > 0 || ruleLearned
                    if (changed) haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                    val message = bulkMessage(resources, event.count, event.linkedSkipped, ruleLearned) ?: return@collect
                    val undo = if (changed) resources.getString(R.string.action_undo) else null
                    launch {
                        val result = snackbar.showSnackbar(message, actionLabel = undo, duration = SnackbarDuration.Long)
                        if (result == SnackbarResult.ActionPerformed) viewModel.undo(event.undo)
                    }
                }
            }
        }
    }
    var creating by rememberSaveable { mutableStateOf(false) }
    if (bulk.picking) {
        CategoryPickerSheet(
            categories = categories,
            selectedId = null,
            onPick = viewModel::pickForSelection,
            onNew = {
                viewModel.closeBulkPicker()
                creating = true
            },
            onDismiss = viewModel::closeBulkPicker,
        )
    }
    if (creating) {
        CategoryEditor(
            initial = CategoryDraft(colorIndex = categories.size % WalTheme.colors.categories.size),
            existing = categories,
            onSave = viewModel::createCategoryForSelection,
            onDismiss = { creating = false },
        )
    }
    bulk.question?.let { question ->
        RuleQuestionDialog(
            suggestion = question.suggestion,
            categoryName = question.categoryName,
            similar = question.similar,
            onlyLabel = stringResource(R.string.rule_question_only_these),
            onAlways = { viewModel.answerBulk(always = true) },
            onOnly = { viewModel.answerBulk(always = false) },
            onDismiss = viewModel::dismissBulkQuestion,
        )
    }
}

/**
 * What a bulk categorization says: how many movements changed ([count]) and how many linked
 * credits stayed with their expense; only the rule, when nothing else happened. Null with nothing
 * to say.
 */
internal fun bulkMessage(resources: Resources, count: Int, linkedSkipped: Int, ruleLearned: Boolean): String? {
    val changed = when {
        count > 0 -> resources.getQuantityString(R.plurals.selection_categorized, count, count)
        ruleLearned -> resources.getString(R.string.selection_rule_saved)
        else -> null
    }
    val skipped = if (linkedSkipped > 0) {
        resources.getQuantityString(R.plurals.selection_linked_skipped, linkedSkipped, linkedSkipped)
    } else {
        null
    }
    return if (changed != null && skipped != null) {
        resources.getString(R.string.selection_two_messages, changed, skipped)
    } else {
        changed ?: skipped
    }
}
