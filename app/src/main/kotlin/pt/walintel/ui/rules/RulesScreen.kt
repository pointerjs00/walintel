package pt.walintel.ui.rules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.db.CategoryEntity
import pt.walintel.data.db.RuleEntity
import pt.walintel.ui.categories.FloatingButtonSpace
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.components.ConnectedChoice
import pt.walintel.ui.components.EmptyState
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.components.connectedRowShape
import pt.walintel.ui.components.entrance
import pt.walintel.ui.components.rememberFirstScreenfulStagger
import pt.walintel.ui.navigation.ScreenHeader
import pt.walintel.ui.settings.SharedTitles
import pt.walintel.ui.theme.WalTheme

@Composable
fun RulesDestination(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    viewModel: RulesViewModel = hiltViewModel(),
    editRuleId: Long? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    RulesScreen(
        state = state,
        contentPadding = contentPadding,
        onBack = onBack,
        onSave = { viewModel.save(it) },
        onDelete = { viewModel.delete(it) },
        editRuleId = editRuleId,
    )
}

private const val EDITOR_CLOSED = -1L
private const val EDITOR_NEW = 0L

/**
 * Every rule as «TEXTO → categoria», with how many movements it matches and where it came from.
 * With [editRuleId] it opens with that rule's editor (none if the rule no longer exists).
 */
@Composable
fun RulesScreen(
    state: RulesUiState,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onSave: (RuleDraft) -> Unit,
    onDelete: (Long) -> Unit,
    modifier: Modifier = Modifier,
    editRuleId: Long? = null,
) {
    var editor by rememberSaveable { mutableLongStateOf(editRuleId ?: EDITOR_CLOSED) }
    val direction = LocalLayoutDirection.current
    val stagger = rememberFirstScreenfulStagger()

    val bottom = contentPadding.calculateBottomPadding()
    Box(
        modifier
            .fillMaxSize()
            .padding(
                start = contentPadding.calculateStartPadding(direction),
                end = contentPadding.calculateEndPadding(direction),
                top = contentPadding.calculateTopPadding(),
            ),
    ) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader(stringResource(R.string.rules_title), onBack, sharedKey = SharedTitles.RULES)
            when {
                !state.loaded -> Unit
                state.rows.isEmpty() -> Box(
                    Modifier.weight(1f).fillMaxWidth().padding(bottom = bottom + FloatingButtonSpace),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyState(
                        icon = "rule",
                        title = stringResource(R.string.rules_empty_title),
                        text = stringResource(R.string.rules_empty_text),
                    )
                }
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottom + FloatingButtonSpace),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    itemsIndexed(state.rows, key = { _, it -> it.rule.id }) { index, row ->
                        RuleRowItem(
                            row,
                            position = index,
                            count = state.rows.size,
                            onClick = { editor = row.rule.id },
                            modifier = Modifier.animateItem(
                                fadeInSpec = null,
                                placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                            ).entrance(stagger(index)),
                        )
                    }
                }
            }
        }
        if (state.loaded && state.categories.isNotEmpty()) {
            PrimaryButton(
                text = stringResource(R.string.rules_new),
                onClick = { editor = EDITOR_NEW },
                icon = "add",
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bottom + 16.dp),
            )
        }
    }

    val editing = state.rows.firstOrNull { it.rule.id == editor }?.rule
    // A rule asked for by id that is gone opens nothing (not a new rule).
    if (editor != EDITOR_CLOSED && state.loaded && (editor == EDITOR_NEW || editing != null)) {
        RuleEditor(
            initial = editing?.let { RuleDraft(it.id, it.text, it.field, it.categoryId, it.kind) }
                ?: RuleDraft(categoryId = state.categories.firstOrNull { it.type == CategoryType.EXPENSE }?.id),
            categories = state.categories,
            existing = state.rows.map { it.rule },
            onSave = onSave,
            onDelete = editing?.let { { onDelete(it.id) } },
            onDismiss = { editor = EDITOR_CLOSED },
        )
    }
}

