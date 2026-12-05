package pt.walintel.ui.transactions

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.core.analysis.MonthTotal
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatRelativeDay
import pt.walintel.core.format.titleCase
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.rules.RuleSuggestion
import pt.walintel.core.statement.Account
import pt.walintel.data.db.CategoryEntity
import pt.walintel.data.db.RuleEntity
import pt.walintel.data.db.TransactionWithCategory
import pt.walintel.ui.categories.CategoryDraft
import pt.walintel.ui.categories.CategoryEditor
import pt.walintel.ui.components.AmountText
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.components.EuroSheet
import pt.walintel.ui.components.SectionCard
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.components.label
import pt.walintel.ui.components.personRuleText
import pt.walintel.ui.components.personShareLabel
import pt.walintel.ui.rules.label
import pt.walintel.ui.theme.WalTheme
import java.time.LocalDate

/**
 * The detail of the movement open in [viewModel], with its category picker, the «Nova» category
 * editor and the rule question. After a categorization it gives a confirm vibration. Once the
 * rule question is answered the detail slides away and, when other movements moved too,
 * [snackbar] says how many (a sheet is its own window, so the snackbar would sit behind it).
 * Without a question the user stays in the detail.
 *
 * A credit left uncategorized (not a salary) asks where it comes from, and one with a category
 * offers «Ligar a uma despesa»; linking it to an expense also closes the detail, and [snackbar]
 * names the expense.
 *
 * «Editar» on the movement's rule closes the detail and calls [onOpenRule] with the rule's id;
 * «Ver todos nesta loja» closes it and calls [onSeeMerchant] with the shop's name.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionDetail(
    viewModel: DetailViewModel,
    snackbar: SnackbarHostState,
    onOpenRule: (Long) -> Unit = {},
    onSeeMerchant: (String) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    val resources = LocalResources.current
    // Hoisted so the detail can be slid away after the question; a sheet shows itself again each
    // time it enters the composition.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is DetailEvent.Categorized -> {
                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                    if (!event.answered) return@collect
                    if (state.item?.transaction?.id == event.txId) {
                        sheetState.hide()
                        viewModel.close()
                    }
                    if (event.others > 0) {
                        val message = resources.getQuantityString(R.plurals.detail_updated, event.others, event.others)
                        launch { snackbar.showSnackbar(message) }
                    }
                }
                is DetailEvent.Linked -> {
                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                    if (state.item?.transaction?.id == event.txId) {
                        sheetState.hide()
                        viewModel.close()
                    }
                    val message = resources.getString(R.string.refund_linked, displayName(event.expense))
                    launch { snackbar.showSnackbar(message) }
                }
            }
        }
    }
    var creating by rememberSaveable { mutableStateOf(false) }
    var creatingPerson by rememberSaveable { mutableStateOf(false) }
    var editingShare by rememberSaveable { mutableStateOf(false) }
    val item = state.item ?: return

    TransactionDetailSheet(
        item = item,
        today = state.today,
        onNoteChange = viewModel::setNote,
        onCategory = viewModel::openPicker,
        onReset = viewModel::resetToAutomatic,
        onDismiss = viewModel::close,
        sheetState = sheetState,
        refund = state.refund,
        onRefund = viewModel::chooseExpense,
        onIncome = viewModel::openIncomePicker,
        onUnlink = viewModel::unlink,
        onUnlinkCredit = viewModel::unlinkCredit,
        person = state.person,
        onPerson = viewModel::openPersonPicker,
        onChangeShare = { editingShare = true },
        onClearPerson = viewModel::clearPerson,
        rule = state.rule,
        merchantHistory = state.merchantHistory,
        merchantThisMonth = state.merchantThisMonth,
        onOpenRule = { id ->
            viewModel.close()
            onOpenRule(id)
        },
        onSeeMerchant = { name ->
            viewModel.close()
            onSeeMerchant(name)
        },
    )
    state.refundCandidates?.let { candidates ->
        RefundSheet(candidates, state.today, onPick = viewModel::link, onDismiss = viewModel::closeExpenses)
    }
    if (state.picking) {
        CategoryPickerSheet(
            categories = state.categories,
            selectedId = item.category?.id,
            onPick = viewModel::pick,
            onNew = {
                viewModel.closePicker()
                creating = true
            },
            onDismiss = viewModel::closePicker,
            type = state.pickerType,
        )
    }
    if (creating) {
        CategoryEditor(
            initial = CategoryDraft(
                colorIndex = state.categories.size % WalTheme.colors.categories.size,
                type = state.pickerType ?: CategoryType.EXPENSE,
            ),
            existing = state.categories,
            onSave = viewModel::createCategory,
            onDismiss = { creating = false },
            typeLocked = state.pickerType != null,
        )
    }
    state.question?.let { question ->
        RuleQuestionDialog(
            question = question,
            onAlways = { viewModel.answer(always = true) },
            onOnlyThis = { viewModel.answer(always = false) },
            onDismiss = viewModel::dismissQuestion,
        )
    }
    People(viewModel, state, creatingPerson, { creatingPerson = it }, editingShare, { editingShare = it })
}

/**
 * The person picker (with «Nova pessoa»), the person rule question and the share of a purchase,
 * for the movement open in [viewModel].
 */
