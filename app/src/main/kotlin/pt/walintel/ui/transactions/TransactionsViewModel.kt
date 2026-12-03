package pt.walintel.ui.transactions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.walintel.categorizing.BulkUndo
import pt.walintel.categorizing.RuleLearner
import pt.walintel.core.analysis.PersonBalance
import pt.walintel.core.analysis.PersonItem
import pt.walintel.core.analysis.personBalances
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.rules.RuleSuggestion
import pt.walintel.core.statement.Account
import pt.walintel.data.CategoryRepository
import pt.walintel.data.Direction
import pt.walintel.data.PersonRepository
import pt.walintel.data.TransactionFilter
import pt.walintel.data.TransactionRepository
import pt.walintel.data.db.CategoryEntity
import pt.walintel.data.db.PersonEntity
import pt.walintel.di.ApplicationScope
import pt.walintel.di.DefaultDispatcher
import pt.walintel.ui.categories.CategoryDraft
import pt.walintel.ui.categories.nameError
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

/** How long typing must pause before the search runs. */
internal const val SEARCH_DEBOUNCE_MS = 250L

data class TransactionsUiState(
    val groups: List<DayGroup> = emptyList(),
    /** The filter [groups] were found with. */
    val filter: TransactionFilter = TransactionFilter(),
    val uncategorizedCount: Int = 0,
    /** Months with data, ascending. */
    val months: List<YearMonth> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val today: LocalDate = LocalDate.MIN,
    /** False until the first answer from the database, so nothing (not even "empty") flashes. */
    val loaded: Boolean = false,
    /** Everyone, by name (the person chip's name and the selection's «É de…»). */
    val people: List<PersonEntity> = emptyList(),
    /** Where the user stands with the person [filter] keeps; null without one. */
    val person: PersonSummary? = null,
) {
    /** Whether there is any movement at all, whatever the filter. */
    val hasData: Boolean get() = months.isNotEmpty()
}

/**
 * [person]'s balance over their whole history (whatever else the filter narrows). Only a person
 * with no movements ([hasMovements] false) can be deleted.
 */
data class PersonSummary(val person: PersonEntity, val balance: PersonBalance, val hasMovements: Boolean)

/** Whether Análise's «por ligar» narrowing is on: shown as its own chip. */
val TransactionFilter.isToLink: Boolean
    get() = excludeKinds.isNotEmpty() || unlinkedOnly

/** «Por ligar» narrows to nobody's credits too ([TransactionFilter.noPerson], which has no chip of its own). */
internal fun TransactionFilter.withoutToLink() = copy(excludeKinds = emptySet(), unlinkedOnly = false, noPerson = false)

/** Whether anything narrows the list. */
val TransactionFilter.isActive: Boolean
    get() = text.isNotBlank() || categoryId != null || uncategorizedOnly || month != null || direction != null ||
        account != null || personId != null || noPerson || isToLink

private data class Found(val filter: TransactionFilter, val groups: List<DayGroup>)

/**
 * Today's date by [clock], emitted now and again just after each midnight, so «Hoje» and «Ontem»
 * move on while the screen stays open.
 */
internal fun daysOf(clock: Clock): Flow<LocalDate> = flow {
    while (true) {
        val now = LocalDateTime.now(clock)
        emit(now.toLocalDate())
        val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay()
        delay(Duration.between(now, nextMidnight).toMillis() + 1)
    }
}.distinctUntilChanged()

private data class Lookups(
    val uncategorized: Int,
    val months: List<YearMonth>,
    val categories: List<CategoryEntity>,
    val people: List<PersonEntity>,
)

