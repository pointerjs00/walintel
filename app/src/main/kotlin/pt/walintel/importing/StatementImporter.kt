package pt.walintel.importing

import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pt.walintel.core.importing.PlannedTransaction
import pt.walintel.core.importing.orderWithinDay
import pt.walintel.core.importing.planImport
import pt.walintel.core.importing.readStatement
import pt.walintel.core.statement.InvalidRow
import pt.walintel.data.DatabaseSeeder
import pt.walintel.data.RuleRepository
import pt.walintel.data.db.ImportEntity
import pt.walintel.data.db.TransactionEntity
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.searchTextFor
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

data class ImportResult(
    val importId: Long,
    val read: Int,
    val added: Int,
    val duplicates: Int,
    val categorized: Int,
    val invalid: List<InvalidRow>,
    val from: LocalDate?,
    val to: LocalDate?,
) {
    val uncategorized: Int get() = added - categorized
}

/** Imports a bank statement file. The seam between the import screen and [StatementImporter]. */
fun interface Importer {
    suspend fun import(bytes: ByteArray, fileName: String): ImportResult
}

class StatementImporter @Inject constructor(
    private val db: WalIntelDatabase,
    private val rules: RuleRepository,
    private val clock: Clock,
    private val seeder: DatabaseSeeder,
) : Importer {
    /**
     * Reads a bank statement, skips the movements already stored, categorizes the new ones and
     * saves them with the import record in one transaction. Throws
     * [pt.walintel.core.importing.ImportException] before writing anything when the file is not
     * a readable statement.
     *
     * The rules are read inside the transaction, once the defaults exist: a first import that
     * races the start-up seeding still gets the default rules.
     */
    override suspend fun import(bytes: ByteArray, fileName: String): ImportResult = withContext(Dispatchers.IO) {
        val statement = readStatement(bytes)
        val from = statement.rows.minOf { it.bookingDate }
        val to = statement.rows.maxOf { it.bookingDate }
        seeder.awaitSeeded()

        db.withTransaction {
            val specs = rules.specs()
            val dao = db.transactionDao()
            // Keys include the booking date, so the file's date range holds every possible duplicate.
            val existing = dao.between(from, to)
            val plan = planImport(statement, existing.mapTo(HashSet()) { it.key }, specs)

            val importId = db.importDao().insert(
                ImportEntity(
                    fileName = fileName,
                    importedAt = clock.millis(),
                    read = statement.rows.size,
                    added = plan.newRows.size,
                    duplicates = plan.duplicates,
                    invalid = plan.invalid.size,
                    fromDate = from,
                    toDate = to,
                ),
            )

            val newOrder = HashMap<PlannedTransaction, Int>()
            val existingByDay = existing.groupBy { it.bookingDate }
            for ((day, planned) in plan.newRows.groupBy { it.row.bookingDate }) {
                val ordered = orderDay(existingByDay[day].orEmpty(), planned)
                ordered.forEachIndexed { index, item ->
                    when (item) {
                        is DayItem.Stored -> if (item.entity.orderInDay != index) {
                            dao.setOrderInDay(item.entity.id, index)
                        }
                        is DayItem.New -> newOrder[item.planned] = index
                    }
                }
            }

            dao.insertAll(plan.newRows.map { it.toEntity(importId, newOrder.getValue(it)) })

            ImportResult(
                importId = importId,
                read = statement.rows.size,
                added = plan.newRows.size,
                duplicates = plan.duplicates,
                categorized = plan.categorized,
                invalid = plan.invalid,
                from = from,
                to = to,
            )
        }
    }
}

private sealed interface DayItem {
    val amount: Long
    val balanceAfter: Long

    data class Stored(val entity: TransactionEntity) : DayItem {
        override val amount get() = entity.amountCents
        override val balanceAfter get() = entity.balanceAfterCents
    }

    data class New(val planned: PlannedTransaction) : DayItem {
        override val amount get() = planned.row.amountCents
        override val balanceAfter get() = planned.row.balanceAfterCents
    }
}

/**
 * Orders all movements of one day, oldest first. When the balance chain does not settle it,
 * [orderWithinDay] falls back to a recency rank: the stored movements keep their relative order
 * (ranks 0..n-1 by orderInDay, then id) and the new ones follow them in sheet order (the sheet is
 * newest first, so `-sheetRow` ascending; ranks n..n+m-1).
 */
private fun orderDay(stored: List<TransactionEntity>, planned: List<PlannedTransaction>): List<DayItem> {
    val items = stored.sortedWith(compareBy({ it.orderInDay }, { it.id })).map { DayItem.Stored(it) } +
        planned.sortedBy { -it.row.sheetRow }.map { DayItem.New(it) }
    val rank = items.withIndex().associate { (index, item) -> item to index }
    return orderWithinDay(items, { it.amount }, { it.balanceAfter }, { rank.getValue(it) })
}

private fun PlannedTransaction.toEntity(importId: Long, orderInDay: Int) = TransactionEntity(
    bookingDate = row.bookingDate,
    valueDate = row.valueDate,
    description = row.description,
    amountCents = row.amountCents,
    balanceAfterCents = row.balanceAfterCents,
    kind = parsed.kind,
    merchant = parsed.merchant,
    counterparty = parsed.counterparty,
    code = parsed.code,
    categoryId = categoryId,
    categoryManual = false,
    note = null,
    ordererName = row.ordererName,
    ordererAccount = row.ordererAccount,
    beneficiaryName = row.beneficiaryName,
    descriptor1 = row.descriptor1,
    descriptor2 = row.descriptor2,
    reference = row.reference,
    key = key,
    orderInDay = orderInDay,
    importId = importId,
    searchText = searchTextFor(row.description, parsed.counterparty, null),
)
