package pt.walintel.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import pt.walintel.categorizing.RuleLearner
import pt.walintel.data.db.PersonEntity
import pt.walintel.data.db.PersonRuleEntity
import pt.walintel.data.db.WalIntelDatabase
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The people the user settles up with, and whose movements are theirs: a purchase (or part of
 * one, [setShare]) they owe, or a payment from them. What they owe is
 * [personBalances][pt.walintel.core.analysis.personBalances] in the analysis.
 */
@Singleton
class PersonRepository @Inject constructor(
    private val db: WalIntelDatabase,
    private val learner: RuleLearner,
) {
    private val dao = db.personDao()
    private val transactions = db.transactionDao()
    private val links = db.refundLinkDao()

    /** Everyone, by name. */
    fun observeAll(): Flow<List<PersonEntity>> = dao.observeAll().distinctUntilChanged()

    /**
     * Creates the person named [name] (trimmed) and returns their id; a person already named so
     * (ignoring ASCII case) is returned instead of a twin.
     *
     * @throws IllegalArgumentException when [name] is blank.
     */
    suspend fun create(name: String): Long {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "A person needs a name" }
        return db.withTransaction { dao.named(clean)?.id ?: dao.insert(PersonEntity(name = clean)) }
    }

    /** Deletes person [id] (and their rules) unless a movement is theirs; whether it did. */
    suspend fun delete(id: Long): Boolean = db.withTransaction {
        if (transactions.countForPerson(id) > 0) return@withTransaction false
        dao.delete(id)
        true
    }

    /**
     * Makes the movements [txIds] [personId]'s for their whole amount (none, if null). Refund links
     * do not survive it, so nothing counts twice: a credit linked as a refund cannot be someone's
     * payment too, and the refunds of an expense now someone's would still lower the user's
     * spending while the person is charged the whole amount. Those credits are unlinked first and
     * handed back to the rules, as [RefundRepository.unlink] does. Clearing ([personId] null)
     * unlinks nothing. One transaction.
     */
    suspend fun assign(txIds: Collection<Long>, personId: Long?) {
        db.withTransaction {
            val chunks = txIds.chunked(SQL_CHUNK)
            val linked = chunks.flatMap { links.getMany(it) + links.forExpenses(it) }.map { it.creditId }.distinct()
            if (personId == null || linked.isEmpty()) {
                setPerson(txIds, personId)
            } else {
                learner.thenReapply {
                    for (creditId in linked) {
                        links.delete(creditId)
                        transactions.setCategory(creditId, categoryId = null, manual = false)
                    }
                    setPerson(txIds, personId)
                }
            }
        }
    }

    /** Those of debits [expenseIds] that have refunds linked to them. */
    suspend fun withRefunds(expenseIds: Collection<Long>): Set<Long> =
        expenseIds.chunked(SQL_CHUNK).flatMap { links.forExpenses(it) }.mapTo(mutableSetOf()) { it.expenseId }

    private suspend fun setPerson(txIds: Collection<Long>, personId: Long?) =
        txIds.chunked(SQL_CHUNK).forEach { transactions.setPerson(it, personId) }

    /**
     * The part of purchase [txId] its person owes; null is the whole amount. One transaction.
     *
     * @throws IllegalArgumentException when [cents] is negative, or [txId] is not a debit of someone
     * without refunds linked to it (a refund would still lower the user's spending while the person
     * is charged for it).
     */
    suspend fun setShare(txId: Long, cents: Long?) {
        require(cents == null || cents >= 0) { "A share cannot be negative" }
        db.withTransaction {
            val tx = transactions.get(txId)
            require(tx != null && tx.amountCents < 0 && tx.personId != null) { "Movement $txId is not someone's purchase" }
            require(links.forExpenses(listOf(txId)).isEmpty()) { "Movement $txId has refunds linked" }
            transactions.setPersonShare(txId, cents)
        }
    }

    /** New credits from [counterpartyKey] are payments from [personId] (replacing an earlier rule). */
    suspend fun addRule(counterpartyKey: String, personId: Long) {
        db.personRuleDao().upsert(PersonRuleEntity(counterpartyKey, personId))
    }
}
