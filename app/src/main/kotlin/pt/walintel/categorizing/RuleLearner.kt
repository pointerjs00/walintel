package pt.walintel.categorizing

import androidx.room.withTransaction
import pt.walintel.core.rules.PRIORITY_LEARNED
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.rules.RuleSpec
import pt.walintel.core.rules.RuleSuggestion
import pt.walintel.core.rules.categoryFor
import pt.walintel.core.rules.matches
import pt.walintel.core.rules.ruleFor
import pt.walintel.core.rules.sortedForMatching
import pt.walintel.core.rules.suggestRule
import pt.walintel.core.statement.ParsedDescription
import pt.walintel.core.text.normalize
import pt.walintel.data.RuleRepository
import pt.walintel.data.SQL_CHUNK
import pt.walintel.data.toSpec
import pt.walintel.data.db.RuleEntity
import pt.walintel.data.db.TransactionEntity
import pt.walintel.data.db.WalIntelDatabase
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Categorizes movements by hand and learns rules from it. A movement with `categoryManual = true`
 * is never changed by rules: every rule-driven write here skips manual movements.
 *
 * A credit linked to an expense (a refund) is always in that expense's category, by hand: every
 * write here ends by bringing the linked credits along (`syncLinkedCredits`), in the same
 * transaction. So changing the category of a linked credit itself has no effect until unlinked.
 */
