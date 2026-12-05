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
import pt.walintel.analysis.toMovements
import pt.walintel.categorizing.RuleLearner
import pt.walintel.categorizing.ruleOf
import pt.walintel.core.analysis.MonthTotal
import pt.walintel.core.analysis.Movement
import pt.walintel.core.analysis.REFUND_WINDOW_DAYS
import pt.walintel.core.analysis.counterpartKey
import pt.walintel.core.analysis.counterpartyKey
import pt.walintel.core.analysis.merchantMonthly
import pt.walintel.core.analysis.ownAmountCents
import pt.walintel.core.analysis.refundCandidates
import pt.walintel.core.analysis.spendCents
import pt.walintel.core.analysis.yourShareCents
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.rules.RuleSuggestion
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.CategoryRepository
import pt.walintel.data.PersonRepository
import pt.walintel.data.RefundRepository
import pt.walintel.data.RuleRepository
import pt.walintel.data.TransactionRepository
import pt.walintel.data.db.CategoryEntity
import pt.walintel.data.db.PersonEntity
import pt.walintel.data.db.RuleEntity
import pt.walintel.data.db.RuleWithCategory
import pt.walintel.data.db.TransactionEntity
import pt.walintel.data.db.TransactionWithCategory
import pt.walintel.di.ApplicationScope
import pt.walintel.ui.categories.CategoryDraft
import pt.walintel.ui.categories.nameError
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject

/** How long typing in the note must pause before it is saved. */
internal const val NOTE_DEBOUNCE_MS = 500L

/** «Nesta loja» shows this many months, ending at the current one. */
internal const val MERCHANT_MONTHS = 6

/** «Nesta loja» only shows with spending in at least this many of its months. */
internal const val MERCHANT_MIN_MONTHS = 2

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
     * An expense with [credits] linked (oldest first): what was paid, received back, and is left
     * to the user (negative when more was received than paid).
     */
    data class Split(
        val paidCents: Long,
        val receivedCents: Long,
        val shareCents: Long,
        val credits: List<TransactionEntity> = emptyList(),
    ) : RefundInfo
}

/** What the detail says about people; a movement with nothing to say has none. */
sealed interface PersonInfo {
    /** A purchase that is nobody else's: «É de outra pessoa». */
    data object OfferPurchase : PersonInfo

    /**
     * A credit that may be someone's payment: not a salary, not a load of the meal card and not
     * linked as a refund. «Pagamento de…».
     */
    data object OfferPayment : PersonInfo

    /** [person]'s purchase, of which [shareCents] is theirs. */
    data class Purchase(val person: PersonEntity, val shareCents: Long, val amountCents: Long) : PersonInfo

    /** A payment from [person]. */
    data class Payment(val person: PersonEntity) : PersonInfo
}

/**
 * The question asked after choosing [personId] ([personName]) for credit [txId], which comes from
 * [counterparty]: are all credits from it their payments?
 */
