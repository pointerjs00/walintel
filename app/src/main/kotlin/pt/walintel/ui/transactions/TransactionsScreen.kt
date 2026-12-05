package pt.walintel.ui.transactions

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.core.format.formatMonthYear
import pt.walintel.core.format.formatRelativeDay
import pt.walintel.core.statement.Account
import pt.walintel.data.Direction
import pt.walintel.data.TransactionFilter
import pt.walintel.data.db.CategoryEntity
import pt.walintel.platform.rememberXlsxPicker
import pt.walintel.ui.components.AmountText
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.components.EmptyState
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.components.entrance
import pt.walintel.ui.components.label
import pt.walintel.ui.components.rememberFirstScreenfulStagger
import pt.walintel.ui.components.symbol
import pt.walintel.ui.theme.WalTheme
import java.time.LocalDate
import java.time.YearMonth

/**
 * The movements tab, wired to its view model. The view model is created per back-stack entry
 * (the shell's ViewModelStore entry decorator) through Hilt assisted injection, so each
 * [TransactionsRoute][pt.walintel.ui.navigation.TransactionsRoute] opens with its own [filter].
 * With a [focusDay] the list opens scrolled to that day; with [openDetail], the detail of that movement opens.
 * A movement's detail opens a rule's editor with [onOpenRule] and its shop's movements with
 * [onSeeMerchant] (the shop's name).
 */
@Composable
fun TransactionsDestination(
    filter: TransactionFilter,
    contentPadding: PaddingValues,
    viewModel: TransactionsViewModel = hiltViewModel<TransactionsViewModel, TransactionsViewModel.Factory>(
        creationCallback = { factory -> factory.create(filter) },
    ),
    detailViewModel: DetailViewModel = hiltViewModel(),
    focusDay: LocalDate? = null,
    openDetail: Long? = null,
    onOpenRule: (Long) -> Unit = {},
    onSeeMerchant: (String) -> Unit = {},
) {
    // The detail of [openDetail] opens once: not again after closing it or coming back.
    var detailPending by rememberSaveable { mutableStateOf(openDetail != null) }
    LaunchedEffect(openDetail) {
        if (openDetail != null && detailPending) {
            detailPending = false
            detailViewModel.open(openDetail)
        }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    val import = rememberXlsxPicker()
    // The snackbar belongs to this screen (it reports what categorizing here changed), so its
    // host is here too, lifted above the bar by the bottom content padding.
    val snackbar = remember { SnackbarHostState() }
    Box(Modifier.fillMaxSize()) {
        TransactionsScreen(
            state = state,
            contentPadding = contentPadding,
            onQueryChange = viewModel::setQuery,
            onToggleUncategorized = viewModel::toggleUncategorized,
            onCategory = viewModel::setCategory,
            onMonth = viewModel::setMonth,
            onDirection = viewModel::setDirection,
            onAccount = viewModel::setAccount,
            onClearPerson = viewModel::clearPerson,
            onDeletePerson = viewModel::deletePerson,
            onClearFilters = viewModel::clearFilters,
            onClearToLink = viewModel::clearToLink,
            onImport = import,
            onOpen = detailViewModel::open,
            selection = selection,
            onStartSelection = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                viewModel.startSelection(it)
            },
            onToggleSelection = viewModel::toggle,
            onSelectAll = viewModel::selectAllVisible,
            onClearSelection = viewModel::clearSelection,
            onCategorizeSelection = viewModel::categorizeSelection,
            onAssignSelection = viewModel::assignSelection,
            focusDay = focusDay,
        )
        SnackbarHost(
            snackbar,
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = contentPadding.calculateBottomPadding()),
        )
    }
    TransactionDetail(detailViewModel, snackbar, onOpenRule = onOpenRule, onSeeMerchant = onSeeMerchant)
    BulkCategorize(viewModel, state.categories, snackbar, state.people)
}

private enum class Picker { CATEGORY, MONTH, ACCOUNT }

/**
 * The movements list: search, filter chips and the movements grouped by day under sticky headers.
 * [contentPadding] (system bars and the navigation bar) is applied inside the list, so the last
 * row ends above the bar. Each day's rows sit in one rounded card under its header.
 *
 * With a person in the filter, [PersonHeader] sits over the list: where the user stands with
 * them, and their menu ([onDeletePerson]).
 *
 * A long press on a movement starts selecting ([onStartSelection]); while [selection] is not
 * empty a tap selects or deselects ([onToggleSelection]), the [SelectionBar] takes the title's
 * place, and back leaves selection mode ([onClearSelection]).
 *
 * With a [focusDay], the first list that has movements scrolls once so that day's header (or, on
 * a day without movements, the next older day's) is at the top.
 */
