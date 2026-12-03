package pt.walintel.core.statement

import java.text.Normalizer
import pt.walintel.core.text.normalize

enum class TransactionKind {
    PURCHASE, TRANSFER_IN, TRANSFER_OUT, SALARY, DIRECT_DEBIT, WITHDRAWAL, REFUND, FEE, OTHER,
    MEAL_CARD_LOAD,
}

/**
 * [merchant] is always normalized; [counterparty] keeps the original text, trimmed.
 */
data class ParsedDescription(
    val kind: TransactionKind,
    val merchant: String,
    val counterparty: String?,
    val code: String?,
)

private val PURCHASE_WITH_CODE = Regex("^COMPRA (.+?) (\\d+/\\d+)$")
private val PURCHASE = Regex("^COMPRA (.+)$")
private val IPS = Regex("^IPS/R\\w*-(.+)$")
private val TRF_IMEDIATA = Regex("^TRF IMEDIATA (.+)$")
private val TRANSFER = Regex("^(TRF|TRANSF|TRANSFERENCIA|SEPA)\\b[ \\-./]*(.*)$")
private val SALARY = Regex("^ORDENADOS? *-? *(.*)$")
private val DIRECT_DEBIT = Regex("^DD-")
private val WITHDRAWAL = Regex("^LEVANT")
private val REFUND = Regex("^DEV\\b")
private val REFUND_BODY = Regex("^DEV\\s+(.+?)(?:\\s+(\\d+/\\d+))?$")
private val FEE = Regex("^COM(ISSAO)?\\b")

// The same rules, applied to the original text: accents folded (length preserving, so the
// match ranges can be used on the original), case-insensitive and tolerant of repeated spaces.
private val O_IPS = Regex("^\\s*IPS/R\\w*-(.+)$", RegexOption.IGNORE_CASE)
private val O_TRF_IMEDIATA = Regex("^\\s*TRF\\s+IMEDIATA\\s+(.+)$", RegexOption.IGNORE_CASE)
private val O_TRANSFER =
    Regex("^\\s*(?:TRF|TRANSF|TRANSFERENCIA|SEPA)\\b[\\s\\-./]*(.*)$", RegexOption.IGNORE_CASE)
private val O_SALARY = Regex("^\\s*ORDENADOS?\\s*-?\\s*(.*)$", RegexOption.IGNORE_CASE)
private val O_DIRECT_DEBIT = Regex("^\\s*DD-(.*)$", RegexOption.IGNORE_CASE)

private fun foldAccents(s: String): String = buildString(s.length) {
    for (ch in s) {
        val base = Normalizer.normalize(ch.toString(), Normalizer.Form.NFD)
            .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
        append(if (base.length == 1) base[0] else ch)
    }
}

/** Group [group] of [regex] matched on the accent-folded text, sliced from the original. */
private fun originalGroup(regex: Regex, original: String, group: Int = 1): String? {
    val m = regex.find(foldAccents(original)) ?: return null
    val range = m.groups[group]?.range ?: return null
    return original.substring(range.first, range.last + 1).trim().ifEmpty { null }
}

fun parseDescription(description: String, amountCents: Long): ParsedDescription {
    val norm = normalize(description)
    val incoming = amountCents > 0
    val transferKind = if (incoming) TransactionKind.TRANSFER_IN else TransactionKind.TRANSFER_OUT

    fun withCounterparty(kind: TransactionKind, counterparty: String?) = ParsedDescription(
        kind = kind,
        merchant = counterparty?.let(::normalize) ?: norm,
        counterparty = counterparty,
        code = null,
    )

    PURCHASE_WITH_CODE.find(norm)?.let {
        return ParsedDescription(TransactionKind.PURCHASE, it.groupValues[1], null, it.groupValues[2])
    }
    PURCHASE.find(norm)?.let {
        return ParsedDescription(TransactionKind.PURCHASE, it.groupValues[1], null, null)
    }
    if (IPS.containsMatchIn(norm)) {
        return withCounterparty(transferKind, originalGroup(O_IPS, description))
    }
    if (TRF_IMEDIATA.containsMatchIn(norm)) {
        return withCounterparty(transferKind, originalGroup(O_TRF_IMEDIATA, description))
    }
    if (TRANSFER.containsMatchIn(norm)) {
        return withCounterparty(transferKind, originalGroup(O_TRANSFER, description))
    }
    if (SALARY.containsMatchIn(norm)) {
        return withCounterparty(TransactionKind.SALARY, originalGroup(O_SALARY, description))
    }
    if (DIRECT_DEBIT.containsMatchIn(norm)) {
        val counterparty = originalGroup(O_DIRECT_DEBIT, description)
            ?.split('-')
            ?.map { it.trim() }
            ?.lastOrNull { seg -> seg.any { it.isLetter() } }
        return withCounterparty(TransactionKind.DIRECT_DEBIT, counterparty)
    }
    if (WITHDRAWAL.containsMatchIn(norm)) {
        return ParsedDescription(TransactionKind.WITHDRAWAL, norm, null, null)
    }
    if (REFUND.containsMatchIn(norm)) {
        val m = REFUND_BODY.find(norm)
        return ParsedDescription(
            TransactionKind.REFUND,
            m?.groupValues?.get(1) ?: norm,
            null,
            m?.groupValues?.get(2)?.ifEmpty { null },
        )
    }
    if (FEE.containsMatchIn(norm)) {
        return ParsedDescription(TransactionKind.FEE, norm, null, null)
    }
    return ParsedDescription(TransactionKind.OTHER, norm, null, null)
}