@Singleton
class RuleLearner @Inject constructor(
    private val db: WalIntelDatabase,
    private val rules: RuleRepository,
) {
    private val transactions = db.transactionDao()

    /** The rule to offer for [tx], from its stored kind, merchant and counterparty. */
    fun suggestion(tx: TransactionEntity): RuleSuggestion? =
        suggestRule(tx.parsed())?.let { it.copy(text = normalize(it.text)) }?.takeIf { it.text.isNotEmpty() }

    /**
     * How many non-manual movements (other than [excludeId]) a rule from [s] concerns.
     *
     * Without [targetCategoryId]: every one whose field matches, with the same word-start matching
     * as the rule engine. With it: only those that would actually move into [targetCategoryId] if
     * [categorize] learned the rule now (simulated with the current rules and [categoryFor]).
     */
    suspend fun countSimilar(s: RuleSuggestion, excludeId: Long? = null, targetCategoryId: Long? = null): Int =
        countSimilar(s, setOfNotNull(excludeId), targetCategoryId)

    /** [countSimilar] leaving out every movement in [excludeIds] (e.g. those selected). */
    suspend fun countSimilar(s: RuleSuggestion, excludeIds: Set<Long>, targetCategoryId: Long?): Int {
        val rule = s.copy(text = normalize(s.text))
        if (rule.text.isEmpty()) return 0
        val candidates = transactions.nonManual().filter { it.id !in excludeIds }
        if (targetCategoryId == null) {
            return candidates.count { tx -> rule.matches(tx.parsed(), normalize(tx.description)) }
        }
        val specs = specsWithLearned(rule, targetCategoryId)
        return candidates.count { tx ->
            tx.categoryId != targetCategoryId &&
                categoryFor(tx.parsed(), normalize(tx.description), specs) == targetCategoryId
        }
    }

    /**
     * The current rules, sorted, as they would be after learning [rule] (normalized) →
     * [categoryId].
     */
    private suspend fun specsWithLearned(rule: RuleSuggestion, categoryId: Long): List<RuleSpec> {
        val existing = db.ruleDao().findKindless(rule.text, rule.field)
        val current = rules.specs()
        val specs = if (existing == null) {
            current + RuleSpec(NEW_RULE_ID, rule.text, rule.field, null, categoryId, PRIORITY_LEARNED)
        } else {
            current.map {
                if (it.id == existing.id) {
                    it.copy(categoryId = categoryId, priority = minOf(it.priority, PRIORITY_LEARNED))
                } else {
                    it
                }
            }
        }
        return specs.sortedForMatching()
    }

    /**
     * Recomputes the category of every non-manual movement from the current rules, in one
     * transaction, writing only the rows that change, and brings the linked credits along. Returns
     * how many the rules changed.
     */
    suspend fun reapplyRules(): Int = db.withTransaction {
        val specs = rules.specs().sortedForMatching()
        var changed = 0
        for (tx in transactions.nonManual()) {
            val categoryId = categoryFor(tx.parsed(), normalize(tx.description), specs)
            if (categoryId != tx.categoryId) {
                transactions.setAutomaticCategory(tx.id, categoryId)
                changed++
            }
        }
        transactions.syncLinkedCredits()
        changed
    }

    /**
     * Puts movement [txId] by hand in [categoryId]. With [rule], also learns it (or, when a
     * kind-less rule with the same text and field exists, points that one to [categoryId]) and
     * reapplies the rules. Returns how many other movements changed category.
     */
    suspend fun categorize(txId: Long, categoryId: Long, rule: RuleSuggestion?): Int = db.withTransaction {
        transactions.get(txId) ?: return@withTransaction 0
        transactions.setCategory(txId, categoryId, manual = true)
        if (rule == null || learn(rule, categoryId) == null) {
            transactions.syncLinkedCredits()
            return@withTransaction 0
        }
        reapplyRules()
    }

    /**
     * The rule all of [txs] suggest ([suggestion]: the same text and field), or null when they
     * differ, any has none, or there are none. Credits linked to an expense are left out: their
     * category is the expense's, so it says nothing about a rule.
     */
    suspend fun commonSuggestion(txs: List<TransactionEntity>): RuleSuggestion? {
        val linked = expensesOf(txs.map { it.id })
        val free = txs.filter { it.id !in linked }
        if (free.isEmpty()) return null
        val first = suggestion(free.first()) ?: return null
        return first.takeIf { free.drop(1).all { tx -> suggestion(tx) == first } }
    }

    /** Credit id → id of the expense it refunds, for those of [txIds] that are linked. */
    private suspend fun expensesOf(txIds: Collection<Long>): Map<Long, Long> =
        txIds.chunked(SQL_CHUNK).flatMap { db.refundLinkDao().getMany(it) }.associate { it.creditId to it.expenseId }

    /**
     * Puts the movements [txIds] by hand in [categoryId] and, with [rule], learns it like
     * [categorize]; then reapplies the rules. All in one transaction. Missing ids are skipped.
     *
     * Credits linked to an expense are never written (nor undone) here: they follow their expense,
     * selected or not. With nothing else selected, nothing happens and no rule is learned.
     */
    suspend fun categorizeMany(txIds: Set<Long>, categoryId: Long, rule: RuleSuggestion?): BulkResult = db.withTransaction {
        val before = txIds.chunked(SQL_CHUNK).flatMap { transactions.getMany(it) }
        val expenses = expensesOf(before.map { it.id })
        val skipped = expenses.filterValues { it !in txIds }.keys
        val written = before.filter { it.id !in expenses }
        if (written.isEmpty()) {
            return@withTransaction BulkResult(0, 0, linkedSkipped = skipped.size, undo = BulkUndo(emptyList(), null))
        }
        written.map { it.id }.chunked(SQL_CHUNK).forEach { transactions.setCategoryMany(it, categoryId, manual = true) }
        val ruleUndo = rule?.let { learn(it, categoryId) }
        // The selected are manual now, so whatever the reapply moves is someone else.
        val others = reapplyRules()
        // Read again: the linked credits whose expense is selected went along with it.
        val after = before.map { it.id }.chunked(SQL_CHUNK).flatMap { transactions.getMany(it) }.associateBy { it.id }
        BulkResult(
            changed = before.count { old ->
                val new = after.getValue(old.id)
                old.id !in skipped && (old.categoryId != new.categoryId || old.categoryManual != new.categoryManual)
            },
            others = others,
            linkedSkipped = skipped.size,
            undo = BulkUndo(written.map { PriorCategory(it.id, it.categoryId, it.categoryManual) }, ruleUndo),
        )
    }

    /**
     * Takes back a [categorizeMany]: the rule it created is deleted (or the one it repointed is
     * put back as it was), each movement gets its previous category and manual flag, and the
     * rules are reapplied. All in one transaction.
     */
    suspend fun undo(u: BulkUndo) {
        thenReapply {
            when (val r = u.rule) {
                is RuleUndo.Created -> rules.delete(r.ruleId)
                is RuleUndo.Repointed -> db.ruleDao().update(r.previous)
                null -> Unit
            }
            // One UPDATE … IN per earlier (category, by hand) pair, in blocks SQLite accepts.
            u.previous.groupBy({ it.categoryId to it.manual }, { it.txId }).forEach { (prior, ids) ->
                ids.chunked(SQL_CHUNK).forEach { transactions.setCategoryMany(it, prior.first, prior.second) }
            }
        }
    }

    /**
     * Learns [rule] → [categoryId]: creates it, or points an existing kind-less rule with the same
     * text and field there. Returns how to take it back, or null when [rule] is blank. Call inside
     * a transaction; the caller reapplies the rules.
     */
    private suspend fun learn(rule: RuleSuggestion, categoryId: Long): RuleUndo? {
        val text = normalize(rule.text)
        if (text.isEmpty()) return null
        val existing = db.ruleDao().findKindless(text, rule.field)
        if (existing == null) {
            return RuleUndo.Created(rules.create(text, rule.field, null, categoryId, PRIORITY_LEARNED, RuleOrigin.LEARNED))
        }
        // A default rule the user repoints becomes theirs; a manual one stays manual.
        rules.update(
            existing.copy(
                categoryId = categoryId,
                priority = minOf(existing.priority, PRIORITY_LEARNED),
                origin = if (existing.origin == RuleOrigin.DEFAULT) RuleOrigin.LEARNED else existing.origin,
            ),
        )
        return RuleUndo.Repointed(existing)
    }

    /**
     * Runs [block] (a write to rules or categories) and reapplies the rules in the same
     * transaction, so both commit together or not at all. Returns what [block] returns.
     */
    suspend fun <T> thenReapply(block: suspend () -> T): T = db.withTransaction {
        val result = block()
        reapplyRules()
        result
    }

    /** Hands movement [txId] back to the rules and recomputes its category. */
    suspend fun resetToAutomatic(txId: Long) {
        db.withTransaction {
            transactions.clearManual(txId)
            reapplyRules()
        }
    }
}

