package pt.walintel.ui.transactions

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatRelativeDay
import pt.walintel.core.format.formatShortDay
import pt.walintel.core.format.titleCase
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.rules.RuleSuggestion
import pt.walintel.core.statement.Account
import pt.walintel.data.db.CategoryEntity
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
import pt.walintel.ui.components.personShareText
import pt.walintel.ui.rules.label
import pt.walintel.ui.theme.WalTheme
import java.time.LocalDate
import kotlin.math.abs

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
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionDetail(viewModel: DetailViewModel, snackbar: SnackbarHostState) {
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
        person = state.person,
        onPerson = viewModel::openPersonPicker,
        onChangeShare = { editingShare = true },
        onClearPerson = viewModel::clearPerson,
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
 * One movement in a bottom sheet: the amount, name and day; its category (tap to change, and
 * «Repor automática» when chosen by hand); the original description, kind, balance after and any
 * extra columns the statement had; and an editable note, handed to [onNoteChange] as it is typed.
 * [refund] adds the question for an uncategorized credit ([onRefund], [onIncome]), «Ligar a uma
 * despesa» under a categorized credit's category ([onRefund] too), the expense a credit refunds
 * (whose category it then follows, until [onUnlink]) or an expense's split. [person] adds whose
 * the movement is ([onChangeShare] and [onClearPerson]) or the offer to say so ([onPerson]).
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
    person: PersonInfo? = null,
    onPerson: () -> Unit = {},
    onChangeShare: () -> Unit = {},
    onClearPerson: () -> Unit = {},
) {
    val tx = item.transaction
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
            RefundSection(refund, today, onRefund, onIncome, onUnlink)
            CategoryCard(
                item,
                linked = refund is RefundInfo.RefundOf,
                linkable = refund == RefundInfo.Link,
                onCategory = onCategory,
                onReset = onReset,
                onLink = onRefund,
            )
            PersonSection(person, onPerson, onChangeShare, onClearPerson)
            DetailsCard(item, today)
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
        AmountText(
            cents = tx.amountCents,
            style = MaterialTheme.typography.displaySmall,
            signed = credit,
            color = if (credit) WalTheme.colors.income else MaterialTheme.colorScheme.onSurface,
        )
        Text(name, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            formatRelativeDay(tx.bookingDate, today),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * The [refund] card, growing in and out as it comes and goes; nothing without one, nor for
 * [RefundInfo.Link], a line of the category card.
 */
@Composable
private fun RefundSection(
    info: RefundInfo?,
    today: LocalDate,
    onRefund: () -> Unit,
    onIncome: () -> Unit,
    onUnlink: () -> Unit,
) {
    val refund = info.takeUnless { it == RefundInfo.Link }
    val motion = MaterialTheme.motionScheme
    // What to keep showing while it shrinks away.
    val last = remember { mutableStateOf(refund) }
    val shown = refund ?: last.value
    SideEffect { last.value = shown }
    AnimatedVisibility(
        visible = refund != null,
        enter = fadeIn(motion.defaultEffectsSpec()) + expandVertically(motion.defaultSpatialSpec()),
        exit = fadeOut(motion.fastEffectsSpec()) + shrinkVertically(motion.defaultSpatialSpec()),
    ) {
        SectionCard(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            AnimatedContent(
                targetState = shown,
                transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                label = "refund",
            ) { info ->
                when (info) {
                    RefundInfo.Ask -> RefundQuestion(onRefund, onIncome)
                    is RefundInfo.RefundOf -> RefundOf(info, today, onUnlink)
                    is RefundInfo.Split -> RefundLine(
                        "group",
                        stringResource(
                            if (info.shareCents < 0) R.string.refund_surplus else R.string.refund_split,
                            formatEuros(info.paidCents),
                            formatEuros(info.receivedCents),
                            formatEuros(abs(info.shareCents)),
                        ),
                    )
                    RefundInfo.Link, null -> Unit
                }
            }
        }
    }
}

/**
 * Whose the movement is: «É de outra pessoa» or «Pagamento de…» ([onPerson]) while it is nobody
 * else's; then the person (and, for a purchase, their part, [onChangeShare]) and «Já não é de
 * ninguém» ([onClear]). Nothing without [info].
 */
@Composable
private fun PersonSection(info: PersonInfo?, onPerson: () -> Unit, onChangeShare: () -> Unit, onClear: () -> Unit) {
    val motion = MaterialTheme.motionScheme
    // What to keep showing while it shrinks away.
    val last = remember { mutableStateOf(info) }
    val shown = info ?: last.value
    SideEffect { last.value = shown }
    AnimatedVisibility(
        visible = info != null,
        enter = fadeIn(motion.defaultEffectsSpec()) + expandVertically(motion.defaultSpatialSpec()),
        exit = fadeOut(motion.fastEffectsSpec()) + shrinkVertically(motion.defaultSpatialSpec()),
    ) {
        SectionCard(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            AnimatedContent(
                targetState = shown,
                transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                contentKey = { it?.javaClass },
                label = "person",
            ) { current ->
                when (current) {
                    PersonInfo.OfferPurchase -> PersonOffer(stringResource(R.string.person_of_someone), onPerson)
                    PersonInfo.OfferPayment -> PersonOffer(stringResource(R.string.person_payment_from), onPerson)
                    is PersonInfo.Purchase -> PersonOf(
                        current.person.name,
                        personShareText(current.person.name, current.shareCents),
                        onChangeShare = onChangeShare,
                        onClear = onClear,
                    )
                    is PersonInfo.Payment -> PersonOf(
                        current.person.name,
                        stringResource(R.string.person_of, current.person.name),
                        onChangeShare = null,
                        onClear = onClear,
                    )
                    null -> Unit
                }
            }
        }
    }
}

/** A whole-width 48 dp line that offers to give the movement a person. */
@Composable
private fun PersonOffer(text: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Symbol("person_add", tint = MaterialTheme.colorScheme.primary)
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        Symbol("chevron_right", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The person ([text] says whose, and their part); [onChangeShare] only for a purchase. */
@Composable
private fun PersonOf(name: String, text: String, onChangeShare: (() -> Unit)?, onClear: () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            PersonAvatar(name)
            Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        }
        Row(Modifier.align(Alignment.End)) {
            if (onChangeShare != null) {
                TextButton(onClick = onChangeShare) { Text(stringResource(R.string.person_change_share)) }
            }
            TextButton(onClick = onClear) { Text(stringResource(R.string.person_clear)) }
        }
    }
}

@Composable
private fun RefundQuestion(onRefund: () -> Unit, onIncome: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.refund_question),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(bottom = 4.dp).semantics { heading() },
        )
        // One under the other, so both labels fit with large text.
        Answer("group", stringResource(R.string.refund_is_refund), onRefund)
        Answer("savings", stringResource(R.string.refund_is_income), onIncome)
    }
}