data class PersonQuestion(val txId: Long, val personId: Long, val personName: String, val counterparty: String)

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
    val person: PersonInfo? = null,
    /** Everyone, for the person picker. */
    val people: List<PersonEntity> = emptyList(),
    val pickingPerson: Boolean = false,
    val personQuestion: PersonQuestion? = null,
    /**
     * The rule that gives the open movement its category, matched as the import matches; null
     * when the category was chosen by hand or no rule gives it.
     */
    val rule: RuleEntity? = null,
    /**
     * The spending at the open movement's shop in each of the last [MERCHANT_MONTHS] months
     * (never negative), oldest first; null with spending in fewer than [MERCHANT_MIN_MONTHS].
     */
    val merchantHistory: List<MonthTotal>? = null,
    /** How many times and how much was spent at that shop this month, with [merchantHistory]. */
    val merchantThisMonth: Pair<Int, Long>? = null,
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
    private val rules: RuleRepository,
    private val refunds: RefundRepository,
    private val people: PersonRepository,
    @ApplicationScope private val appScope: CoroutineScope,
    private val clock: Clock,
) : ViewModel() {
    private val openId = MutableStateFlow<Long?>(null)
    private val picking = MutableStateFlow(Picking())
    private val candidates = MutableStateFlow<List<TransactionWithCategory>?>(null)
    private val question = MutableStateFlow<RuleQuestion?>(null)
    private val personUi = MutableStateFlow(PersonUi())
    private val _events = Channel<DetailEvent>(Channel.BUFFERED)

    /** One-off results for the screen (snackbar and haptics). */
    val events: Flow<DetailEvent> = _events.receiveAsFlow()

    /**
     * The open movement with its refund and person info, its rule and its shop's history, together
     * so the sheet never opens with half of it.
     */
    private val content: Flow<Content?> = openId.flatMapLatest { id ->
        if (id == null) {
            flowOf(null)
        } else {
            combine(
                transactions.observeOne(id),
                refunds.observeAll(),
                people.observeAll(),
                rules.observeAll(),
                // Archived categories too: old movements still show theirs.
                categories.observeAll(includeArchived = true),
            ) { item, links, everyone, allRules, allCategories ->
                item?.let {
                    val refund = refundInfo(it, links)
                    Content(
                        item = it,
                        refund = refund,
                        person = personInfo(it.transaction, refund, everyone),
                        people = everyone,
                        rule = ruleOf(it.transaction, allRules.map(RuleWithCategory::rule)),
                        merchant = merchantStats(it.transaction, allCategories.associateBy(CategoryEntity::id)),
                    )
                }
            }
        }
    }

    val state: StateFlow<DetailUiState> = combine(
        content,
        categories.observeAll(),
        picking,
        combine(question, candidates, personUi, ::Asking),
    ) { content, all, picking, asking ->
        DetailUiState(
            item = content?.item,
            categories = all,
            picking = picking.open && content != null,
            pickerType = picking.type,
            question = asking.question,
            refund = content?.refund,
            refundCandidates = asking.candidates.takeIf { content != null },
            today = LocalDate.now(clock),
            person = content?.person,
            people = content?.people.orEmpty(),
            pickingPerson = asking.person.picking && content != null,
            personQuestion = asking.person.question,
            rule = content?.rule,
            merchantHistory = content?.merchant?.history,
            merchantThisMonth = content?.merchant?.thisMonth,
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
        personUi.value = PersonUi()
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
            // A purchase of someone (even partly) never takes a refund: the person settles it.
            val recent = transactions
                .between(credit.bookingDate.minusDays(REFUND_WINDOW_DAYS), credit.bookingDate)
                .filter { it.personId == null }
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
     * From the open expense's split: unlinks [creditId], one of the credits linked to it, and
     * hands that credit back to the rules.
     */
    fun unlinkCredit(creditId: Long) {
        val credits = (state.value.refund as? RefundInfo.Split)?.credits ?: return
        if (credits.none { it.id == creditId }) return
        appScope.launch { refunds.unlink(creditId) }
    }

    /** «É de outra pessoa» or «Pagamento de…»: the person picker. */
    fun openPersonPicker() = personUi.update { it.copy(picking = true) }

    fun closePersonPicker() = personUi.update { it.copy(picking = false) }

    /**
     * Makes the open movement [personId]'s. A credit with a counterparty asks first whether every
     * credit from it is theirs (see [answerPerson]); anything else changes right away.
     */
    fun pickPerson(personId: Long) {
        closePersonPicker()
        val txId = openId.value ?: return
        viewModelScope.launch {
            val tx = transactions.observeOne(txId).first()?.transaction ?: return@launch
            val counterparty = tx.counterparty?.takeIf { it.isNotBlank() }
            if (tx.amountCents <= 0 || counterparty == null) {
                assignPerson(txId, personId, ruleKey = null)
                return@launch
            }
            val name = people.observeAll().first().firstOrNull { it.id == personId }?.name ?: return@launch
            // The user may have closed this movement (or opened another) in the meantime.
            if (openId.value == txId) {
                personUi.update { it.copy(question = PersonQuestion(txId, personId, name, counterparty)) }
            }
        }
    }

    /** «Sempre que vier de X» ([always]) also saves a person rule; «Só esta» changes this credit only. */
    fun answerPerson(always: Boolean) {
        val q = personUi.value.question ?: return
        personUi.update { it.copy(question = null) }
        assignPerson(q.txId, q.personId, if (always) counterpartyKey(q.counterparty) else null)
    }

    /** Dismissing the question changes nothing. */
    fun dismissPersonQuestion() = personUi.update { it.copy(question = null) }

    /** Creates the person named [name] from the picker's «Nova pessoa» and chooses them. */
    fun createPerson(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { pickPerson(people.create(name)) }
    }

    /** «Já não é de ninguém». */
    fun clearPerson() {
        val txId = openId.value ?: return
        appScope.launch { people.assign(listOf(txId), null) }
    }

    /** The open purchase's person owes [cents] of it; null is the whole purchase. */
    fun setShare(cents: Long?) {
        val txId = openId.value ?: return
        appScope.launch { people.setShare(txId, cents) }
    }

    private fun assignPerson(txId: Long, personId: Long, ruleKey: String?) {
        appScope.launch {
            people.assign(listOf(txId), personId)
            if (ruleKey != null) people.addRule(ruleKey, personId)
        }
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
                // Someone's payment is never a refund.
                tx.personId != null -> null
                tx.kind == TransactionKind.SALARY -> null
                tx.categoryId == null -> RefundInfo.Ask
                item.category?.type == CategoryType.INCOME -> null
                else -> RefundInfo.Link
            }
        }
        val credits = transactions.get(links.filterValues { it == tx.id }.keys)
            .sortedWith(compareBy({ it.bookingDate }, { it.orderInDay }, { it.id }))
        if (credits.isEmpty()) return null
        // What the user paid is their own share: a person's part is theirs to pay back.
        val expense = tx.toMovement(emptyMap())
        return RefundInfo.Split(
            paidCents = -expense.amountCents,
            receivedCents = credits.sumOf { it.amountCents },
            shareCents = yourShareCents(expense, credits.map { it.toMovement(emptyMap()) }),
            credits = credits,
        )
    }

    /**
     * «Nesta loja» for [tx]: the spending at its shop (the same grouping and sums as Análise's
     * shops) in each of the last [MERCHANT_MONTHS] months, and this month's visits and total.
     * «Now» is the month of the latest movement, as everywhere in the app, not the phone's date.
     * Null with spending in fewer than [MERCHANT_MIN_MONTHS] of them.
     */
    private suspend fun merchantStats(tx: TransactionEntity, byId: Map<Long, CategoryEntity>): MerchantStats? {
        val end = transactions.observeLatest().first()?.let { YearMonth.from(it.bookingDate) } ?: YearMonth.now(clock)
        val start = end.minusMonths(MERCHANT_MONTHS - 1L)
        val movements = transactions.between(start.atDay(1), end.atEndOfMonth()).toMovements(byId)
        return merchantStats(tx.toMovement(byId).counterpartKey(), movements, end)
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

/** The person picker and the person rule question. */
private data class PersonUi(val picking: Boolean = false, val question: PersonQuestion? = null)

private data class Asking(val question: RuleQuestion?, val candidates: List<TransactionWithCategory>?, val person: PersonUi)

private data class Content(
    val item: TransactionWithCategory,
    val refund: RefundInfo?,
    val person: PersonInfo?,
    val people: List<PersonEntity>,
    val rule: RuleEntity?,
    val merchant: MerchantStats?,
)

/** «Nesta loja»: [history] of the months, and this month's (visits, total). */
internal data class MerchantStats(val history: List<MonthTotal>, val thisMonth: Pair<Int, Long>)

/**
 * The shop [key]'s spending in each of the [MERCHANT_MONTHS] months of [movements] ending at
 * [endMonth], with refunds that outweigh a month's spending counted as nothing; and how many
 * spending movements and how much in [endMonth]. Null with spending in fewer than
 * [MERCHANT_MIN_MONTHS] months.
 */
internal fun merchantStats(key: String, movements: List<Movement>, endMonth: YearMonth): MerchantStats? {
    val history = merchantMonthly(movements, key, endMonth, MERCHANT_MONTHS).map { it.copy(cents = it.cents.coerceAtLeast(0)) }
    if (history.count { it.cents > 0 } < MERCHANT_MIN_MONTHS) return null
    val visits = movements.count { it.counterpartKey() == key && YearMonth.from(it.date) == endMonth && it.spendCents() > 0 }
    return MerchantStats(history, visits to history.last().cents)
}

/**
 * What the detail offers about people for [tx] (see [PersonInfo]): its person, or the offer to
 * give it one. A credit linked as a refund ([refund]) cannot be someone's payment too.
 */
internal fun personInfo(tx: TransactionEntity, refund: RefundInfo?, people: List<PersonEntity>): PersonInfo? {
    val personId = tx.personId
    if (personId != null) {
        val person = people.firstOrNull { it.id == personId } ?: return null
        return if (tx.amountCents < 0) {
            PersonInfo.Purchase(person, ownAmountCents(tx.amountCents, personId, tx.personShareCents) - tx.amountCents, -tx.amountCents)
        } else {
            PersonInfo.Payment(person)
        }
    }
    return when {
        // Making it someone's would unlink its refunds: offered again once they are unlinked.
        tx.amountCents < 0 && refund is RefundInfo.Split -> null
        tx.amountCents < 0 -> PersonInfo.OfferPurchase
        tx.amountCents == 0L -> null
        tx.kind == TransactionKind.SALARY || tx.kind == TransactionKind.MEAL_CARD_LOAD -> null
        refund is RefundInfo.RefundOf -> null
        else -> PersonInfo.OfferPayment
    }
}