@Composable
fun TransactionsScreen(
    state: TransactionsUiState,
    contentPadding: PaddingValues,
    onQueryChange: (String) -> Unit,
    onToggleUncategorized: () -> Unit,
    onCategory: (Long?) -> Unit,
    onMonth: (YearMonth?) -> Unit,
    onDirection: (Direction?) -> Unit,
    onClearFilters: () -> Unit,
    onImport: () -> Unit,
    onOpen: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onClearToLink: () -> Unit = {},
    onAccount: (Account?) -> Unit = {},
    selection: Set<Long> = emptySet(),
    onStartSelection: (Long) -> Unit = {},
    onToggleSelection: (Long) -> Unit = {},
    onSelectAll: () -> Unit = {},
    onClearSelection: () -> Unit = {},
    onCategorizeSelection: () -> Unit = {},
    onAssignSelection: () -> Unit = {},
    onClearPerson: () -> Unit = {},
    onDeletePerson: () -> Unit = {},
    focusDay: LocalDate? = null,
) {
    val selecting = selection.isNotEmpty()
    // Scrolled to the day only once: not again after a filter change or coming back.
    var focusPending by rememberSaveable { mutableStateOf(focusDay != null) }
    // Only while selecting, so back otherwise still leaves the screen.
    BackHandler(enabled = selecting, onBack = onClearSelection)
    val query = rememberTextFieldState(state.filter.text)
    val currentOnQueryChange by rememberUpdatedState(onQueryChange)
    LaunchedEffect(query) {
        snapshotFlow { query.text.toString() }.collect { currentOnQueryChange(it) }
    }
    val clearAll = {
        query.clearText()
        onClearFilters()
    }
    var picker by rememberSaveable { mutableStateOf<Picker?>(null) }
    val direction = LocalLayoutDirection.current
    val start = contentPadding.calculateStartPadding(direction)
    val end = contentPadding.calculateEndPadding(direction)

    Column(modifier.fillMaxSize().padding(start = start, end = end)) {
        // With nothing imported there is nothing to search or filter: the empty state's button
        // is the only way forward.
        val noData = state.loaded && !state.hasData
        Column(Modifier.padding(top = contentPadding.calculateTopPadding())) {
            // The last count stays on the bar while it fades out.
            var shownCount by remember { mutableIntStateOf(1) }
            if (selecting) shownCount = selection.size
            val motion = MaterialTheme.motionScheme
            AnimatedContent(
                targetState = selecting,
                transitionSpec = {
                    fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec())
                },
                label = "titleOrSelection",
            ) { showSelection ->
                if (showSelection) {
                    SelectionBar(
                        count = shownCount,
                        onClose = onClearSelection,
                        onSelectAll = onSelectAll,
                        onCategorize = onCategorizeSelection,
                        onAssign = onAssignSelection,
                    )
                } else {
                    TitleRow(onImport = onImport, showImport = !noData)
                }
            }
            if (!noData) {
                SearchField(query)
                FilterChips(
                    state = state,
                    onToggleUncategorized = onToggleUncategorized,
                    onPick = { picker = it },
                    onDirection = onDirection,
                    onAccount = onAccount,
                    onClearFilters = clearAll,
                    onClearToLink = onClearToLink,
                    onClearPerson = onClearPerson,
                )
                state.person?.let { PersonHeader(it, onDeletePerson) }
            }
        }
        val bottom = contentPadding.calculateBottomPadding()
        when {
            !state.loaded -> Unit
            state.groups.isEmpty() -> Box(
                Modifier.weight(1f).fillMaxWidth().padding(bottom = bottom),
                contentAlignment = Alignment.Center,
            ) {
                if (state.hasData) {
                    EmptyState(
                        icon = "search_off",
                        title = stringResource(R.string.transactions_no_results_title),
                        text = stringResource(R.string.transactions_no_results_text),
                    ) {
                        PrimaryButton(stringResource(R.string.transactions_clear_filters), onClick = clearAll, icon = "filter_alt_off")
                    }
                } else {
                    EmptyState(
                        icon = "receipt_long",
                        title = stringResource(R.string.transactions_empty_title),
                        text = stringResource(R.string.transactions_empty_text),
                    ) {
                        PrimaryButton(stringResource(R.string.action_import), onClick = onImport, icon = "add")
                    }
                }
            }
            else -> MovementList(
                state = state,
                selection = selection,
                onClick = { id -> if (selecting) onToggleSelection(id) else onOpen(id) },
                onLongClick = onStartSelection,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = bottom + 16.dp),
                focusDay = focusDay.takeIf { focusPending },
                onFocused = { focusPending = false },
            )
        }
    }

    when (picker) {
        Picker.CATEGORY -> CategoryPicker(
            categories = state.categories,
            selected = state.filter.categoryId,
            onPick = onCategory,
            onDismiss = { picker = null },
        )
        Picker.MONTH -> MonthPicker(
            months = state.months,
            selected = state.filter.month,
            onPick = onMonth,
            onDismiss = { picker = null },
        )
        Picker.ACCOUNT -> AccountPicker(
            selected = state.filter.account,
            onPick = onAccount,
            onDismiss = { picker = null },
        )
        null -> Unit
    }
}