/**
 * For each rule in [rules], how many of [movements] it matches on its own (its field at a word
 * start and, if it has one, its kind), with the rule engine's semantics. Pass only the movements
 * left to the rules (non-manual). Keyed by rule id; every rule has an entry.
 */
fun matchCounts(rules: List<RuleSpec>, movements: List<TransactionEntity>): Map<Long, Int> {
    val counts = rules.associate { it.id to 0 }.toMutableMap()
    for (tx in movements) {
        val parsed = tx.parsed()
        val counterparty = normalize(tx.counterparty ?: "")
        val description = normalize(tx.description)
        for (rule in rules) {
            if (rule.matches(parsed, counterparty, description)) counts[rule.id] = counts.getValue(rule.id) + 1
        }
    }
    return counts
}

/**
 * The rule that gives [tx] its category, picked from [rules] as [RuleLearner.reapplyRules] picks
 * it. Null when the category was chosen by hand, when [tx] has none, or when the rule that matches
 * now gives another category (the rules changed and were not reapplied yet).
 */
fun ruleOf(tx: TransactionEntity, rules: List<RuleEntity>): RuleEntity? {
    val categoryId = tx.categoryId
    if (tx.categoryManual || categoryId == null) return null
    val spec = ruleFor(tx.parsed(), normalize(tx.description), rules.map { it.toSpec() }) ?: return null
    return rules.firstOrNull { it.id == spec.id }?.takeIf { it.categoryId == categoryId }
}

/**
 * What [RuleLearner.categorizeMany] did: [changed] of the selected movements changed (category or
 * by-hand flag), [others] more moved with the rule learned, and [undo] takes it all back.
 * [linkedSkipped] selected credits are linked to an expense that was not selected, so they were
 * left alone.
 */
data class BulkResult(val changed: Int, val others: Int, val linkedSkipped: Int, val undo: BulkUndo)

/** Everything [RuleLearner.undo] needs: each movement written as it was, and the rule change. */
data class BulkUndo(val previous: List<PriorCategory>, val rule: RuleUndo?)

data class PriorCategory(val txId: Long, val categoryId: Long?, val manual: Boolean)

sealed interface RuleUndo {
    data class Created(val ruleId: Long) : RuleUndo

    /** An existing rule was pointed elsewhere; [previous] is it before. */
    data class Repointed(val previous: RuleEntity) : RuleUndo
}

/** Sorts after every stored rule on a full tie, as a freshly inserted rule would. */
private const val NEW_RULE_ID = Long.MAX_VALUE

private fun TransactionEntity.parsed() = ParsedDescription(kind, merchant, counterparty, code)
