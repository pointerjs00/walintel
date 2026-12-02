package pt.walintel.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import pt.walintel.core.rules.RuleField
import java.time.LocalDate

@Dao
interface TransactionDao {
    /** Rows whose `key` already exists are skipped; their returned id is -1. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(transactions: List<TransactionEntity>): List<Long>

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun get(id: Long): TransactionEntity?

    /**
     * Keep [ids] under SQLite's bound-variable limit (999 on older Android); see the repository.
     */
    @Query("SELECT * FROM transactions WHERE id IN (:ids)")
    suspend fun getMany(ids: List<Long>): List<TransactionEntity>

    /** Every movement booked between [from] and [to] (inclusive), by day and order in the day. */
    @Query("SELECT * FROM transactions WHERE bookingDate BETWEEN :from AND :to ORDER BY bookingDate, orderInDay, id")
    suspend fun between(from: LocalDate, to: LocalDate): List<TransactionEntity>

    @Query("UPDATE transactions SET orderInDay = :orderInDay WHERE id = :id")
    suspend fun setOrderInDay(id: Long, orderInDay: Int)

    /**
     * [pattern] is already normalized and LIKE-escaped with '\'; empty means no text filter.
     * [fromDay]/[toDay] are inclusive epoch days. [sign] is 1 (in), -1 (out) or null (both).
     * [excludedKinds] are [TransactionKind][pt.walintel.core.statement.TransactionKind] names left
     * out (only when [anyExcluded]); [unlinkedOnly] leaves out the credits linked to an expense.
     */
    @Transaction
    @Query(
        """
        SELECT * FROM transactions
        WHERE (:pattern = '' OR searchText LIKE '%' || :pattern || '%' ESCAPE '\')
          AND (:categoryId IS NULL OR categoryId = :categoryId)
          AND (:uncategorizedOnly = 0 OR categoryId IS NULL)
          AND (:fromDay IS NULL OR bookingDate >= :fromDay)
          AND (:toDay IS NULL OR bookingDate <= :toDay)
          AND (:sign IS NULL OR amountCents * :sign > 0)
          AND (:anyExcluded = 0 OR kind NOT IN (:excludedKinds))
          AND (:unlinkedOnly = 0 OR id NOT IN (SELECT creditId FROM refund_links))
        ORDER BY bookingDate DESC, orderInDay DESC, id DESC
        """,
    )
    fun observe(
        pattern: String,
        categoryId: Long?,
        uncategorizedOnly: Boolean,
        fromDay: Long?,
        toDay: Long?,
        sign: Int?,
        anyExcluded: Boolean,
        excludedKinds: List<String>,
        unlinkedOnly: Boolean,
    ): Flow<List<TransactionWithCategory>>

    /** Movement [id] with its category; null once it no longer exists. */
    @Transaction
    @Query("SELECT * FROM transactions WHERE id = :id")
    fun observeOne(id: Long): Flow<TransactionWithCategory?>

    /** Every movement, oldest first (bookingDate, orderInDay, id); emits again on any change. */
    @Query("SELECT * FROM transactions ORDER BY bookingDate, orderInDay, id")
    fun observeAll(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions ORDER BY bookingDate DESC, orderInDay DESC, id DESC LIMIT 1")
    fun observeLatest(): Flow<TransactionEntity?>

    @Query("SELECT COUNT(*) FROM transactions WHERE categoryId IS NULL")
    fun observeUncategorizedCount(): Flow<Int>

    /** Distinct "yyyy-MM" of bookingDate (stored as epoch day), ascending. */
    @Query(
        """
        SELECT DISTINCT strftime('%Y-%m', bookingDate * 86400, 'unixepoch') AS month
        FROM transactions ORDER BY month
        """,
    )
    fun observeMonths(): Flow<List<String>>

    @Query("UPDATE transactions SET categoryId = :categoryId, categoryManual = :manual WHERE id = :id")
    suspend fun setCategory(id: Long, categoryId: Long?, manual: Boolean)

    /**
     * [setCategory] for every movement in [ids]; keep [ids] under SQLite's bound-variable limit.
     */
    @Query("UPDATE transactions SET categoryId = :categoryId, categoryManual = :manual WHERE id IN (:ids)")
    suspend fun setCategoryMany(ids: List<Long>, categoryId: Long?, manual: Boolean)

    /** Every movement whose category is left to the rules. */
    @Query("SELECT * FROM transactions WHERE categoryManual = 0")
    suspend fun nonManual(): List<TransactionEntity>

    /** [nonManual] as a flow: emits again whenever the movements change. */
    @Query("SELECT * FROM transactions WHERE categoryManual = 0")
    fun observeNonManual(): Flow<List<TransactionEntity>>

    /** Sets a rule-given category; never touches a manually categorized movement. */
    @Query("UPDATE transactions SET categoryId = :categoryId WHERE id = :id AND categoryManual = 0")
    suspend fun setAutomaticCategory(id: Long, categoryId: Long?)

    @Query("UPDATE transactions SET categoryManual = 0 WHERE id = :id")
    suspend fun clearManual(id: Long)

    @Query("UPDATE transactions SET note = :note, searchText = :searchText WHERE id = :id")
    suspend fun setNote(id: Long, note: String?, searchText: String)

    @Query("UPDATE transactions SET categoryManual = 0 WHERE categoryId = :categoryId")
    suspend fun clearManualFor(categoryId: Long)

    @Query("SELECT COUNT(*) FROM transactions WHERE categoryId = :categoryId")
    suspend fun countFor(categoryId: Long): Int

    /**
     * Puts every linked credit, by hand, in the category its expense has now (or none). Run it at
     * the end of every transaction that can change a category, after the last such write; only
     * credits that differ are written.
     */
    @Query(
        """
        UPDATE transactions SET categoryManual = 1, categoryId = (
            SELECT expense.categoryId FROM refund_links
            JOIN transactions AS expense ON expense.id = refund_links.expenseId
            WHERE refund_links.creditId = transactions.id
        )
        WHERE id IN (
            SELECT credit.id FROM refund_links
            JOIN transactions AS credit ON credit.id = refund_links.creditId
            JOIN transactions AS expense ON expense.id = refund_links.expenseId
            WHERE credit.categoryManual = 0 OR credit.categoryId IS NOT expense.categoryId
        )
        """,
    )
    suspend fun syncLinkedCredits()
}

@Dao
interface CategoryDao {
    @Insert
    suspend fun insert(category: CategoryEntity): Long