@Composable
private fun Answer(icon: String, text: String, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Symbol(icon, size = 20.dp)
        Text(text, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun RefundOf(info: RefundInfo.RefundOf, today: LocalDate, onUnlink: () -> Unit) {
    val expense = info.expense
    val name = remember(expense) { displayName(expense) }
    // Non-breaking, so the day stays in one piece at the end of a line.
    val day = formatShortDay(expense.bookingDate, today).replace(' ', ' ')
    Column {
        RefundLine("link", stringResource(R.string.refund_of, name, day))
        TextButton(onClick = onUnlink, modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.refund_unlink))
        }
    }
}

@Composable
private fun RefundLine(icon: String, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Symbol(icon, tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}

/**
 * The movement's category. A [linked] credit has its expense's, so it says that instead of
 * offering to change it; a [linkable] one ends with «Ligar a uma despesa» ([onLink]).
 */
@Composable
private fun CategoryCard(
    item: TransactionWithCategory,
    linked: Boolean,
    linkable: Boolean,
    onCategory: () -> Unit,
    onReset: () -> Unit,
    onLink: () -> Unit,
) {
    val tx = item.transaction
    val categoryName = item.category?.name ?: stringResource(R.string.transactions_uncategorized)
    val description = stringResource(R.string.detail_category_description, categoryName)
    SectionCard(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(
                    enabled = !linked,
                    onClickLabel = stringResource(R.string.detail_change_category),
                    onClick = onCategory,
                )
                .semantics(mergeDescendants = true) { contentDescription = description },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Crossfade(
                targetState = item.category,
                animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                label = "detailAvatar",
            ) { category -> Avatar(category) }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.detail_category),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(categoryName, style = MaterialTheme.typography.titleMedium)
            }
            if (!linked) Symbol("chevron_right", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val motion = MaterialTheme.motionScheme
        // The two lines under the category, each a 48 dp target, close together. The outer one
        // keeps the card's spacing out when there is neither.
        AnimatedVisibility(
            visible = tx.categoryManual || linkable,
            enter = fadeIn(motion.defaultEffectsSpec()) + expandVertically(motion.defaultSpatialSpec()),
            exit = fadeOut(motion.fastEffectsSpec()) + shrinkVertically(motion.defaultSpatialSpec()),
        ) {
            Column {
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
                AnimatedVisibility(
                    visible = linkable,
                    enter = fadeIn(motion.defaultEffectsSpec()) + expandVertically(motion.defaultSpatialSpec()),
                    exit = fadeOut(motion.fastEffectsSpec()) + shrinkVertically(motion.defaultSpatialSpec()),
                ) {
                    // Lined up with «Escolhida por ti» above it, the whole width a 48 dp target.
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Button, onClick = onLink),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Symbol("add_link", size = 18.dp, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            stringResource(R.string.refund_link),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Avatar(category: CategoryEntity?) {
    val palette = WalTheme.colors.categories
    CategoryAvatar(icon = category?.icon, color = category?.let { palette[it.colorIndex.mod(palette.size)] })
}

@Composable
private fun DetailsCard(item: TransactionWithCategory, today: LocalDate) {
    val tx = item.transaction
    SectionCard(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(stringResource(R.string.detail_details), style = MaterialTheme.typography.titleSmall)
        Line(stringResource(R.string.detail_description), tx.description)
        Line(stringResource(R.string.detail_kind), stringResource(tx.kind.label))
        Line(stringResource(R.string.detail_account), stringResource(tx.account.label))
        // The card's statement has no balance column: the app adds it up.
        val balanceLabel = if (tx.account == Account.MEAL_CARD) R.string.detail_balance_calculated else R.string.detail_balance
        Line(stringResource(balanceLabel), formatEuros(tx.balanceAfterCents))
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