@Composable
private fun TitleRow(onImport: () -> Unit, showImport: Boolean) {
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.nav_transactions),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.weight(1f),
        )
        if (showImport) {
            val importLabel = stringResource(R.string.transactions_import_statement)
            IconButton(onClick = onImport, modifier = Modifier.semantics { contentDescription = importLabel }) {
                Symbol("upload_file")
            }
        }
    }
}

@Composable
private fun SearchField(query: TextFieldState) {
    val clear = stringResource(R.string.transactions_clear_search)
    val focus = LocalFocusManager.current
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    TextField(
        state = query,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        placeholder = { Text(stringResource(R.string.transactions_search_hint)) },
        leadingIcon = { Symbol("search") },
        trailingIcon = if (query.text.isNotEmpty()) {
            {
                IconButton(
                    onClick = { query.clearText() },
                    modifier = Modifier.semantics { contentDescription = clear },
                ) { Symbol("close") }
            }
        } else {
            null
        },
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        // The list already follows the text; the keyboard's search key just closes it.
        onKeyboardAction = { focus.clearFocus() },
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = container,
            unfocusedContainerColor = container,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

@Composable
private fun FilterChips(
    state: TransactionsUiState,
    onToggleUncategorized: () -> Unit,
    onPick: (Picker) -> Unit,
    onDirection: (Direction?) -> Unit,
    onAccount: (Account?) -> Unit,
    onClearFilters: () -> Unit,
    onClearToLink: () -> Unit,
    onClearPerson: () -> Unit,
) {
    val filter = state.filter
    val motion = MaterialTheme.motionScheme
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (filter.isActive) {
            item(key = "clear") {
                // An action, not a toggle.
                AssistChip(
                    onClick = onClearFilters,
                    label = { Text(stringResource(R.string.transactions_clear_filters)) },
                    leadingIcon = { Symbol("filter_alt_off", size = AssistChipDefaults.IconSize) },
                    modifier = Modifier.animateItem(
                        fadeInSpec = motion.defaultEffectsSpec(),
                        placementSpec = motion.defaultSpatialSpec(),
                        fadeOutSpec = motion.fastEffectsSpec(),
                    ),
                )
            }
        }
        if (filter.isToLink) {
            item(key = "toLink") {
                // From Análise: no salaries, nothing linked yet. Tapping it takes it off.
                InputChip(
                    selected = true,
                    onClick = onClearToLink,
                    label = { Text(stringResource(R.string.transactions_filter_to_link)) },
                    trailingIcon = { Symbol("close", size = InputChipDefaults.IconSize) },
                    modifier = Modifier.animateItem(
                        fadeInSpec = motion.defaultEffectsSpec(),
                        placementSpec = motion.defaultSpatialSpec(),
                        fadeOutSpec = motion.fastEffectsSpec(),
                    ),
                )
            }
        }
        val person = filter.personId?.let { id -> state.people.firstOrNull { it.id == id } }
        if (person != null) {
            item(key = "person") {
                // From Análise's «Acertos»: one person's movements. Tapping it takes it off.
                InputChip(
                    selected = true,
                    onClick = onClearPerson,
                    label = { Text(stringResource(R.string.transactions_filter_person, person.name)) },
                    trailingIcon = { Symbol("close", size = InputChipDefaults.IconSize) },
                    modifier = Modifier.animateItem(
                        fadeInSpec = motion.defaultEffectsSpec(),
                        placementSpec = motion.defaultSpatialSpec(),
                        fadeOutSpec = motion.fastEffectsSpec(),
                    ),
                )
            }
        }
        item(key = "uncategorized") {
            Chip(
                label = pluralStringResource(
                    R.plurals.transactions_filter_uncategorized,
                    state.uncategorizedCount,
                    state.uncategorizedCount,
                ),
                selected = filter.uncategorizedOnly,
                onClick = onToggleUncategorized,
                modifier = Modifier.animateItem(fadeInSpec = null, placementSpec = motion.defaultSpatialSpec(), fadeOutSpec = null),
            )
        }
        item(key = "category") {
            val category = state.categories.firstOrNull { it.id == filter.categoryId }
            Chip(
                label = category?.name ?: stringResource(R.string.transactions_filter_category),
                selected = filter.categoryId != null,
                onClick = { onPick(Picker.CATEGORY) },
                dropdown = true,
                modifier = Modifier.animateItem(fadeInSpec = null, placementSpec = motion.defaultSpatialSpec(), fadeOutSpec = null),
            )
        }
        item(key = "month") {
            Chip(
                label = filter.month?.let(::formatMonthYear) ?: stringResource(R.string.transactions_filter_month),
                selected = filter.month != null,
                onClick = { onPick(Picker.MONTH) },
                dropdown = true,
                modifier = Modifier.animateItem(fadeInSpec = null, placementSpec = motion.defaultSpatialSpec(), fadeOutSpec = null),
            )
        }
        item(key = "account") {
            // In place, where it was picked: «Conta» opens the choice; with one account chosen it
            // becomes a chip that takes itself off (back to both).
            Crossfade(
                targetState = filter.account,
                animationSpec = motion.defaultEffectsSpec(),
                modifier = Modifier.animateItem(fadeInSpec = null, placementSpec = motion.defaultSpatialSpec(), fadeOutSpec = null),
                label = "accountChip",
            ) { account ->
                if (account == null) {
                    Chip(
                        label = stringResource(R.string.transactions_filter_account),
                        selected = false,
                        onClick = { onPick(Picker.ACCOUNT) },
                        dropdown = true,
                    )
                } else {
                    InputChip(
                        selected = true,
                        onClick = { onAccount(null) },
                        label = { Text(stringResource(account.label)) },
                        leadingIcon = { Symbol(account.symbol, size = InputChipDefaults.IconSize) },
                        trailingIcon = { Symbol("close", size = InputChipDefaults.IconSize) },
                    )
                }
            }
        }
        item(key = "in") {
            Chip(
                label = stringResource(R.string.transactions_filter_in),
                selected = filter.direction == Direction.IN,
                onClick = { onDirection(if (filter.direction == Direction.IN) null else Direction.IN) },
                modifier = Modifier.animateItem(fadeInSpec = null, placementSpec = motion.defaultSpatialSpec(), fadeOutSpec = null),
            )
        }
        item(key = "out") {
            Chip(
                label = stringResource(R.string.transactions_filter_out),
                selected = filter.direction == Direction.OUT,
                onClick = { onDirection(if (filter.direction == Direction.OUT) null else Direction.OUT) },
                modifier = Modifier.animateItem(fadeInSpec = null, placementSpec = motion.defaultSpatialSpec(), fadeOutSpec = null),
            )
        }
    }
}

@Composable
private fun Chip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dropdown: Boolean = false,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = modifier,
        leadingIcon = if (selected) {
            { Symbol("check", size = FilterChipDefaults.IconSize) }
        } else {
            null
        },
        trailingIcon = if (dropdown) {
            { Symbol("arrow_drop_down", size = FilterChipDefaults.IconSize) }
        } else {
            null
        },
    )
}