/**
 * The movements list. It opens with [initialFilter] (from the route) and narrows it from the
 * screen; the text search waits [SEARCH_DEBOUNCE_MS] after the last keystroke (clearing it is
 * immediate). The list is grouped by day on [computeDispatcher], off the main thread.
 *
 * Several movements can be selected ([selection]) and categorized at once: [categorizeSelection]
 * opens the picker, [pickForSelection] asks about a rule when they all suggest the same one, and
 * the write (and its [undo]) runs in [appScope] so it finishes even if the user leaves.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel(assistedFactory = TransactionsViewModel.Factory::class)
class TransactionsViewModel @AssistedInject constructor(
    @Assisted initialFilter: TransactionFilter,
    private val transactions: TransactionRepository,
    private val categories: CategoryRepository,
    private val learner: RuleLearner,
    private val people: PersonRepository,
    @ApplicationScope private val appScope: CoroutineScope,
    clock: Clock,
    @DefaultDispatcher private val computeDispatcher: CoroutineDispatcher,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(initialFilter: TransactionFilter): TransactionsViewModel
    }

    /** Everything but the text, which goes through [query]. */
    private val chips = MutableStateFlow(initialFilter.copy(text = ""))
    private val query = MutableStateFlow(initialFilter.text)

    private val filter = combine(
        chips,
        query.debounce { if (it.isBlank()) 0L else SEARCH_DEBOUNCE_MS },
    ) { f, text -> f.copy(text = text.trim()) }.distinctUntilChanged()

    private val found = filter.flatMapLatest { f ->
        transactions.observe(f)
            .map { items -> Found(f, groupByDay(items)) }
            .flowOn(computeDispatcher)
    }

    private val lookups = combine(
        transactions.observeUncategorizedCount(),
        transactions.observeMonthsWithData(),
        categories.observeAll(),
        people.observeAll(),
        ::Lookups,
    )

    /** The person the chips keep: all their movements, whatever else narrows the list. */
    private val personMovements: Flow<Pair<Long, List<PersonItem>>?> =
        chips.map { it.personId }.distinctUntilChanged().flatMapLatest { id ->
            if (id == null) {
                flowOf(null)
            } else {
                transactions.observe(TransactionFilter(personId = id)).map { items ->
                    id to items.map { PersonItem(id, it.transaction.amountCents, it.transaction.personShareCents) }
                }
            }
        }

    val state: StateFlow<TransactionsUiState> = combine(found, lookups, daysOf(clock), personMovements) { f, c, today, mine ->
        TransactionsUiState(
            groups = f.groups,
            filter = f.filter,
            uncategorizedCount = c.uncategorized,
            months = c.months,
            categories = c.categories,
            today = today,
            loaded = true,
            people = c.people,
            person = mine?.let { (id, items) ->
                c.people.firstOrNull { it.id == id }?.let { person ->
                    PersonSummary(person, personBalances(items).firstOrNull() ?: PersonBalance(id, 0, 0), items.isNotEmpty())
                }
            },
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        TransactionsUiState(filter = initialFilter, today = LocalDate.now(clock)),
    )

    fun setQuery(q: String) {
        query.value = q
    }

    /**
     * Changes the chips. «Por ligar» narrows «Por classificar» + «Entradas», so it goes when
     * either of those is turned off; month and text keep it.
     */
    private fun editChips(change: (TransactionFilter) -> TransactionFilter) = chips.update {
        val f = change(it)
        if (f.uncategorizedOnly && f.direction == Direction.IN) f else f.withoutToLink()
    }

    /** Closes the «Por ligar» chip. */
    fun clearToLink() = chips.update { it.withoutToLink() }

    // "Por classificar" and a category exclude each other: choosing one drops the other.

    fun toggleUncategorized() = editChips {
        val on = !it.uncategorizedOnly
        it.copy(uncategorizedOnly = on, categoryId = if (on) null else it.categoryId)
    }

    fun setCategory(id: Long?) = editChips {
        it.copy(categoryId = id, uncategorizedOnly = it.uncategorizedOnly && id == null)
    }

    fun setMonth(m: YearMonth?) = editChips { it.copy(month = m) }

    fun setDirection(d: Direction?) = editChips { it.copy(direction = d) }

    fun setAccount(a: Account?) = editChips { it.copy(account = a) }

    /** Takes off the person chip: everyone's movements again. */
    fun clearPerson() = editChips { it.copy(personId = null) }

    /**
     * Deletes the person the list keeps, if they have no movements (the menu only offers it then),
     * and takes their chip off with them.
     */
    fun deletePerson() {
        val id = chips.value.personId ?: return
        appScope.launch {
            if (people.delete(id)) editChips { if (it.personId == id) it.copy(personId = null) else it }
        }
    }

    fun clearFilters() {
        chips.value = TransactionFilter()
        query.value = ""
    }

    // Selection. It survives filter changes: search «UBER», select all, then search something else.

    private val _selection = MutableStateFlow<Set<Long>>(emptySet())

    /** The selected movements; empty when not selecting. */
    val selection: StateFlow<Set<Long>> = _selection.asStateFlow()

    private val _bulk = MutableStateFlow(BulkUiState())

    /** The picker and rule question for the selection. */
    val bulk: StateFlow<BulkUiState> = _bulk.asStateFlow()

    private val _events = Channel<TransactionsEvent>(Channel.BUFFERED)

    /** One-off results for the screen (snackbar, haptics). */
    val events: Flow<TransactionsEvent> = _events.receiveAsFlow()

    fun startSelection(id: Long) = _selection.update { it + id }

    /** Selects or deselects [id]; deselecting the last one leaves selection mode. */
    fun toggle(id: Long) = _selection.update { if (id in it) it - id else it + id }

    /** Adds every movement the list shows now (with the current search and filters). */
    fun selectAllVisible() = _selection.update { selected ->
        selected + state.value.groups.flatMap { g -> g.items.map { it.transaction.id } }
    }

    fun clearSelection() {
        _selection.value = emptySet()
        _bulk.value = BulkUiState()
    }

    fun categorizeSelection() {
        if (_selection.value.isNotEmpty()) _bulk.update { it.copy(picking = true) }
    }

    fun closeBulkPicker() = _bulk.update { it.copy(picking = false) }

    /** «É de…»: the person picker for the selection. */
    fun assignSelection() {
        if (_selection.value.isNotEmpty()) _bulk.update { it.copy(pickingPerson = true) }
    }

    fun closePersonPicker() = _bulk.update { it.copy(pickingPerson = false) }

    /**
     * Makes the selected purchases [personId]'s, whole. Credits are left as they are (a payment is
     * marked one at a time, from its detail), and so are purchases with refunds linked (assigning
     * would unlink them); the snackbar says how many.
     */
    fun pickPersonForSelection(personId: Long) {
        _bulk.update { it.copy(pickingPerson = false) }
        val ids = _selection.value
        if (ids.isEmpty()) return
        clearSelection()
        appScope.launch {
            val (debits, others) = transactions.get(ids).partition { it.amountCents < 0 }
            val refunded = people.withRefunds(debits.map { it.id })
            val assigned = debits.map { it.id }.filterNot { it in refunded }
            if (assigned.isNotEmpty()) people.assign(assigned, personId)
            _events.send(TransactionsEvent.Assigned(assigned.size, others.count { it.amountCents > 0 }, refunded.size))
        }
    }

    /** Creates a person from the picker's «Nova pessoa» and gives them the selection. */
    fun createPersonForSelection(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { pickPersonForSelection(people.create(name)) }
    }

    /**
     * Chooses [categoryId] for the selection. When every selected movement suggests the same rule
     * it asks first (see [answerBulk]); otherwise it categorizes them right away.
     */
    fun pickForSelection(categoryId: Long) {
        _bulk.update { it.copy(picking = false) }
        val ids = _selection.value
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val suggestion = learner.commonSuggestion(transactions.get(ids))
            // The user may have changed the selection in the meantime: then nothing happens.
            if (suggestion == null) {
                if (_selection.value == ids) categorize(ids, categoryId, null)
                return@launch
            }
            val name = categories.observeAll().first().firstOrNull { it.id == categoryId }?.name ?: return@launch
            val similar = learner.countSimilar(suggestion, excludeIds = ids, targetCategoryId = categoryId)
            if (_selection.value == ids) {
                _bulk.update { it.copy(question = BulkQuestion(ids, categoryId, name, suggestion, similar)) }
            }
        }
    }

    /** Answers the question: [always] learns the rule, otherwise only the selected change. */
    fun answerBulk(always: Boolean) {
        val q = _bulk.value.question ?: return
        _bulk.update { it.copy(question = null) }
        categorize(q.txIds, q.categoryId, if (always) q.suggestion else null)
    }

    /** Dismissing the question changes nothing; the selection stays. */
    fun dismissBulkQuestion() = _bulk.update { it.copy(question = null) }

    /** Creates a category from the picker's «Nova» and chooses it for the selection. */
    fun createCategoryForSelection(draft: CategoryDraft) {
        viewModelScope.launch {
            val existing = categories.observeAll().first()
            if (nameError(draft.name, null, existing) != null) return@launch
            val betting = draft.isBetting && draft.type == CategoryType.EXPENSE
            val id = categories.create(draft.name.trim(), draft.icon, draft.colorIndex, draft.type, betting)
            pickForSelection(id)
        }
    }

    private fun categorize(ids: Set<Long>, categoryId: Long, rule: RuleSuggestion?) {
        clearSelection()
        appScope.launch {
            val result = learner.categorizeMany(ids, categoryId, rule)
            _events.send(TransactionsEvent.Categorized(result.changed + result.others, result.linkedSkipped, result.undo))
        }
    }

    /** Takes back a bulk categorization (from the snackbar's «Desfazer»). */
    fun undo(u: BulkUndo) {
        appScope.launch { learner.undo(u) }
    }
}

/**
 * The question asked after choosing [categoryId] for the selected [txIds], which all suggest
 * [suggestion]: learn it as a rule? [similar] other movements would move with it.
 */
data class BulkQuestion(
    val txIds: Set<Long>,
    val categoryId: Long,
    val categoryName: String,
    val suggestion: RuleSuggestion,
    val similar: Int,
)

data class BulkUiState(val picking: Boolean = false, val question: BulkQuestion? = null, val pickingPerson: Boolean = false)

sealed interface TransactionsEvent {
    /**
     * [count] movements changed category (the selected and those the rule moved); [undo] puts them
     * back. [linkedSkipped] selected credits stayed with their expense.
     */
    data class Categorized(val count: Int, val linkedSkipped: Int, val undo: BulkUndo) : TransactionsEvent

    /**
     * [count] selected purchases are now someone's; [creditsSkipped] selected credits and
     * [refundedSkipped] selected purchases with refunds linked were left alone.
     */
    data class Assigned(val count: Int, val creditsSkipped: Int, val refundedSkipped: Int) : TransactionsEvent
}
