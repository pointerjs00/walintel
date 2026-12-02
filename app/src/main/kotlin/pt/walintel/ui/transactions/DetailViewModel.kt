package pt.walintel.ui.transactions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.walintel.analysis.toMovement
import pt.walintel.categorizing.RuleLearner
import pt.walintel.core.analysis.REFUND_WINDOW_DAYS
import pt.walintel.core.analysis.refundCandidates
import pt.walintel.core.analysis.yourShareCents
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.rules.RuleSuggestion
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.CategoryRepository
import pt.walintel.data.RefundRepository
import pt.walintel.data.TransactionRepository
import pt.walintel.data.db.CategoryEntity
import pt.walintel.data.db.TransactionEntity
import pt.walintel.data.db.TransactionWithCategory
import pt.walintel.di.ApplicationScope
import pt.walintel.ui.categories.CategoryDraft
import pt.walintel.ui.categories.nameError
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

/** How long typing in the note must pause before it is saved. */
internal const val NOTE_DEBOUNCE_MS = 500L

/**
 * The question asked after choosing [categoryId] for movement [txId]: learn [suggestion] as a
 * rule? [similar] other movements would move with it.
 */
data class RuleQuestion(
    val txId: Long,
    val categoryId: Long,
    val categoryName: String,
    val suggestion: RuleSuggestion,
    val similar: Int,
)

/** What the detail says about refunds; a movement with nothing to say has none. */
sealed interface RefundInfo {
    /** A credit (not a salary), uncategorized and not linked: «De onde vem isto?». */
    data object Ask : RefundInfo

    /**
     * A credit (not a salary) with an expense or neutral category, automatic or chosen, and not
     * linked: «Ligar a uma despesa», for when the category given is not the whole story. One in an
     * income category was said to be income, so it is not offered.
     */
    data object Link : RefundInfo

    /** A credit linked to [expense]. */
    data class RefundOf(val expense: TransactionEntity) : RefundInfo

    /**
     * An expense with credits linked: what was paid, received back, and is left to the user
     * (negative when more was received than paid).
     */
    data class Split(val paidCents: Long, val receivedCents: Long, val shareCents: Long) : RefundInfo
}

data class DetailUiState(
    /** The open movement; null when the sheet is closed (or the movement is still loading). */
    val item: TransactionWithCategory? = null,
    val categories: List<CategoryEntity> = emptyList(),
    val picking: Boolean = false,
    /** The only type of category the picker offers; null for all. */
    val pickerType: CategoryType? = null,
    val question: RuleQuestion? = null,
    val refund: RefundInfo? = null,
    /** The expenses the open credit may refund, while choosing one; null when not choosing. */
    val refundCandidates: List<TransactionWithCategory>? = null,
    val today: LocalDate = LocalDate.MIN,
)

sealed interface DetailEvent {
    /**
     * Movement [txId] was categorized by hand; [others] more moved with the rule learned.
     * [answered] is true when it followed the rule question: the detail then closes and the
     * count is shown; without a question the user stays in the detail.
     */
    data class Categorized(val txId: Long, val others: Int, val answered: Boolean) : DetailEvent

    /** Credit [txId] now refunds [expense]. */
    data class Linked(val txId: Long, val expense: TransactionEntity) : DetailEvent
}