@Composable
private fun RuleRowItem(row: RuleRow, position: Int, count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = WalTheme.colors.categories
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        shape = connectedRowShape(position, count),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CategoryAvatar(row.category.icon, palette[row.category.colorIndex.mod(palette.size)], size = 36.dp)
            Column(Modifier.weight(1f)) {
                Text(ruleTitle(row), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(
                        R.string.rules_row_detail,
                        pluralStringResource(R.plurals.count_movements, row.matches, row.matches),
                        stringResource(row.rule.origin.label),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** «TEXTO → categoria», «TEXTO (Tipo) → categoria», or «Tipo → categoria» for a kind-only rule. */
@Composable
private fun ruleTitle(row: RuleRow): String {
    val rule = row.rule
    val kind = rule.kind?.let { stringResource(it.label) }
    return when {
        kind == null -> stringResource(R.string.rules_row_title, rule.text, row.category.name)
        rule.text.isEmpty() -> stringResource(R.string.rules_row_title, kind, row.category.name)
        else -> stringResource(R.string.rules_row_title_kind, rule.text, kind, row.category.name)
    }
}

internal val TransactionKind.label: Int
    get() = when (this) {
        TransactionKind.PURCHASE -> R.string.kind_purchase
        TransactionKind.TRANSFER_IN -> R.string.kind_transfer_in
        TransactionKind.TRANSFER_OUT -> R.string.kind_transfer_out
        TransactionKind.SALARY -> R.string.kind_salary
        TransactionKind.DIRECT_DEBIT -> R.string.kind_direct_debit
        TransactionKind.WITHDRAWAL -> R.string.kind_withdrawal
        TransactionKind.REFUND -> R.string.kind_refund
        TransactionKind.FEE -> R.string.kind_fee
        TransactionKind.OTHER -> R.string.kind_other
        TransactionKind.MEAL_CARD_LOAD -> R.string.kind_meal_card_load
    }

private val RuleOrigin.label: Int
    get() = when (this) {
        RuleOrigin.DEFAULT -> R.string.rules_origin_default
        RuleOrigin.LEARNED -> R.string.rules_origin_learned
        RuleOrigin.MANUAL -> R.string.rules_origin_manual
    }

private val RuleField.label: Int
    get() = when (this) {
        RuleField.MERCHANT -> R.string.rules_field_merchant
        RuleField.COUNTERPARTY -> R.string.rules_field_counterparty
        RuleField.DESCRIPTION -> R.string.rules_field_description
    }

/**
 * Creates or edits a rule: its text, the field it looks in and the category it gives. A rule
 * with a kind shows it as a chip that can be removed (then the text is required); it is never
 * kept hidden. Same text, field and kind as another rule is refused inline.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RuleEditor(
    initial: RuleDraft,
    categories: List<CategoryEntity>,
    existing: List<RuleEntity>,
    onSave: (RuleDraft) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val hideThen: (() -> Unit) -> Unit = { action ->
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            action()
            onDismiss()
        }
    }
    val text = rememberTextFieldState(initial.text)
    var field by rememberSaveable { mutableStateOf(initial.field) }
    var categoryId by rememberSaveable { mutableStateOf(initial.categoryId) }
    var kind by rememberSaveable { mutableStateOf(initial.kind) }
    val draft = RuleDraft(initial.id, text.text.toString(), field, categoryId, kind)
    val duplicate = draft.duplicates(existing)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        // Outside the scrolling column, so Gravar stays in reach and its glow is not clipped.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
        ) {
            Text(
                stringResource(if (initial.id == null) R.string.rules_new else R.string.rules_edit),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            PrimaryButton(
                text = stringResource(R.string.action_save),
                onClick = { hideThen { onSave(draft) } },
                enabled = draft.isComplete && !duplicate,
            )
        }
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            kind?.let { current -> KindChip(current, onClear = { kind = null }) }
            OutlinedTextField(
                state = text,
                label = { Text(stringResource(if (kind == null) R.string.rules_text else R.string.rules_text_optional)) },
                placeholder = { Text(stringResource(R.string.rules_text_hint)) },
                isError = duplicate,
                supportingText = {
                    Text(stringResource(if (duplicate) R.string.rules_error_duplicate else R.string.rules_text_help))
                },
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.rules_field),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ConnectedChoice(
                    options = RuleField.entries,
                    selected = field,
                    onSelect = { field = it },
                    label = { stringResource(it.label) },
                )
            }
            CategoryDropdown(categories, categoryId, onPick = { categoryId = it })
            if (onDelete != null) {
                TextButton(onClick = { hideThen(onDelete) }) {
                    Symbol("delete", tint = MaterialTheme.colorScheme.error, size = 20.dp)
                    Text(
                        stringResource(R.string.rules_delete),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}

/** The rule's kind, read-only, with × to remove it. */
@Composable
private fun KindChip(kind: TransactionKind, onClear: () -> Unit) {
    val label = stringResource(kind.label)
    val clear = stringResource(R.string.rules_kind_clear, label)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.rules_kind),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        InputChip(
            selected = true,
            onClick = onClear,
            label = { Text(label) },
            trailingIcon = { Symbol("close", size = InputChipDefaults.IconSize) },
            modifier = Modifier.semantics { contentDescription = clear },
        )
        Text(
            stringResource(R.string.rules_kind_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryDropdown(categories: List<CategoryEntity>, selectedId: Long?, onPick: (Long) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val palette = WalTheme.colors.categories
    val selected = categories.firstOrNull { it.id == selectedId }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected?.name ?: "",
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(stringResource(R.string.rules_category)) },
            placeholder = { Text(stringResource(R.string.rules_pick_category)) },
            leadingIcon = selected?.let {
                { CategoryAvatar(it.icon, palette[it.colorIndex.mod(palette.size)], size = 28.dp) }
            },
            trailingIcon = { Symbol(if (expanded) "arrow_drop_up" else "arrow_drop_down") },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            categories.forEach { category ->
                DropdownMenuItem(
                    text = { Text(category.name) },
                    leadingIcon = {
                        CategoryAvatar(category.icon, palette[category.colorIndex.mod(palette.size)], size = 28.dp)
                    },
                    trailingIcon = if (category.id == selectedId) {
                        { Symbol("check", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp)) }
                    } else {
                        null
                    },
                    onClick = {
                        onPick(category.id)
                        expanded = false
                    },
                )
            }
        }
    }
}
