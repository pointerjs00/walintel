package pt.walintel.importing

import android.util.Log
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pt.walintel.core.analysis.counterpartyKey
import pt.walintel.core.importing.PlannedTransaction
import pt.walintel.core.importing.orderWithinDay
import pt.walintel.core.importing.planImport
import pt.walintel.core.importing.readStatement
import pt.walintel.core.importing.runningBalances
import pt.walintel.core.rules.MEAL_ALLOWANCE_KEY
import pt.walintel.core.statement.Account
import pt.walintel.core.statement.InvalidRow
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.DatabaseSeeder
import pt.walintel.data.RuleRepository
import pt.walintel.data.db.ImportEntity
import pt.walintel.data.db.TransactionEntity
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.searchTextFor
import pt.walintel.wishlist.PurchaseLinker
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
    val account: Account,
    /** New movements without a category that a person rule made someone's: already handled. */
    val ofSomeone: Int = 0,
) {
    /** New movements left to classify: no category and nobody's. */
    val uncategorized: Int get() = added - categorized - ofSomeone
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
     * Reads a statement of either account, skips the movements already stored, categorizes the
     * new ones and saves them with the import record in one transaction. Throws
     * [pt.walintel.core.importing.ImportException] before writing anything when the file is not
     * a readable statement.
     *
     * The rules are read inside the transaction, once the defaults exist: a first import that
     * races the start-up seeding still gets the default rules.
     *
     * Meal card loads no rule catches go to the [MEAL_ALLOWANCE_KEY] category; new credits whose
     * counterparty has a person rule are that person's (not a salary nor a card load, see
     * [canBePayment]), and those left without a category are not counted as left to classify. The card has no balance column: after
     * the insert, every card balance is recomputed as the running sum (see [recomputeCardBalances]).
     */
    override suspend fun import(bytes: ByteArray, fileName: String): ImportResult = withContext(Dispatchers.IO) {
        val statement = readStatement(bytes)
        val account = statement.account
        val from = statement.rows.minOf { it.bookingDate }
        val to = statement.rows.maxOf { it.bookingDate }
        seeder.awaitSeeded()

        val result = db.withTransaction {
            val specs = rules.specs()
            val dao = db.transactionDao()
            // Keys include the booking date, so the file's date range holds every possible
            // duplicate. Only this account's movements: the other's never share a key or a day order.
            val existing = dao.between(from, to).filter { it.account == account }
            val plan = planImport(statement, existing.mapTo(HashSet()) { it.key }, specs)
            val mealAllowance = if (account == Account.MEAL_CARD) {
                db.categoryDao().byKey(MEAL_ALLOWANCE_KEY)?.id
            } else {
                null
            }
            val newRows = plan.newRows.map {
                if (it.categoryId == null && it.parsed.kind == TransactionKind.MEAL_CARD_LOAD) {
                    it.copy(categoryId = mealAllowance)
                } else {
                    it
                }
            }
            val categorized = newRows.count { it.categoryId != null }
            val personRules = db.personRuleDao().getAll().associate { it.counterpartyKey to it.personId }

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
                    account = account,
                ),
            )

            val newOrder = HashMap<PlannedTransaction, Int>()
            val existingByDay = existing.groupBy { it.bookingDate }
            for ((day, planned) in newRows.groupBy { it.row.bookingDate }) {
                val stored = existingByDay[day].orEmpty()
                when (account) {
                    Account.CHECKING -> orderDay(stored, planned).forEachIndexed { index, item ->
                        when (item) {
                            is DayItem.Stored -> if (item.entity.orderInDay != index) {
                                dao.setOrderInDay(item.entity.id, index)
                            }
                            is DayItem.New -> newOrder[item.planned] = index
                        }
                    }
                    // The file's order, oldest first (the file is newest first), after the
                    // movements of that day already stored.
                    Account.MEAL_CARD -> {
                        val first = (stored.maxOfOrNull { it.orderInDay } ?: -1) + 1
                        planned.sortedByDescending { it.row.sheetRow }
                            .forEachIndexed { index, item -> newOrder[item] = first + index }
                    }
                }
            }

            val entities = newRows.map { planned ->
                val personId = planned.parsed.counterparty
                    ?.takeIf { planned.canBePayment() && it.isNotBlank() }
                    ?.let { personRules[counterpartyKey(it)] }
                planned.toEntity(importId, newOrder.getValue(planned), account, personId)
            }
            dao.insertAll(entities)
            if (account == Account.MEAL_CARD) recomputeCardBalances()

            ImportResult(
                importId = importId,
                read = statement.rows.size,
                added = newRows.size,
                duplicates = plan.duplicates,
                categorized = categorized,
                invalid = plan.invalid,
                from = from,
                to = to,
                account = account,
                ofSomeone = entities.count { it.personId != null && it.categoryId == null },
            )
        }
        linkPurchases()
        result
    }

    /** New debits may be the purchase of a wishlist product; a failure here never fails the import. */
    private suspend fun linkPurchases() {
        try {
            PurchaseLinker(db, clock).run()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("WalIntel", "Purchase linking failed", e)
        }
    }

    /**
     * Sets every meal card balance to the running sum of the card's movements (by day, order in
     * the day, then id). A sum that goes below zero (some loads not imported yet) is stored all
     * the same: warning about it is the screen's job. Only changed balances are written.
     */
    private suspend fun recomputeCardBalances() {
        val dao = db.transactionDao()
        val card = dao.mealCardOrdered()
        val amounts = card.map { it.amountCents }
        val balances = runningBalances(amounts) ?: amounts.runningReduce(Long::plus)
        card.zip(balances).forEach { (movement, balance) ->
            if (movement.balanceAfterCents != balance) dao.setBalance(movement.id, balance)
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

/**
 * Whether a person rule may make this new movement someone's payment: a credit that is not a
 * salary nor a load of the meal card, as for «Pagamento de…» in the detail.
 */
private fun PlannedTransaction.canBePayment() = row.amountCents > 0 &&
    parsed.kind != TransactionKind.SALARY && parsed.kind != TransactionKind.MEAL_CARD_LOAD

private fun PlannedTransaction.toEntity(importId: Long, orderInDay: Int, account: Account, personId: Long?) = TransactionEntity(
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
    account = account,
    personId = personId,
    personShareCents = null,
)