/**
 * The movement detail sheet, opened with [open] for one movement at a time. Writes run in the
 * app scope ([appScope]) so a categorization (and the rules reapplied after it) or a note
 * finishes even if the user leaves the screen right away.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DetailViewModel @Inject constructor(
    private val transactions: TransactionRepository,
    private val categories: CategoryRepository,
    private val learner: RuleLearner,
    private val refunds: RefundRepository,
    @ApplicationScope private val appScope: CoroutineScope,
    private val clock: Clock,
) : ViewModel() {
    private val openId = MutableStateFlow<Long?>(null)
    private val picking = MutableStateFlow(Picking())
    private val candidates = MutableStateFlow<List<TransactionWithCategory>?>(null)
    private val question = MutableStateFlow<RuleQuestion?>(null)
    private val _events = Channel<DetailEvent>(Channel.BUFFERED)

    /** One-off results for the screen (snackbar and haptics). */
    val events: Flow<DetailEvent> = _events.receiveAsFlow()

    /** The open movement and its refund info, together so the sheet never opens with half of it. */
    private val content: Flow<Pair<TransactionWithCategory, RefundInfo?>?> = openId.flatMapLatest { id ->
        if (id == null) {
            flowOf(null)
        } else {
            combine(transactions.observeOne(id), refunds.observeAll()) { item, links ->
                item?.let { it to refundInfo(it, links) }
            }
        }
    }

    val state: StateFlow<DetailUiState> = combine(
        content,
        categories.observeAll(),
        picking,
        question,
        candidates,
    ) { content, all, picking, question, candidates ->
        DetailUiState(
            item = content?.first,
            categories = all,
            picking = picking.open && content != null,
            pickerType = picking.type,
            question = question,
            refund = content?.second,
            refundCandidates = candidates.takeIf { content != null },
            today = LocalDate.now(clock),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailUiState())

    /** The note typed but not yet saved, and the wait before saving it. */
    private var pendingNote: Pair<Long, String>? = null
    private var noteJob: Job? = null

    /**
     * Notes to save, written one at a time in the order they were typed by a single writer in
     * [appScope], so an older text can never land after a newer one.
     */
    private val noteWrites = SerialWriter<Pair<Long, String>>(appScope) { (txId, text) -> transactions.setNote(txId, text) }

    fun open(id: Long) {
        if (openId.value != id) close()
        openId.value = id
    }

    /** Closes the sheet; a note still waiting is saved now, so nothing typed is lost. */
    fun close() {
        flushNote()
        openId.value = null
        picking.value = Picking()
        question.value = null
        candidates.value = null
    }

    fun openPicker() {
        picking.value = Picking(open = true)
    }

    /** «É rendimento»: the picker with the income categories only; choosing one asks no rule. */
    fun openIncomePicker() {
        picking.value = Picking(open = true, type = CategoryType.INCOME)
    }

    /** Keeps the picker's type, for a category created from its «Nova». */
    fun closePicker() {
        picking.update { it.copy(open = false) }
    }

    /**
     * Chooses [categoryId] for the open movement. When a rule makes sense for it, asks first (see
     * [answer]); otherwise (e.g. a salary, or «É rendimento») categorizes this movement alone
     * right away.
     */
    fun pick(categoryId: Long) {
        val income = picking.value.type == CategoryType.INCOME
        closePicker()
        val txId = openId.value ?: return
        if (income) {
            categorize(txId, categoryId, null, answered = false)
            return
        }
        viewModelScope.launch {
            val tx = transactions.observeOne(txId).first()?.transaction ?: return@launch
            val suggestion = learner.suggestion(tx)
            if (suggestion == null) {
                categorize(txId, categoryId, null, answered = false)
                return@launch
            }
            val name = categories.observeAll().first().firstOrNull { it.id == categoryId }?.name ?: return@launch
            val similar = learner.countSimilar(suggestion, excludeId = txId, targetCategoryId = categoryId)
            // The user may have closed this movement (or opened another) in the meantime.
            if (openId.value == txId) question.value = RuleQuestion(txId, categoryId, name, suggestion, similar)
        }
    }

    /** Answers the question: [always] learns the rule, otherwise only this movement changes. */
    fun answer(always: Boolean) {
        val q = question.value ?: return
        question.value = null
        categorize(q.txId, q.categoryId, if (always) q.suggestion else null, answered = true)
    }

    /** Dismissing the question changes nothing. */
    fun dismissQuestion() {
        question.value = null
    }

    private fun categorize(txId: Long, categoryId: Long, rule: RuleSuggestion?, answered: Boolean) {
        appScope.launch {
            val others = learner.categorize(txId, categoryId, rule)
            _events.send(DetailEvent.Categorized(txId, others, answered))
        }
    }

    /** Gives the open movement back to the rules. */
    fun resetToAutomatic() {
        val txId = openId.value ?: return
        appScope.launch { learner.resetToAutomatic(txId) }
    }

    /**
     * «É reembolso de…» or «Ligar a uma despesa»: finds the expenses the open credit may refund,
     * then shows them.
     */
    fun chooseExpense() {
        val txId = openId.value ?: return
        viewModelScope.launch {
            val credit = transactions.observeOne(txId).first()?.transaction ?: return@launch
            // Archived categories too: old movements still show theirs.
            val byId = categories.observeAll(includeArchived = true).first().associateBy { it.id }
            val recent = transactions
                .between(credit.bookingDate.minusDays(REFUND_WINDOW_DAYS), credit.bookingDate)
                .associateBy { it.id }
            val found = refundCandidates(credit.toMovement(byId), recent.values.map { it.toMovement(byId) }).map {
                TransactionWithCategory(recent.getValue(it.id), it.categoryId?.let(byId::get))
            }
            // The user may have closed this movement (or opened another) in the meantime.
            if (openId.value == txId) candidates.value = found
        }
    }

    fun closeExpenses() {
        candidates.value = null
    }

    /** Links the open credit to the expense [expenseId] it refunds. */
    fun link(expenseId: Long) {
        val txId = openId.value ?: return
        val expense = candidates.value?.firstOrNull { it.transaction.id == expenseId }?.transaction ?: return
        candidates.value = null
        appScope.launch {
            refunds.link(txId, expenseId)
            _events.send(DetailEvent.Linked(txId, expense))
        }
    }

    /** Unlinks the open credit from its expense and hands it back to the rules. */
    fun unlink() {
        val txId = openId.value ?: return
        appScope.launch { refunds.unlink(txId) }
    }

    /**
     * [links] is credit id → expense id. Amounts, names and days never change, so one read does.
     */
    private suspend fun refundInfo(item: TransactionWithCategory, links: Map<Long, Long>): RefundInfo? {
        val tx = item.transaction
        val expenseId = links[tx.id]
        if (expenseId != null) return transactions.get(listOf(expenseId)).firstOrNull()?.let(RefundInfo::RefundOf)
        if (tx.amountCents > 0) {
            return when {
                tx.kind == TransactionKind.SALARY -> null
                tx.categoryId == null -> RefundInfo.Ask
                item.category?.type == CategoryType.INCOME -> null
                else -> RefundInfo.Link
            }
        }
        val credits = transactions.get(links.filterValues { it == tx.id }.keys)
        if (credits.isEmpty()) return null
        return RefundInfo.Split(
            paidCents = -tx.amountCents,
            receivedCents = credits.sumOf { it.amountCents },
            shareCents = yourShareCents(tx.toMovement(emptyMap()), credits.map { it.toMovement(emptyMap()) }),
        )
    }

    /**
     * Creates a category from the picker's «Nova» and chooses it for the open movement. From a
     * picker of one type («É rendimento») the category is always of that type.
     */
    fun createCategory(draft: CategoryDraft) {
        val type = picking.value.type ?: draft.type
        viewModelScope.launch {
            val existing = categories.observeAll().first()
            if (nameError(draft.name, null, existing) != null) return@launch
            val betting = draft.isBetting && type == CategoryType.EXPENSE
            val id = categories.create(draft.name.trim(), draft.icon, draft.colorIndex, type, betting)
            pick(id)
        }
    }

    /** Saves [text] as the open movement's note once typing pauses for [NOTE_DEBOUNCE_MS]. */
    fun setNote(text: String) {
        val txId = openId.value ?: return
        pendingNote = txId to text
        noteJob?.cancel()
        noteJob = viewModelScope.launch {
            delay(NOTE_DEBOUNCE_MS)
            saveNote()
        }
    }

    private fun flushNote() {
        noteJob?.cancel()
        noteJob = null
        saveNote()
    }

    private fun saveNote() {
        val (txId, text) = pendingNote ?: return
        pendingNote = null
        noteWrites.offer(txId to text)
    }

    override fun onCleared() {
        flushNote()
        // The writer finishes what is queued, then stops.
        noteWrites.close()
    }
}

/** The category picker: whether it is open, and the only type it offers ([type] null for all). */
private data class Picking(val open: Boolean = false, val type: CategoryType? = null)
