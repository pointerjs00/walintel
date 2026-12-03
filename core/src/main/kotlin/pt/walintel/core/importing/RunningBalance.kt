package pt.walintel.core.importing

/** Cumulative sums of [amounts] in the given order, or `null` if any of them is negative. */
fun runningBalances(amounts: List<Long>): List<Long>? {
    var balance = 0L
    val result = ArrayList<Long>(amounts.size)
    for (amount in amounts) {
        balance += amount
        if (balance < 0) return null
        result += balance
    }
    return result
}
