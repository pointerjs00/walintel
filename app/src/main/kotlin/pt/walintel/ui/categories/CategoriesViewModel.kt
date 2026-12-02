package pt.walintel.ui.categories

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pt.walintel.categorizing.RuleLearner
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.text.normalize
import pt.walintel.data.BudgetRepository
import pt.walintel.data.CategoryRepository
import pt.walintel.data.CategoryUsage
import pt.walintel.data.db.CategoryEntity
import pt.walintel.di.ApplicationScope
import javax.inject.Inject

/** The categories of one [type], in the user's order. */
data class CategoryGroup(val type: CategoryType, val categories: List<CategoryEntity>)

/** A delete waiting for the user to confirm it, with what it would touch. */
data class PendingDelete(val category: CategoryEntity, val usage: CategoryUsage)

data class CategoriesUiState(
    /** Despesas, Entradas and Fora das contas, in that order; a group may be empty. */
    val groups: List<CategoryGroup> = emptyList(),
    val pendingDelete: PendingDelete? = null,
    /** Category id → monthly limit in cents. */
    val budgets: Map<Long, Long> = emptyMap(),
    /** False until the first answer from the database. */
    val loaded: Boolean = false,
) {
    val categories: List<CategoryEntity> get() = groups.flatMap { it.categories }
}

/** What the editor hands back: a new category ([id] null) or the edit of [id]. */
data class CategoryDraft(
    val id: Long? = null,
    val name: String = "",
    val icon: String = iconCatalog.first(),
    val colorIndex: Int = 0,
    val type: CategoryType = CategoryType.EXPENSE,
    val isBetting: Boolean = false,
)

enum class NameError { EMPTY, TAKEN }

/**
 * Why [name] cannot be used for the category [editingId] (null when new), or null if it can.
 * Names are unique among [existing] (the non-archived ones), ignoring case, accents and spaces.
 */
fun nameError(name: String, editingId: Long?, existing: List<CategoryEntity>): NameError? {
    val key = normalize(name)
    return when {
        key.isEmpty() -> NameError.EMPTY
        existing.any { it.id != editingId && normalize(it.name) == key } -> NameError.TAKEN
        else -> null
    }
}

/**
 * The categories screen. Writes run in the app scope ([appScope]) so a delete and the rules
 * reapplied after it finish even if the user leaves the screen right away.
 */
@HiltViewModel
class CategoriesViewModel @Inject constructor(
    private val categories: CategoryRepository,
    private val learner: RuleLearner,
    private val budgets: BudgetRepository,
    @ApplicationScope private val appScope: CoroutineScope,
) : ViewModel() {
    private val pendingDelete = MutableStateFlow<PendingDelete?>(null)
    private val reorderLock = Mutex()

    val state: StateFlow<CategoriesUiState> = combine(
        categories.observeAll(),
        pendingDelete,
        budgets.observeAll(),
    ) { all, pending, limits ->
        CategoriesUiState(
            groups = CategoryType.entries.map { type -> CategoryGroup(type, all.filter { it.type == type }) },
            pendingDelete = pending,
            budgets = limits,
            loaded = true,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoriesUiState())

    /**
     * Creates or updates the category; does nothing if the name is not valid. A category that
     * stops being an expense loses its budget (budgets are limits on spending).
     */
    fun save(draft: CategoryDraft): Job = appScope.launch {
        val existing = categories.observeAll().first()
        if (nameError(draft.name, draft.id, existing) != null) return@launch
        val name = draft.name.trim()
        val betting = draft.isBetting && draft.type == CategoryType.EXPENSE
        val current = draft.id?.let { id -> existing.firstOrNull { it.id == id } }
        if (current == null) {
            categories.create(name, draft.icon, draft.colorIndex, draft.type, betting)
        } else {
            categories.update(
                current.copy(
                    name = name,
                    icon = draft.icon,
                    colorIndex = draft.colorIndex,
                    type = draft.type,
                    isBetting = betting,
                ),
            )
            if (draft.type != CategoryType.EXPENSE) budgets.remove(current.id)
        }
    }

    /** Sets the monthly limit of [categoryId]; nothing that is not above zero is written. */
    fun setBudget(categoryId: Long, limitCents: Long): Job = appScope.launch {
        if (limitCents > 0) budgets.set(categoryId, limitCents)
    }

    fun removeBudget(categoryId: Long): Job = appScope.launch { budgets.remove(categoryId) }

    /** Gives the categories the order of [ids] (all of them, as shown). */
    fun reorder(ids: List<Long>): Job = appScope.launch(start = CoroutineStart.UNDISPATCHED) {
        // Undispatched, so drops queue on the (fair) lock in the order they happened; one write
        // at a time, and nothing to do if nothing moved.
        reorderLock.withLock {
            if (categories.observeAll().first().map { it.id } != ids) categories.reorder(ids)
        }
    }

    /** Looks up what deleting [category] would touch and asks the user to confirm. */
    fun requestDelete(category: CategoryEntity): Job = viewModelScope.launch {
        pendingDelete.value = PendingDelete(category, categories.usage(category.id))
    }

    fun cancelDelete() {
        pendingDelete.value = null
    }

    /**
     * Deletes the category waiting for confirmation. Its movements end up uncategorized, unless
     * another rule matches them once the rules are reapplied; its rules go with it.
     */
    fun confirmDelete(): Job {
        val pending = pendingDelete.value
        pendingDelete.value = null
        return appScope.launch {
            if (pending == null) return@launch
            // The delete and the reapply commit together.
            learner.thenReapply { categories.delete(pending.category.id) }
        }
    }
}
