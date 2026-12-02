package pt.walintel.ui.categories

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.walintel.R
import pt.walintel.core.rules.CategoryType
import pt.walintel.data.db.CategoryEntity
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.components.connectedRowShape
import pt.walintel.ui.components.entrance
import pt.walintel.ui.components.rememberFirstScreenfulStagger
import pt.walintel.ui.navigation.ScreenHeader
import pt.walintel.ui.settings.SharedTitles
import pt.walintel.ui.theme.WalTheme
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun CategoriesDestination(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    viewModel: CategoriesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CategoriesScreen(
        state = state,
        contentPadding = contentPadding,
        onBack = onBack,
        onSave = { viewModel.save(it) },
        onReorder = { viewModel.reorder(it) },
        onRequestDelete = { viewModel.requestDelete(it) },
        onCancelDelete = viewModel::cancelDelete,
        onConfirmDelete = { viewModel.confirmDelete() },
        onSetBudget = { id, cents -> viewModel.setBudget(id, cents) },
        onRemoveBudget = { viewModel.removeBudget(it) },
    )
}

private const val EDITOR_CLOSED = -1L
private const val EDITOR_NEW = 0L

/** The floating «Nova …» button's height plus its margins, kept clear below a list's last row. */
internal val FloatingButtonSpace = 88.dp

/**
 * The categories in three groups (Despesas, Entradas, Fora das contas). Each row opens the
 * editor; the handle on the right drags it to another place in its group. Deleting asks first,
 * saying how many movements and rules use the category. The editor of an expense category also
 * sets its monthly budget ([onSetBudget], [onRemoveBudget], by category id).
 */
@Composable
fun CategoriesScreen(
    state: CategoriesUiState,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onSave: (CategoryDraft) -> Unit,
    onReorder: (List<Long>) -> Unit,
    onRequestDelete: (CategoryEntity) -> Unit,
    onCancelDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onSetBudget: (categoryId: Long, limitCents: Long) -> Unit,
    onRemoveBudget: (categoryId: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    // EDITOR_NEW, a category id, or EDITOR_CLOSED.
    var editor by rememberSaveable { mutableLongStateOf(EDITOR_CLOSED) }
    val direction = LocalLayoutDirection.current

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
            ScreenHeader(stringResource(R.string.categories_title), onBack, sharedKey = SharedTitles.CATEGORIES)
            if (state.loaded) {
                CategoryList(
                    groups = state.groups,
                    // Room for the floating button below the last row.
                    bottomPadding = bottom + FloatingButtonSpace,
                    onOpen = { editor = it.id },
                    onReorder = onReorder,
                )
            }
        }
        if (state.loaded) {
            PrimaryButton(
                text = stringResource(R.string.categories_new),
                onClick = { editor = EDITOR_NEW },
                icon = "add",
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bottom + 16.dp),
            )
        }
    }

    if (editor != EDITOR_CLOSED && state.loaded) {
        val editing = state.categories.firstOrNull { it.id == editor }
        CategoryEditor(
            initial = editing?.toDraft() ?: CategoryDraft(colorIndex = state.categories.size % WalTheme.colors.categories.size),
            existing = state.categories,
            onSave = onSave,
            onDismiss = { editor = EDITOR_CLOSED },
            onDelete = editing?.let { { onRequestDelete(it) } },
            budgetCents = editing?.let { state.budgets[it.id] },
            onSetBudget = { cents -> editing?.let { onSetBudget(it.id, cents) } },
            onRemoveBudget = { editing?.let { onRemoveBudget(it.id) } },
        )
    }

    state.pendingDelete?.let { pending ->
        DeleteDialog(pending, onConfirm = onConfirmDelete, onDismiss = onCancelDelete)
    }
}

private fun CategoryEntity.toDraft() = CategoryDraft(id, name, icon, colorIndex, type, isBetting)

