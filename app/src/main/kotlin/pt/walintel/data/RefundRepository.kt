package pt.walintel.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import pt.walintel.categorizing.RuleLearner
import pt.walintel.data.db.RefundLinkEntity
import pt.walintel.data.db.WalIntelDatabase
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Links a credit to the expense it refunds. Linking and unlinking only change that credit; while
 * linked, it follows its expense's category
 * ([syncLinkedCredits][pt.walintel.data.db.TransactionDao.syncLinkedCredits]);
 * deleting either movement deletes the link (CASCADE), and reimporting keeps the movement ids, so
 * links survive it.
 */
@Singleton
class RefundRepository @Inject constructor(
    private val db: WalIntelDatabase,
    private val learner: RuleLearner,
) {
    private val dao = db.refundLinkDao()
    private val transactions = db.transactionDao()

    /** Credit id → id of the expense it refunds. */
    fun observeAll(): Flow<Map<Long, Long>> =
        dao.observeAll().map { links -> links.associate { it.creditId to it.expenseId } }

    /**
     * Links credit [creditId] to expense [expenseId] (replacing an earlier link of that credit) and
     * puts the credit, by hand, in the expense's category (none yet, if the expense has none: it
     * follows once the expense gets one). One transaction.
     *
     * Any credit can be linked, also one that already has a category, given by a rule or chosen by
     * hand: linking is the user's own choice, so that category is replaced. It is not kept:
     * [unlink] hands the credit to the rules, which decide its category again.
     *
     * @throws IllegalArgumentException unless [creditId] is a credit (amount > 0) of nobody (not a
     * person's payment) and [expenseId] a debit (amount < 0) of nobody that both exist: a purchase
     * that is (even partly) someone's is settled with them, so a refund of it would count twice.
     */
    suspend fun link(creditId: Long, expenseId: Long) {
        db.withTransaction {
            val credit = transactions.get(creditId)
            val expense = transactions.get(expenseId)
            require(credit != null && credit.amountCents > 0) { "Movement $creditId is not a credit" }
            require(credit.personId == null) { "Movement $creditId is a payment from someone" }
            require(expense != null && expense.amountCents < 0) { "Movement $expenseId is not a debit" }
            require(expense.personId == null) { "Movement $expenseId is someone's purchase" }
            dao.upsert(RefundLinkEntity(creditId, expenseId))
            transactions.syncLinkedCredits()
        }
    }

    /**
     * Removes the link of credit [creditId] and hands the credit back to the rules: uncategorized
     * and not by hand, then the rules are reapplied (all in one transaction). A credit without a
     * link is left as it is.
     */
    suspend fun unlink(creditId: Long) {
        learner.thenReapply {
            if (dao.get(creditId) != null) {
                dao.delete(creditId)
                transactions.setCategory(creditId, categoryId = null, manual = false)
            }
        }
    }
}
