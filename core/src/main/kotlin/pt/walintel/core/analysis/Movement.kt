package pt.walintel.core.analysis

import pt.walintel.core.rules.CategoryType
import pt.walintel.core.statement.Account
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.text.normalize
import java.time.LocalDate

/**
 * One stored transaction as the analysis functions see it. [amountCents] is the user's own share
 * ([ownAmountCents]): what every spending and income figure counts. [fullAmountCents] is the bank's
 * amount, for the balances of its [account].
 */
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
    val account: Account = Account.CHECKING,
    val fullAmountCents: Long = amountCents,
)

/**
 * The user's own share of a movement of [amountCents]:
 * - without a person, the whole amount;
 * - a debit of a person: what is left after their share ([personShareCents], null for the whole
 *   purchase; limited to between 0 and the purchase);
 * - a credit of a person (their payment): 0, never the user's income.
 */
fun ownAmountCents(amountCents: Long, personId: Long?, personShareCents: Long?): Long = when {
    personId == null -> amountCents
    amountCents < 0 -> amountCents + (personShareCents ?: -amountCents).coerceIn(0L, -amountCents)
    else -> 0L
}

/**
 * What this movement adds to "spending" (its own share, see [ownAmountCents]), with the same
 * meaning as the month summary: expense
 * categories count `-amount` (refunds offset), uncategorized count debits only, income and
 * neutral categories count nothing.
 */
fun Movement.spendCents(): Long = when (categoryType) {
    CategoryType.EXPENSE -> -amountCents
    null -> if (amountCents < 0) -amountCents else 0L
    CategoryType.INCOME, CategoryType.NEUTRAL -> 0L
}

/** [counterpartyKey] for transfers that have a counterparty, otherwise `"M:" + merchant`. */
fun Movement.counterpartKey(): String {
    val isTransfer = kind == TransactionKind.TRANSFER_IN || kind == TransactionKind.TRANSFER_OUT
    return if (isTransfer && !counterparty.isNullOrBlank()) counterpartyKey(counterparty) else "M:$merchant"
}

/**
 * `"C:" + normalized counterparty`: the key of a transfer's other side in [counterpartKey], and of
 * a person rule (`person_rules.counterpartyKey`).
 */
fun counterpartyKey(counterparty: String): String = "C:" + normalize(counterparty)