    @Insert
    suspend fun insertAll(categories: List<CategoryEntity>): List<Long>

    @Update
    suspend fun update(category: CategoryEntity)

    @Query("SELECT * FROM categories WHERE :includeArchived OR archived = 0 ORDER BY sortOrder, id")
    fun observeAll(includeArchived: Boolean): Flow<List<CategoryEntity>>

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun count(): Int

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM categories")
    suspend fun maxSortOrder(): Int

    @Query("UPDATE categories SET sortOrder = :sortOrder WHERE id = :id")
    suspend fun setSortOrder(id: Long, sortOrder: Int)

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface RuleDao {
    @Insert
    suspend fun insert(rule: RuleEntity): Long

    @Insert
    suspend fun insertAll(rules: List<RuleEntity>): List<Long>

    @Update
    suspend fun update(rule: RuleEntity)

    @Query("DELETE FROM rules WHERE id = :id")
    suspend fun delete(id: Long)

    @Transaction
    @Query("SELECT * FROM rules ORDER BY priority, LENGTH(text) DESC, id")
    fun observeAll(): Flow<List<RuleWithCategory>>

    @Query("SELECT * FROM rules")
    suspend fun getAll(): List<RuleEntity>

    /** A kind-less rule with exactly this (normalized) text and field, if any. */
    @Query("SELECT * FROM rules WHERE text = :text AND field = :field AND kind IS NULL ORDER BY id LIMIT 1")
    suspend fun findKindless(text: String, field: RuleField): RuleEntity?

    @Query("SELECT COUNT(*) FROM rules")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM rules WHERE categoryId = :categoryId")
    suspend fun countFor(categoryId: Long): Int
}

@Dao
interface ImportDao {
    @Insert
    suspend fun insert(entity: ImportEntity): Long

    @Update
    suspend fun update(entity: ImportEntity)

    @Query("SELECT * FROM imports ORDER BY importedAt DESC, id DESC")
    fun observeAll(): Flow<List<ImportEntity>>
}

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budgets")
    fun observeAll(): Flow<List<BudgetEntity>>

    @Upsert
    suspend fun upsert(budget: BudgetEntity)

    @Query("DELETE FROM budgets WHERE categoryId = :categoryId")
    suspend fun delete(categoryId: Long)
}

@Dao
interface RefundLinkDao {
    @Query("SELECT * FROM refund_links")
    fun observeAll(): Flow<List<RefundLinkEntity>>

    @Query("SELECT * FROM refund_links WHERE creditId = :creditId")
    suspend fun get(creditId: Long): RefundLinkEntity?

    /** The links of the credits in [creditIds]; keep them under SQLite's bound-variable limit. */
    @Query("SELECT * FROM refund_links WHERE creditId IN (:creditIds)")
    suspend fun getMany(creditIds: List<Long>): List<RefundLinkEntity>

    @Upsert
    suspend fun upsert(link: RefundLinkEntity)

    @Query("DELETE FROM refund_links WHERE creditId = :creditId")
    suspend fun delete(creditId: Long)
}

@Dao
interface RecurringStateDao {
    @Query("SELECT * FROM recurring_states")
    fun observeAll(): Flow<List<RecurringStateEntity>>

    @Upsert
    suspend fun upsert(state: RecurringStateEntity)
}

@Dao
interface DismissedTipDao {
    @Query("SELECT * FROM dismissed_tips")
    fun observeAll(): Flow<List<DismissedTipEntity>>

    @Upsert
    suspend fun upsert(tip: DismissedTipEntity)

    @Query("DELETE FROM dismissed_tips WHERE `key` != :kept")
    suspend fun deleteAllExcept(kept: String)
}
