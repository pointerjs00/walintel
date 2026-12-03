package pt.walintel.ui.transactions

import android.content.res.Resources
import androidx.compose.foundation.layout.PaddingValues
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
import pt.walintel.data.db.PersonEntity
import pt.walintel.ui.categories.CategoryDraft
import pt.walintel.ui.categories.CategoryEditor
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.theme.WalTheme

/**
 * Takes the place of the Movements title while movements are selected: ✕ ([onClose]), how many
 * are selected, «Selecionar tudo» ([onSelectAll], the movements the list shows now), «É de…»
 * ([onAssign]) and «Categorizar» ([onCategorize]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionBar(
    count: Int,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onCategorize: () -> Unit,
    modifier: Modifier = Modifier,
    onAssign: () -> Unit = {},
) {
    val close = stringResource(R.string.selection_close)
    val selectAll = stringResource(R.string.selection_select_all)
    val assign = stringResource(R.string.selection_assign)
    Row(
        modifier.fillMaxWidth().height(64.dp).padding(start = 4.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose, modifier = Modifier.semantics { contentDescription = close }) { Symbol("close") }
        Text(
            pluralStringResource(R.plurals.selection_count, count, count),
            style = MaterialTheme.typography.titleSmall,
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
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
            tooltip = { PlainTooltip { Text(assign) } },
            state = rememberTooltipState(),
        ) {
            IconButton(onClick = onAssign, modifier = Modifier.semantics { contentDescription = assign }) {
                Symbol("person_add")
            }
        }
        // Text only: with an icon the count no longer fits at 400dp.
        Button(onClick = onCategorize, contentPadding = PaddingValues(horizontal = 16.dp)) {
            Text(stringResource(R.string.selection_categorize))
        }
    }
}

/**
 * The rest of categorizing a selection in [viewModel]: the category picker (with «Nova»), the rule
 * question and, once written, a snackbar in [snackbar] (see [bulkMessage]). When something changed
 * (a movement or a rule) there is also a confirm vibration and «Desfazer». Also the person picker
 * of «É de…» (with «Nova pessoa») and its snackbar (see [assignedMessage]).
 */
@Composable
fun BulkCategorize(
    viewModel: TransactionsViewModel,
    categories: List<CategoryEntity>,
    snackbar: SnackbarHostState,
    people: List<PersonEntity> = emptyList(),
) {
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
                is TransactionsEvent.Assigned -> {
                    if (event.count > 0) haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                    val message = assignedMessage(resources, event.count, event.creditsSkipped, event.refundedSkipped) ?: return@collect
                    launch { snackbar.showSnackbar(message, duration = SnackbarDuration.Long) }
                }
            }
        }
    }
    var creatingPerson by rememberSaveable { mutableStateOf(false) }
    if (bulk.pickingPerson) {
        PersonPickerSheet(
            people = people,
            selectedId = null,
            onPick = viewModel::pickPersonForSelection,
            onNew = {
                viewModel.closePersonPicker()
                creatingPerson = true
            },
            onDismiss = viewModel::closePersonPicker,
        )
    }
    if (creatingPerson) {
        PersonNameDialog(
            onCreate = { name ->
                creatingPerson = false
                viewModel.createPersonForSelection(name)
            },
            onDismiss = { creatingPerson = false },
        )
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

/**
 * What «É de…» says: how many purchases are now someone's ([count]) and how many selected credits
 * and purchases with refunds linked were left out. Null with nothing to say.
 */
internal fun assignedMessage(resources: Resources, count: Int, creditsSkipped: Int, refundedSkipped: Int): String? {
    val assigned = if (count > 0) resources.getQuantityString(R.plurals.selection_assigned, count, count) else null
    val credits = if (creditsSkipped > 0) {
        resources.getQuantityString(R.plurals.selection_skipped_credits, creditsSkipped, creditsSkipped)
    } else {
        null
    }
    val refunded = if (refundedSkipped > 0) {
        resources.getQuantityString(R.plurals.selection_skipped_refunded, refundedSkipped, refundedSkipped)
    } else {
        null
    }
    val left = if (credits != null && refunded != null) {
        resources.getString(R.string.selection_skipped_both, credits, refunded)
    } else {
        credits ?: refunded
    }
    val total = creditsSkipped + refundedSkipped
    val skipped = left?.let { resources.getQuantityString(R.plurals.selection_skipped, total, it) }
    return if (assigned != null && skipped != null) {
        resources.getString(R.string.selection_two_messages, assigned, skipped)
    } else {
        assigned ?: skipped
    }
}
