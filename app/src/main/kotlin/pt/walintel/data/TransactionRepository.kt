package pt.walintel.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import pt.walintel.core.importing.runningBalances
import pt.walintel.core.statement.Account
import pt.walintel.core.text.normalize
import pt.walintel.data.db.TransactionEntity
import pt.walintel.data.db.TransactionWithCategory
import pt.walintel.data.db.WalIntelDatabase
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject
import javax.inject.Singleton

/** The text that [TransactionFilter.text] is matched against. */
fun searchTextFor(description: String, counterparty: String?, note: String?): String =
    normalize(listOfNotNull(description, counterparty, note).joinToString(" "))

/** Normalizes user text and escapes LIKE wildcards for `ESCAPE '\'`. */
internal fun likePattern(text: String): String =
    normalize(text).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

/**
 * How many ids go in one `IN (…)`: well under SQLite's bound-variable limit (999 on older Android).
 */
internal const val SQL_CHUNK = 500

@Singleton
class TransactionRepository @Inject constructor(private val db: WalIntelDatabase) {
    private val dao = db.transactionDao()

    /** Newest first: bookingDate desc, orderInDay desc. */
    fun observe(filter: TransactionFilter): Flow<List<TransactionWithCategory>> = dao.observe(
        pattern = likePattern(filter.text),
        categoryId = filter.categoryId,
        uncategorizedOnly = filter.uncategorizedOnly,
        fromDay = filter.month?.atDay(1)?.toEpochDay(),
        toDay = filter.month?.atEndOfMonth()?.toEpochDay(),
        sign = when (filter.direction) {
            Direction.IN -> 1
            Direction.OUT -> -1
            null -> null
        },
        anyExcluded = filter.excludeKinds.isNotEmpty(),
        // Never an empty IN list.
        excludedKinds = filter.excludeKinds.map { it.name }.ifEmpty { listOf("") },
        unlinkedOnly = filter.unlinkedOnly,
        account = filter.account?.name,
        personId = filter.personId,
        noPerson = filter.noPerson,
    ).distinctUntilChanged()

    fun observeMonth(month: YearMonth): Flow<List<TransactionWithCategory>> =
        observe(TransactionFilter(month = month))

    /** Movement [id] with its category, kept up to date; null if it does not exist. */
    fun observeOne(id: Long): Flow<TransactionWithCategory?> = dao.observeOne(id).distinctUntilChanged()

    /** Every movement, oldest first (bookingDate, orderInDay, id). */
    fun observeAll(): Flow<List<TransactionEntity>> = dao.observeAll().distinctUntilChanged()

    /** The latest movement of either account. */
    fun observeLatest(): Flow<TransactionEntity?> = dao.observeLatest().distinctUntilChanged()

    /** The latest movement of [account]: its balance is the account's. */
    fun observeLatest(account: Account): Flow<TransactionEntity?> =
        dao.observeLatestIn(account.name).distinctUntilChanged()

    /**
     * Whether the stored meal card movements start at the card's start: their running sum from 0,
     * oldest first (by day, order in the day, then id), never goes negative (see
     * [runningBalances]); true without card movements. The same as
     * [MonthAnalysis.cardBalanceValid][pt.walintel.analysis.MonthAnalysis.cardBalanceValid], without
     * waiting for any month's analysis.
     */
    fun observeCardBalanceValid(): Flow<Boolean> =
        dao.observeMealCardAmounts().map { runningBalances(it) != null }.distinctUntilChanged()

    /** Every movement whose category is left to the rules; emits again when movements change. */
    fun observeNonManual(): Flow<List<TransactionEntity>> = dao.observeNonManual().distinctUntilChanged()

    fun observeUncategorizedCount(): Flow<Int> = dao.observeUncategorizedCount().distinctUntilChanged()

    /** Months that have at least one transaction, ascending. */
    fun observeMonthsWithData(): Flow<List<YearMonth>> =
        dao.observeMonths().distinctUntilChanged().map { months -> months.map(YearMonth::parse) }

    /** The movements with [ids] (those that exist), read in chunks small enough for SQLite. */
    suspend fun get(ids: Collection<Long>): List<TransactionEntity> = ids.chunked(SQL_CHUNK).flatMap { dao.getMany(it) }

    /** The movements booked between [from] and [to] (inclusive), oldest first. */
    suspend fun between(from: LocalDate, to: LocalDate): List<TransactionEntity> = dao.between(from, to)

    /**
     * Sets the category. Clearing it ([categoryId] null) always clears the manual flag too, so an
     * uncategorized transaction stays open to rules. Credits linked to it follow.
     */
    suspend fun setCategory(id: Long, categoryId: Long?, manual: Boolean) = db.withTransaction {
        dao.setCategory(id, categoryId, manual && categoryId != null)
        dao.syncLinkedCredits()
    }

    /** Sets the note (blank becomes null) and refreshes the search text. */
    suspend fun setNote(id: Long, note: String?) = db.withTransaction {
        val current = dao.get(id) ?: return@withTransaction
        val clean = note?.trim()?.takeIf { it.isNotEmpty() }
        dao.setNote(id, clean, searchTextFor(current.description, current.counterparty, clean))
    }
}
