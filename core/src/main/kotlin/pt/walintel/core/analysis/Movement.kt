package pt.walintel.core.analysis

import pt.walintel.core.rules.CategoryType
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.text.normalize
import java.time.LocalDate

/** One stored transaction as the analysis functions see it. */
data class Movement(
    val id: Long,
    val date: LocalDate,
    val orderInDay: Int,
    val amountCents: Long,
    val balanceAfterCents: Long,
    val categoryId: Long?,
    val categoryType: CategoryType?,
    val isBetting: Boolean,
    val kind: TransactionKind,
    val merchant: String,
    val counterparty: String?,
)

/**
 * What this movement adds to "spending", with the same meaning as the month summary: expense
 * categories count `-amount` (refunds offset), uncategorized count debits only, income and
 * neutral categories count nothing.
 */
fun Movement.spendCents(): Long = when (categoryType) {
    CategoryType.EXPENSE -> -amountCents
    null -> if (amountCents < 0) -amountCents else 0L
    CategoryType.INCOME, CategoryType.NEUTRAL -> 0L
}

/** `"C:" + normalized counterparty` for transfers that have one, otherwise `"M:" + merchant`. */
fun Movement.counterpartKey(): String {
    val isTransfer = kind == TransactionKind.TRANSFER_IN || kind == TransactionKind.TRANSFER_OUT
    return if (isTransfer && !counterparty.isNullOrBlank()) "C:" + normalize(counterparty) else "M:$merchant"
}
