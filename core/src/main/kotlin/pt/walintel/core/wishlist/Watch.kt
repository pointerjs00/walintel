package pt.walintel.core.wishlist

data class PriceWatch(val referenceCents: Long?, val anyAvailable: Boolean?, val belowTargetNotified: Boolean)

/**
 * Advances [watch] to the cheapest price now known ([lowestCents]) and says which notices that gives.
 *
 * [priceMoved]: the cheapest offer's own price changed (or it was confirmed) since the watch was
 * last saved. When it did not — the cheapest is only cheapest again because a store came back from
 * an outage or out of stock — the watch re-bases silently: the reference becomes [lowestCents] and
 * the below-target flag is recomputed, with no PRICE_DROP or BELOW_TARGET.
 * [targetChanged]: the user just set the target, so BELOW_TARGET may fire even if no price moved.
 */
fun advanceWatch(
    watch: PriceWatch,
    lowestCents: Long?,
    anyAvailable: Boolean,
    targetCents: Long?,
    priceMoved: Boolean = true,
    targetChanged: Boolean = false,
): Pair<PriceWatch, List<EventType>> {
    val events = mutableListOf<EventType>()
    var ref = watch.referenceCents
    var notified = watch.belowTargetNotified

    if (lowestCents != null) {
        if (ref == null || lowestCents > ref || !priceMoved) {
            ref = lowestCents
        } else {
            val drop = ref - lowestCents
            if (drop >= 100 || drop * 100 >= 3 * ref) {
                if (drop > 0) events += EventType.PRICE_DROP
                ref = lowestCents
            }
        }
        if (targetCents != null && lowestCents <= targetCents) {
            if (!notified && (priceMoved || targetChanged)) events += EventType.BELOW_TARGET
            notified = true
        } else {
            notified = false
        }
    }

    if (watch.anyAvailable == false && anyAvailable) events += EventType.BACK_IN_STOCK

    return PriceWatch(ref, anyAvailable, notified) to events
}
