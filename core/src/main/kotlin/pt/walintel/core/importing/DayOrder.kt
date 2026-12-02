package pt.walintel.core.importing

/**
 * Orders the movements of one day from oldest to newest using the balance chain:
 * `balanceAfter(next) == balanceAfter(current) + amount(next)`. The chain starts at the only item
 * whose balance before (`balanceAfter - amount`) is not the balance after of any other item.
 * When there is no unique start, every item is tried as the start (up to 50 items) and a chain is
 * used only if exactly one start yields a full chain. Otherwise falls back to [recency] ascending.
 */
fun <T> orderWithinDay(
    items: List<T>,
    amount: (T) -> Long,
    balanceAfter: (T) -> Long,
    recency: (T) -> Int,
): List<T> {
    if (items.size <= 1) return items
    val byRecency = items.sortedBy(recency)

    val afterBalances = items.map(balanceAfter).toSet()
    val starts = items.filter { balanceAfter(it) - amount(it) !in afterBalances }
    val candidates = when {
        starts.size == 1 -> starts
        items.size <= MAX_SEARCH_SIZE -> items
        else -> return byRecency
    }
    val chains = candidates.mapNotNull { walkChain(it, items, amount, balanceAfter) }
    return chains.singleOrNull() ?: byRecency
}

private const val MAX_SEARCH_SIZE = 50

/** The chain starting at [first] covering every item, or null if it breaks or is ambiguous. */
private fun <T> walkChain(
    first: T,
    items: List<T>,
    amount: (T) -> Long,
    balanceAfter: (T) -> Long,
): List<T>? {
    val remaining = items.toMutableList()
    val chain = ArrayList<T>(items.size)
    var current = first
    remaining.remove(current)
    chain += current
    while (remaining.isNotEmpty()) {
        val head = balanceAfter(current)
        val next = remaining.filter { balanceAfter(it) - amount(it) == head }.singleOrNull()
            ?: return null
        remaining.remove(next)
        chain += next
        current = next
    }
    return chain
}
