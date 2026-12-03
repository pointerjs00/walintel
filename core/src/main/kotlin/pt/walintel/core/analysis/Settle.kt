package pt.walintel.core.analysis

/**
 * A movement of [personId], as stored: a debit is a purchase (or part of one, [shareCents]; null is
 * the whole amount) they owe, a credit a payment from them.
 */
data class PersonItem(val personId: Long, val amountCents: Long, val shareCents: Long?)

/**
 * Where the user stands with [personId] over the whole history: what they owe for purchases
 * ([owedCents]) and what they paid ([paidCents]). [balanceCents] > 0 is what they still owe; < 0,
 * what they paid too much.
 */
data class PersonBalance(val personId: Long, val owedCents: Long, val paidCents: Long) {
    val balanceCents get() = owedCents - paidCents
}

/**
 * The balance of each person in [items]: debits add their share (the same as [ownAmountCents]
 * leaves out of the user's spending) to what they owe, credits their whole amount to what they
 * paid. Highest balance first, then by person id.
 */
fun personBalances(items: List<PersonItem>): List<PersonBalance> =
    items.groupBy { it.personId }
        .map { (personId, group) ->
            PersonBalance(
                personId = personId,
                owedCents = group.filter { it.amountCents < 0 }
                    .sumOf { ownAmountCents(it.amountCents, personId, it.shareCents) - it.amountCents },
                paidCents = group.filter { it.amountCents > 0 }.sumOf { it.amountCents },
            )
        }
        .sortedWith(compareByDescending<PersonBalance> { it.balanceCents }.thenBy { it.personId })