@Composable
private fun MovementList(
    state: TransactionsUiState,
    selection: Set<Long>,
    onClick: (Long) -> Unit,
    onLongClick: (Long) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
    focusDay: LocalDate?,
    onFocused: () -> Unit,
) {
    // Each filter gets its own list: its results start at the top and cascade in, and coming back
    // to the screen (same filter) restores the position without replaying anything.
    key(state.filter) {
        val listState = rememberLazyListState()
        // Only the rows of the first screenful cascade; rows revealed by scrolling fade in at once.
        val stagger = rememberFirstScreenfulStagger()
        if (focusDay != null) {
            LaunchedEffect(state.groups) {
                // Newest first: the asked day, or the first older one with movements.
                val group = state.groups.indexOfFirst { it.day <= focusDay }
                if (group >= 0) {
                    // Each day before it takes its header plus its rows.
                    listState.scrollToItem(state.groups.take(group).sumOf { it.items.size + 1 })
                }
                onFocused()
            }
        }
        LazyColumn(modifier.fillMaxWidth(), state = listState, contentPadding = contentPadding) {
            days(state, stagger, selection, onClick, onLongClick)
        }
    }
}

private fun LazyListScope.days(
    state: TransactionsUiState,
    staggerIndex: (Int) -> Int,
    selection: Set<Long>,
    onClick: (Long) -> Unit,
    onLongClick: (Long) -> Unit,
) {
    var index = 0
    for (group in state.groups) {
        stickyHeader(key = "day-${group.day}", contentType = "day") {
            val motion = MaterialTheme.motionScheme
            DayHeader(
                group,
                state,
                Modifier.animateItem(
                    fadeInSpec = motion.defaultEffectsSpec(),
                    placementSpec = motion.defaultSpatialSpec(),
                    fadeOutSpec = motion.fastEffectsSpec(),
                ),
            )
        }
        val first = index
        itemsIndexed(group.items, key = { _, it -> it.transaction.id }, contentType = { _, _ -> "movement" }) { i, item ->
            val motion = MaterialTheme.motionScheme
            DayCardRow(
                position = i,
                count = group.items.size,
                modifier = Modifier
                    .animateItem(
                        // The entrance fades rows in; animateItem moves them and fades them out.
                        fadeInSpec = null,
                        placementSpec = motion.defaultSpatialSpec(),
                        fadeOutSpec = motion.fastEffectsSpec(),
                    )
                    .entrance(staggerIndex(first + i)),
            ) {
                TransactionRow(
                    item,
                    day = formatRelativeDay(group.day, state.today),
                    onClick = { onClick(item.transaction.id) },
                    onLongClick = { onLongClick(item.transaction.id) },
                    selecting = selection.isNotEmpty(),
                    selected = item.transaction.id in selection,
                )
            }
        }
        index += group.items.size
    }
}

