package pt.walintel.core.wishlist

data class ReadOutcome(val store: String, val productId: Long, val at: Long, val ok: Boolean)

/** [reads] are one store's reads, most recent first. */
fun failingSince(reads: List<ReadOutcome>): Long? {
    val run = reads.takeWhile { !it.ok }
    if (run.map { it.productId }.distinct().size < 3) return null
    return run.minOf { it.at }
}
