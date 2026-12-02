package pt.walintel.ui.rules

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.walintel.categorizing.RuleLearner
import pt.walintel.categorizing.matchCounts
import pt.walintel.core.rules.PRIORITY_LEARNED
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.text.normalize
import pt.walintel.data.CategoryRepository
import pt.walintel.data.RuleRepository
import pt.walintel.data.TransactionRepository
import pt.walintel.data.db.CategoryEntity
import pt.walintel.data.db.RuleEntity
import pt.walintel.data.toSpec
import pt.walintel.di.ApplicationScope
import pt.walintel.di.DefaultDispatcher
import javax.inject.Inject

/** A rule as listed: its category and how many movements left to the rules it matches. */
data class RuleRow(val rule: RuleEntity, val category: CategoryEntity, val matches: Int)

data class RulesUiState(
    /** In matching order. */
    val rows: List<RuleRow> = emptyList(),
    /** The categories a rule can point to (non-archived), in the user's order. */
    val categories: List<CategoryEntity> = emptyList(),
    val loaded: Boolean = false,
)

/**
 * What the rule editor hands back: a new rule ([id] null) or the edit of [id]. A rule with a
 * [kind] only matches movements of that kind; its text may then be empty (e.g. every salary).
 */
data class RuleDraft(
    val id: Long? = null,
    val text: String = "",
    val field: RuleField = RuleField.MERCHANT,
    val categoryId: Long? = null,
    val kind: TransactionKind? = null,
) {
    /** Has something to match (text or kind) and a category to give. */
    val isComplete: Boolean get() = (normalize(text).isNotEmpty() || kind != null) && categoryId != null

    /** Whether another of [existing] already has this normalized text, field and kind. */
    fun duplicates(existing: List<RuleEntity>): Boolean =
        existing.any { it.id != id && it.text == normalize(text) && it.field == field && it.kind == kind }
}

/**
 * The rules screen. The match counts are computed for the whole list on [computeDispatcher]
 * each time the rules or the movements change. Every write reapplies the rules (manual
 * movements are never touched) and runs in the app scope, so it finishes even if the user leaves.
 */
@HiltViewModel
class RulesViewModel @Inject constructor(
    private val rules: RuleRepository,
    categories: CategoryRepository,
    transactions: TransactionRepository,
    private val learner: RuleLearner,
    @ApplicationScope private val appScope: CoroutineScope,
    @DefaultDispatcher computeDispatcher: CoroutineDispatcher,
) : ViewModel() {
    val state: StateFlow<RulesUiState> = combine(
        rules.observeAll(),
        transactions.observeNonManual(),
        categories.observeAll(),
    ) { all, movements, cats ->
        val counts = matchCounts(all.map { it.rule.toSpec() }, movements)
        RulesUiState(
            rows = all.map { RuleRow(it.rule, it.category, counts.getValue(it.rule.id)) },
            categories = cats,
            loaded = true,
        )
    }.flowOn(computeDispatcher).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RulesUiState())

    /**
     * Creates the rule (the user's own: origin MANUAL, learned priority) or updates it. An edited
     * rule becomes the user's, and keeps a priority at least as strong as a learned one.
     */
    fun save(draft: RuleDraft): Job = appScope.launch {
        val categoryId = draft.categoryId ?: return@launch
        if (!draft.isComplete) return@launch
        val existing = rules.observeAll().first().map { it.rule }
        if (draft.duplicates(existing)) return@launch
        val current = draft.id?.let { id -> existing.firstOrNull { it.id == id } ?: return@launch }
        // The write and the reapply commit together.
        learner.thenReapply {
            if (current == null) {
                rules.create(draft.text, draft.field, draft.kind, categoryId, PRIORITY_LEARNED, RuleOrigin.MANUAL)
            } else {
                rules.update(
                    current.copy(
                        text = draft.text,
                        field = draft.field,
                        kind = draft.kind,
                        categoryId = categoryId,
                        origin = RuleOrigin.MANUAL,
                        priority = minOf(current.priority, PRIORITY_LEARNED),
                    ),
                )
            }
        }
    }

    fun delete(id: Long): Job = appScope.launch {
        learner.thenReapply { rules.delete(id) }
    }
}