@Composable
private fun DayHeader(group: DayGroup, state: TransactionsUiState, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .semantics(mergeDescendants = true) { heading() }
            .padding(start = 32.dp, end = 32.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            formatRelativeDay(group.day, state.today),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        AmountText(
            cents = group.totalCents,
            style = MaterialTheme.typography.labelLarge,
            signed = true,
            color = if (group.totalCents > 0) WalTheme.colors.income else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> PickerSheet(
    title: String,
    options: List<T>,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
    row: @Composable (T) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp), modifier = Modifier.navigationBarsPadding()) {
            items(options) { option ->
                Box(
                    Modifier.fillMaxWidth().clickable {
                        onPick(option)
                        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
                    },
                ) { row(option) }
            }
        }
    }
}

@Composable
private fun PickerRow(selected: Boolean, label: String, leading: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        leading()
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (selected) Symbol("check", tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun CategoryPicker(
    categories: List<CategoryEntity>,
    selected: Long?,
    onPick: (Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = WalTheme.colors.categories
    val all = stringResource(R.string.transactions_all_categories)
    PickerSheet(
        title = stringResource(R.string.transactions_pick_category),
        options = listOf<CategoryEntity?>(null) + categories,
        onPick = { onPick(it?.id) },
        onDismiss = onDismiss,
    ) { category ->
        PickerRow(selected = category?.id == selected, label = category?.name ?: all) {
            CategoryAvatar(
                icon = category?.icon ?: "category",
                color = category?.let { palette[it.colorIndex.mod(palette.size)] } ?: MaterialTheme.colorScheme.primary,
                size = 36.dp,
            )
        }
    }
}

@Composable
private fun AccountPicker(
    selected: Account?,
    onPick: (Account?) -> Unit,
    onDismiss: () -> Unit,
) {
    val all = stringResource(R.string.transactions_all_accounts)
    PickerSheet(
        title = stringResource(R.string.transactions_pick_account),
        options = listOf<Account?>(null) + Account.entries,
        onPick = onPick,
        onDismiss = onDismiss,
    ) { account ->
        PickerRow(selected = account == selected, label = account?.let { stringResource(it.label) } ?: all) {
            Symbol(account?.symbol ?: "account_balance_wallet", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MonthPicker(
    months: List<YearMonth>,
    selected: YearMonth?,
    onPick: (YearMonth?) -> Unit,
    onDismiss: () -> Unit,
) {
    val all = stringResource(R.string.transactions_all_months)
    PickerSheet(
        title = stringResource(R.string.transactions_pick_month),
        // Newest first, like the list.
        options = listOf<YearMonth?>(null) + months.asReversed(),
        onPick = onPick,
        onDismiss = onDismiss,
    ) { month ->
        PickerRow(selected = month == selected, label = month?.let(::formatMonthYear) ?: all) {
            Symbol(if (month == null) "calendar_month" else "event", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