@Composable
private fun People(
    viewModel: DetailViewModel,
    state: DetailUiState,
    creating: Boolean,
    setCreating: (Boolean) -> Unit,
    editingShare: Boolean,
    setEditingShare: (Boolean) -> Unit,
) {
    val tx = state.item?.transaction ?: return
    if (state.pickingPerson) {
        PersonPickerSheet(
            people = state.people,
            selectedId = tx.personId,
            onPick = viewModel::pickPerson,
            onNew = {
                viewModel.closePersonPicker()
                setCreating(true)
            },
            onDismiss = viewModel::closePersonPicker,
        )
    }
    if (creating) {
        PersonNameDialog(
            onCreate = { name ->
                setCreating(false)
                viewModel.createPerson(name)
            },
            onDismiss = { setCreating(false) },
        )
    }
    state.personQuestion?.let { question ->
        val from = titleCase(question.counterparty)
        RuleQuestionDialog(
            title = stringResource(R.string.person_rule_title, from),
            text = personRuleText(from, question.personName),
            onlyLabel = stringResource(R.string.person_rule_only_this),
            onAlways = { viewModel.answerPerson(always = true) },
            onOnly = { viewModel.answerPerson(always = false) },
            onDismiss = viewModel::dismissPersonQuestion,
        )
    }
    val purchase = state.person as? PersonInfo.Purchase
    if (editingShare && purchase != null) {
        val amount = formatEuros(purchase.amountCents)
        EuroSheet(
            label = personShareLabel(purchase.person.name),
            currentCents = tx.personShareCents?.coerceIn(0L, purchase.amountCents),
            onSave = viewModel::setShare,
            onDismiss = { setEditingShare(false) },
            range = 0L..purchase.amountCents,
            error = stringResource(R.string.person_share_error, amount),
            onEmpty = { viewModel.setShare(null) },
        ) {
            Text(stringResource(R.string.person_change_share), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.person_share_hint, amount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * One movement in a bottom sheet, top to bottom:
 * 1. the header: the category's avatar, the amount, the name, the day and the account;
 * 2. the essentials: the category as a chip (tap to change, [onCategory]; «Repor automática»,
 *    [onReset], when chosen by hand), the balance after and the original description, with «Mais
 *    detalhes» (closed at first) for the rest of what the statement had;
 * 3. the [rule] that gave the category, with «Editar» ([onOpenRule] with its id);
 * 4. «Nesta loja»: [merchantHistory] in bars and [merchantThisMonth], when there is a history;
 * 5. the split and refunds: the expense a credit refunds ([onUnlink]), the credits linked to an
 *    expense (each with [onUnlinkCredit]), or whose the movement is ([onChangeShare] for a
 *    purchase, [onClearPerson]);
 * 6. the actions: «Mudar categoria» ([onCategory]; not for a credit that follows its expense),
 *    «Ligar a uma despesa» ([onRefund]) for a credit that can be linked, «É de outra pessoa» or
 *    «Pagamento de…» ([onPerson]) while it is nobody's, and «Ver todos nesta loja»
 *    ([onSeeMerchant] with the shop's name);
 * 7. an editable note, handed to [onNoteChange] as it is typed.
 *
 * An uncategorized credit asks first, under the header, where it comes from ([onRefund],
 * [onIncome]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionDetailSheet(
    item: TransactionWithCategory,
    today: LocalDate,
    onNoteChange: (String) -> Unit,
    onCategory: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    refund: RefundInfo? = null,
    onRefund: () -> Unit = {},
    onIncome: () -> Unit = {},
    onUnlink: () -> Unit = {},
    onUnlinkCredit: (Long) -> Unit = {},
    person: PersonInfo? = null,
    onPerson: () -> Unit = {},
    onChangeShare: () -> Unit = {},
    onClearPerson: () -> Unit = {},
    rule: RuleEntity? = null,
    merchantHistory: List<MonthTotal>? = null,
    merchantThisMonth: Pair<Int, Long>? = null,
    onOpenRule: (Long) -> Unit = {},
    onSeeMerchant: (String) -> Unit = {},
) {
    val tx = item.transaction
    val linked = refund is RefundInfo.RefundOf
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Header(item, today)
            Appearing(refund.takeIf { it == RefundInfo.Ask }) { RefundQuestion(onRefund, onIncome) }
            EssentialCard(item, today, linked, onCategory, onReset)
            Appearing(rule) { RuleBlock(it, item.category?.name.orEmpty()) { onOpenRule(it.id) } }
            Appearing(merchantHistory) { history ->
                val (visits, total) = merchantThisMonth ?: (0 to history.last().cents)
                MerchantBlock(history, visits, total)
            }
            Appearing(refund as? RefundInfo.RefundOf) { RefundOfBlock(it, today, onUnlink) }
            Appearing(refund as? RefundInfo.Split) { RefundSplit(it, tx, today, onUnlinkCredit) }
            Appearing(person as? PersonInfo.Purchase) { PurchaseSplit(it, tx, today, onChangeShare, onClearPerson) }
            Appearing(person as? PersonInfo.Payment) { PaymentOf(it, onClearPerson) }
            Actions(item, refund, person, onCategory, onRefund, onPerson, onSeeMerchant)
            // Each movement has its own field, started from its saved note.
            key(tx.id) { NoteField(tx.note.orEmpty(), onNoteChange) }
        }
    }
}

@Composable
private fun Header(item: TransactionWithCategory, today: LocalDate) {
    val tx = item.transaction
    val credit = tx.amountCents > 0
    Column(
        Modifier.fillMaxWidth().padding(bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val name = remember(tx.kind, tx.merchant, tx.counterparty) { displayName(tx) }
        Crossfade(
            targetState = item.category,
            animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
            label = "detailAvatar",
        ) { category -> Avatar(category, size = 56.dp) }
        Spacer(Modifier.height(4.dp))
        AmountText(
            cents = tx.amountCents,
            style = MaterialTheme.typography.displaySmall,
            signed = credit,
            color = if (credit) WalTheme.colors.income else MaterialTheme.colorScheme.onSurface,
        )
        Text(name, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            stringResource(R.string.detail_day_account, formatRelativeDay(tx.bookingDate, today), stringResource(tx.account.label)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * The essentials: the category as a chip (a [linked] credit has its expense's, so it says that
 * instead of offering to change it), the balance after and the original description; «Mais
 * detalhes» opens the rest.
 */
@Composable
private fun EssentialCard(
    item: TransactionWithCategory,
    today: LocalDate,
    linked: Boolean,
    onCategory: () -> Unit,
    onReset: () -> Unit,
) {
    val tx = item.transaction
    val categoryName = item.category?.name ?: stringResource(R.string.transactions_uncategorized)
    val description = stringResource(R.string.detail_category_description, categoryName)
    SectionCard(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(
                    enabled = !linked,
                    onClickLabel = stringResource(R.string.detail_change_category),
                    onClick = onCategory,
                )
                .semantics(mergeDescendants = true) { contentDescription = description },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.detail_category),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            CategoryChip(item.category, categoryName, changeable = !linked)
        }
        val motion = MaterialTheme.motionScheme
        AnimatedVisibility(
            visible = tx.categoryManual,
            enter = fadeIn(motion.defaultEffectsSpec()) + expandVertically(motion.defaultSpatialSpec()),
            exit = fadeOut(motion.fastEffectsSpec()) + shrinkVertically(motion.defaultSpatialSpec()),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Symbol(if (linked) "link" else "touch_app", size = 18.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    stringResource(if (linked) R.string.refund_follows else R.string.detail_category_manual),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
                if (!linked) TextButton(onClick = onReset) { Text(stringResource(R.string.detail_reset)) }
            }
        }
        // The card's statement has no balance column: the app adds it up.
        val balanceLabel = if (tx.account == Account.MEAL_CARD) R.string.detail_balance_calculated else R.string.detail_balance
        Line(stringResource(balanceLabel), formatEuros(tx.balanceAfterCents))
        Line(stringResource(R.string.detail_description), tx.description)
        MoreDetails(item, today)
    }
}

/** The category as a pill: its avatar and name, and a chevron when it can be changed. */
@Composable
private fun CategoryChip(category: CategoryEntity?, name: String, changeable: Boolean) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Row(
            Modifier.padding(start = 6.dp, end = if (changeable) 8.dp else 14.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Crossfade(
                targetState = category,
                animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                label = "chipAvatar",
            ) { Avatar(it, size = 28.dp) }
            Text(name, style = MaterialTheme.typography.titleSmall)
            if (changeable) Symbol("expand_more", size = 20.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Avatar(category: CategoryEntity?, size: Dp) {
    val palette = WalTheme.colors.categories
    CategoryAvatar(icon = category?.icon, color = category?.let { palette[it.colorIndex.mod(palette.size)] }, size = size)
}

/**
 * «Mais detalhes»: closed at first (and kept as left when the screen is recreated); open, the
 * kind, the account, the value date when it differs, and the statement's extra columns this
 * movement has.
 */
@Composable
private fun MoreDetails(item: TransactionWithCategory, today: LocalDate) {
    val tx = item.transaction
    var open by rememberSaveable(tx.id) { mutableStateOf(false) }
    val state = stringResource(if (open) R.string.detail_more_expanded else R.string.detail_more_collapsed)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button) { open = !open }
            // The chevron says it to the eye; this says it to TalkBack.
            .semantics(mergeDescendants = true) { stateDescription = state },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.detail_more),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        Symbol(if (open) "expand_less" else "expand_more", tint = MaterialTheme.colorScheme.primary)
    }
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = open,
        enter = fadeIn(motion.defaultEffectsSpec()) + expandVertically(motion.defaultSpatialSpec()),
        exit = fadeOut(motion.fastEffectsSpec()) + shrinkVertically(motion.defaultSpatialSpec()),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Line(stringResource(R.string.detail_kind), stringResource(tx.kind.label))
            Line(stringResource(R.string.detail_account), stringResource(tx.account.label))
            if (tx.valueDate != tx.bookingDate) {
                Line(stringResource(R.string.detail_value_date), formatRelativeDay(tx.valueDate, today))
            }
            // The statement's extra columns, only those this movement has.
            tx.ordererName.present()?.let { Line(stringResource(R.string.detail_orderer), titleCase(it)) }
            tx.ordererAccount.present()?.let { Line(stringResource(R.string.detail_orderer_account), it) }
            tx.beneficiaryName.present()?.let { Line(stringResource(R.string.detail_beneficiary), titleCase(it)) }
            tx.descriptor1.present()?.let { Line(stringResource(R.string.detail_descriptor1), it) }
            tx.descriptor2.present()?.let { Line(stringResource(R.string.detail_descriptor2), it) }
            tx.reference.present()?.let { Line(stringResource(R.string.detail_reference), it) }
        }
    }
}

/**
 * The actions, as a list: «Mudar categoria» (not for a credit that follows its expense), «Ligar a
 * uma despesa» for a credit that can be linked, «É de outra pessoa» or «Pagamento de…» while the
 * movement is nobody's, and «Ver todos nesta loja».
 */
@Composable
private fun Actions(
    item: TransactionWithCategory,
    refund: RefundInfo?,
    person: PersonInfo?,
    onCategory: () -> Unit,
    onRefund: () -> Unit,
    onPerson: () -> Unit,
    onSeeMerchant: (String) -> Unit,
) {
    val tx = item.transaction
    val name = remember(tx.kind, tx.merchant, tx.counterparty) { displayName(tx) }
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        // As in SectionCard: this level's own content colour is the muted one.
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            if (refund !is RefundInfo.RefundOf) {
                ActionRow("category", stringResource(R.string.detail_change_category), onCategory)
            }
            if (refund == RefundInfo.Link) ActionRow("add_link", stringResource(R.string.refund_link), onRefund)
            when (person) {
                PersonInfo.OfferPurchase -> ActionRow("person_add", stringResource(R.string.person_of_someone), onPerson)
                PersonInfo.OfferPayment -> ActionRow("person_add", stringResource(R.string.person_payment_from), onPerson)
                else -> Unit
            }
            ActionRow("storefront", stringResource(R.string.detail_merchant_see_all)) { onSeeMerchant(name) }
        }
    }
}

private fun String?.present(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

@Composable
private fun Line(label: String, value: String) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(2.dp))
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun NoteField(initial: String, onNoteChange: (String) -> Unit) {
    val note = rememberTextFieldState(initial)
    val currentOnNoteChange by rememberUpdatedState(onNoteChange)
    LaunchedEffect(note) {
        // The first value is the saved note itself.
        snapshotFlow { note.text.toString() }.drop(1).collect { currentOnNoteChange(it) }
    }
    OutlinedTextField(
        state = note,
        label = { Text(stringResource(R.string.detail_note)) },
        placeholder = { Text(stringResource(R.string.detail_note_hint)) },
        leadingIcon = { Symbol("edit_note") },
        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 4),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    )
}

/**
 * Asks whether choosing a category for this movement should also become a rule: how many other
 * movements would move with it ([RuleQuestion.similar]), or, when none, that the next ones will.
 */
@Composable
fun RuleQuestionDialog(question: RuleQuestion, onAlways: () -> Unit, onOnlyThis: () -> Unit, onDismiss: () -> Unit) =
    RuleQuestionDialog(
        suggestion = question.suggestion,
        categoryName = question.categoryName,
        similar = question.similar,
        onlyLabel = stringResource(R.string.rule_question_only_this),
        onAlways = onAlways,
        onOnly = onOnlyThis,
        onDismiss = onDismiss,
    )

/**
 * The rule question for [suggestion] → [categoryName], with [similar] other movements that would
 * move. [onlyLabel] names the answer that learns nothing («Só este» or «Só estes»).
 */
@Composable
fun RuleQuestionDialog(
    suggestion: RuleSuggestion,
    categoryName: String,
    similar: Int,
    onlyLabel: String,
    onAlways: () -> Unit,
    onOnly: () -> Unit,
    onDismiss: () -> Unit,
) {
    val text = titleCase(suggestion.text)
    RuleQuestionDialog(
        title = stringResource(R.string.rule_question_title, text),
        text = if (similar > 0) {
            pluralStringResource(R.plurals.rule_question_similar, similar, similar, categoryName)
        } else {
            stringResource(R.string.rule_question_none, text, categoryName)
        },
        onlyLabel = onlyLabel,
        onAlways = onAlways,
        onOnly = onOnly,
        onDismiss = onDismiss,
    )
}

/**
 * Asks whether a choice should become a rule: [title] and [text] say which, «Sim, sempre»
 * ([onAlways]) learns it and [onlyLabel] ([onOnly]) does not.
 */
@Composable
fun RuleQuestionDialog(
    title: String,
    text: String,
    onlyLabel: String,
    onAlways: () -> Unit,
    onOnly: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Symbol("auto_awesome") },
        title = { Text(title, textAlign = TextAlign.Center) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onAlways) { Text(stringResource(R.string.rule_question_always)) } },
        dismissButton = { TextButton(onClick = onOnly) { Text(onlyLabel) } },
    )
}
