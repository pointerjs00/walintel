package pt.walintel.ui.transactions

import pt.walintel.core.format.titleCase
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.text.normalize
import pt.walintel.data.db.TransactionEntity

private val COUNTERPARTY_KINDS = setOf(TransactionKind.TRANSFER_IN, TransactionKind.TRANSFER_OUT, TransactionKind.SALARY)

/**
 * The name a movement is shown by: the other person for transfers and salary (when known), the
 * merchant otherwise.
 */
fun displayName(tx: TransactionEntity): String {
    val counterparty = tx.counterparty?.takeIf { it.isNotBlank() }
    return if (tx.kind in COUNTERPARTY_KINDS && counterparty != null) {
        titleCase(normalize(counterparty))
    } else {
        titleCase(tx.merchant)
    }
}
