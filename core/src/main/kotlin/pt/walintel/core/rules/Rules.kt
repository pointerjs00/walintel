package pt.walintel.core.rules

import pt.walintel.core.statement.ParsedDescription
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.text.normalize

enum class CategoryType { EXPENSE, INCOME, NEUTRAL }

enum class RuleField { MERCHANT, COUNTERPARTY, DESCRIPTION }

enum class RuleOrigin { DEFAULT, LEARNED, MANUAL }

const val PRIORITY_LEARNED = 10
const val PRIORITY_DEFAULT = 100

data class RuleSpec(
    val id: Long,
    val text: String,
    val field: RuleField,
    val kind: TransactionKind?,
    val categoryId: Long,
    val priority: Int,
)

private val RULE_ORDER =
    compareBy<RuleSpec>({ it.priority }, { -it.text.length }, { it.id })

/** Rules in matching order: priority asc, longer text first, then id. Sort once and reuse. */
fun List<RuleSpec>.sortedForMatching(): List<RuleSpec> = sortedWith(RULE_ORDER)

private fun List<RuleSpec>.isSortedForMatching(): Boolean =
    zipWithNext().all { (a, b) -> RULE_ORDER.compare(a, b) <= 0 }

/**
 * True when [text] occurs in [field] starting at index 0 or right after a non-alphanumeric char.
 */
private fun matchesAtWordStart(field: String, text: String): Boolean {
    var i = field.indexOf(text)
    while (i >= 0) {
        if (i == 0 || !field[i - 1].isLetterOrDigit()) return true
        i = field.indexOf(text, i + 1)
    }
    return false
}

/**
 * The category of the first matching rule, or null. [rules] may be given in any order, or
 * already sorted with [sortedForMatching] (then no sorting is done): priority asc, longer text
 * first, then id.
 *
 * A rule matches when its text occurs in the field (merchant, normalized counterparty or
 * normalized description) starting at a word start, i.e. at index 0 or right after a
 * non-alphanumeric character, so CINE does not match MEDICINE. No end boundary is required,
 * because the bank truncates merchant names (RADIO POPULA). If the rule has a kind it
 * must equal the parsed kind. An empty text only matches when the rule has a kind.
 */
fun categoryFor(
    parsed: ParsedDescription,
    normalizedDescription: String,
    rules: List<RuleSpec>,
): Long? = ruleFor(parsed, normalizedDescription, rules)?.categoryId

/** The rule whose category [categoryFor] gives the movement (the first that matches), or null. */
fun ruleFor(
    parsed: ParsedDescription,
    normalizedDescription: String,
    rules: List<RuleSpec>,
): RuleSpec? {
    val counterparty = normalize(parsed.counterparty ?: "")
    val ordered = if (rules.isSortedForMatching()) rules else rules.sortedForMatching()
    return ordered.firstOrNull { it.matches(parsed, counterparty, normalizedDescription) }
}

/**
 * Whether this rule, on its own, matches the movement, as [categoryFor] decides it.
 * [normalizedCounterparty] is `normalize(parsed.counterparty ?: "")`, passed in so a caller
 * checking many rules against one movement normalizes it once.
 */
fun RuleSpec.matches(
    parsed: ParsedDescription,
    normalizedCounterparty: String,
    normalizedDescription: String,
): Boolean {
    if (kind != null && kind != parsed.kind) return false
    if (text.isEmpty()) return kind != null
    return matchesAtWordStart(fieldText(field, parsed, normalizedCounterparty, normalizedDescription), text)
}

private fun fieldText(
    field: RuleField,
    parsed: ParsedDescription,
    normalizedCounterparty: String,
    normalizedDescription: String,
): String = when (field) {
    RuleField.MERCHANT -> parsed.merchant
    RuleField.COUNTERPARTY -> normalizedCounterparty
    RuleField.DESCRIPTION -> normalizedDescription
}

data class RuleSuggestion(val text: String, val field: RuleField) {
    /**
     * True when a kind-less rule with this text and field would match the movement, with the
     * same word-start semantics as [categoryFor]. [text] must already be normalized; an empty
     * text never matches.
     */
    fun matches(parsed: ParsedDescription, normalizedDescription: String): Boolean =
        text.isNotEmpty() && matchesAtWordStart(
            fieldText(field, parsed, normalize(parsed.counterparty ?: ""), normalizedDescription),
            text,
        )
}

fun suggestRule(parsed: ParsedDescription): RuleSuggestion? = when (parsed.kind) {
    TransactionKind.PURCHASE, TransactionKind.DIRECT_DEBIT, TransactionKind.REFUND,
    TransactionKind.OTHER ->
        RuleSuggestion(parsed.merchant, RuleField.MERCHANT)
    TransactionKind.TRANSFER_IN, TransactionKind.TRANSFER_OUT ->
        parsed.counterparty?.let { RuleSuggestion(normalize(it), RuleField.COUNTERPARTY) }
    TransactionKind.SALARY, TransactionKind.WITHDRAWAL, TransactionKind.FEE,
    TransactionKind.MEAL_CARD_LOAD -> null
}