@Composable
private fun CategoryList(
    groups: List<CategoryGroup>,
    bottomPadding: Dp,
    onOpen: (CategoryEntity) -> Unit,
    onReorder: (List<Long>) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    // The order while dragging; the database's order again whenever it changes.
    var order by remember(groups) { mutableStateOf(groups.filter { it.categories.isNotEmpty() }) }
    val currentOrder by rememberUpdatedState(order)
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromId = from.key as? Long ?: return@rememberReorderableLazyListState
        val toId = to.key as? Long ?: return@rememberReorderableLazyListState
        val moved = order.move(fromId, toId) ?: return@rememberReorderableLazyListState
        order = moved
        haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }
    val drop = {
        haptic.performHapticFeedback(HapticFeedbackType.GestureEnd)
        onReorder(currentOrder.flatMap { group -> group.categories.map { it.id } })
    }
    val stagger = rememberFirstScreenfulStagger()

    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPadding + 16.dp),
    ) {
        var index = 0
        order.forEach { group ->
            val headerIndex = index++
            item(key = "header-${group.type}", contentType = "header") {
                Text(
                    stringResource(group.type.groupTitle),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(start = 16.dp, top = 16.dp, bottom = 8.dp)
                        .semantics { heading() }
                        .entrance(stagger(headerIndex)),
                )
            }
            val first = index
            itemsIndexed(group.categories, key = { _, it -> it.id }, contentType = { _, _ -> "category" }) { i, category ->
                ReorderableItem(reorderState, key = category.id) { isDragging ->
                    val elevation by animateDpAsState(
                        if (isDragging) 8.dp else 0.dp,
                        MaterialTheme.motionScheme.fastSpatialSpec(),
                        label = "dragElevation",
                    )
                    CategoryRow(
                        category = category,
                        position = i,
                        count = group.categories.size,
                        elevation = elevation,
                        onClick = { onOpen(category) },
                        onMove = { to ->
                            order.move(category.id, group.categories[to].id)?.let {
                                order = it
                                onReorder(it.flatMap { g -> g.categories.map { c -> c.id } })
                            }
                        },
                        handle = Modifier.draggableHandle(
                            onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) },
                            onDragStopped = drop,
                        ),
                        modifier = Modifier.padding(bottom = 2.dp).entrance(stagger(first + i)),
                    )
                }
            }
            index += group.categories.size
        }
    }
}

/** [this] with [fromId] moved to where [toId] is, or null when they are not in the same group. */
private fun List<CategoryGroup>.move(fromId: Long, toId: Long): List<CategoryGroup>? {
    val group = firstOrNull { g -> g.categories.any { it.id == fromId } } ?: return null
    val to = group.categories.indexOfFirst { it.id == toId }
    if (to < 0) return null
    val from = group.categories.indexOfFirst { it.id == fromId }
    val moved = group.categories.toMutableList().apply { add(to, removeAt(from)) }
    return map { if (it === group) it.copy(categories = moved) else it }
}

internal val CategoryType.groupTitle: Int
    get() = when (this) {
        CategoryType.EXPENSE -> R.string.categories_group_expense
        CategoryType.INCOME -> R.string.categories_group_income
        CategoryType.NEUTRAL -> R.string.categories_group_neutral
    }

@Composable
private fun CategoryRow(
    category: CategoryEntity,
    position: Int,
    count: Int,
    elevation: Dp,
    onClick: () -> Unit,
    onMove: (to: Int) -> Unit,
    modifier: Modifier = Modifier,
    // The drag handle's modifier (from the reorderable item scope); after [modifier] for lint.
    handle: Modifier,
) {
    val palette = WalTheme.colors.categories
    val up = stringResource(R.string.categories_move_up)
    val down = stringResource(R.string.categories_move_down)
    val reorder = stringResource(R.string.categories_reorder, category.name)
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                customActions = buildList {
                    if (position > 0) add(CustomAccessibilityAction(up) { onMove(position - 1); true })
                    if (position < count - 1) add(CustomAccessibilityAction(down) { onMove(position + 1); true })
                }
            },
        shape = connectedRowShape(position, count),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = elevation,
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CategoryAvatar(category.icon, palette[category.colorIndex.mod(palette.size)])
            Column(Modifier.weight(1f)) {
                Text(category.name, style = MaterialTheme.typography.bodyLarge)
                if (category.isBetting) {
                    Text(
                        stringResource(R.string.categories_betting_badge),
                        style = MaterialTheme.typography.bodySmall,
                        color = WalTheme.colors.warning,
                    )
                }
            }
            // Not clickable: it only starts a drag. Screen readers move rows with the row's actions.
            Box(
                Modifier.size(48.dp).then(handle).semantics { contentDescription = reorder },
                contentAlignment = Alignment.Center,
            ) {
                Symbol("drag_indicator", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DeleteDialog(pending: PendingDelete, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val usage = pending.usage
    val text = if (usage.transactions == 0 && usage.rules == 0) {
        stringResource(R.string.categories_delete_unused)
    } else {
        stringResource(
            R.string.categories_delete_text,
            pluralStringResource(R.plurals.count_movements, usage.transactions, usage.transactions),
            pluralStringResource(R.plurals.count_rules, usage.rules, usage.rules),
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Symbol("delete", tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringResource(R.string.categories_delete_title, pending.category.name)) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
