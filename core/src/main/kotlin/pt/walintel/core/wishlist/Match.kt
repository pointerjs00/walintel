package pt.walintel.core.wishlist

import pt.walintel.core.text.normalize

enum class Match { SAME, DIFFERENT, UNKNOWN }

/** Decides only on GTIN, or MPN plus brand. The name never decides. */
fun matchProduct(reference: ProductInfo, candidate: ProductInfo): Match {
    val gtinA = normalizeGtin(reference.gtin)
    val gtinB = normalizeGtin(candidate.gtin)
    if (gtinA != null && gtinB != null) return if (gtinA == gtinB) Match.SAME else Match.DIFFERENT

    val mpnA = normalizeMpn(reference.mpn)
    val mpnB = normalizeMpn(candidate.mpn)
    val brandA = reference.brand?.let(::normalize).orEmpty()
    val brandB = candidate.brand?.let(::normalize).orEmpty()
    if (mpnA != null && mpnB != null && brandA.isNotEmpty() && brandA == brandB) {
        return if (mpnA == mpnB) Match.SAME else Match.DIFFERENT
    }
    return Match.UNKNOWN
}

/** Price plus shipping (0 when unknown); null without a price. */
fun effectiveCents(offer: OfferDto): Long? = offer.priceCents?.let { it + (offer.shippingCents ?: 0L) }

/** An offer whose last reads failed counts only while its last good read is at most this old. */
const val FRESH_MS: Long = 24L * 60 * 60 * 1000

/**
 * Whether [offer]'s price can be trusted at [now] (epoch millis): no read error, or the last good
 * read is at most 24 h old. A manual offer (typed by the user) is always fresh; a phone read
 * stays fresh for [PHONE_FRESH_MS] after its last good read.
 */
fun isFresh(offer: OfferDto, now: Long): Boolean = when {
    offer.mode == ReadMode.MANUAL -> true
    offer.mode == ReadMode.PHONE -> offer.lastSuccessAt != null && now - offer.lastSuccessAt!! <= PHONE_FRESH_MS
    else -> offer.lastError == null || (offer.lastSuccessAt != null && now - offer.lastSuccessAt!! <= FRESH_MS)
}

/**
 * The cheapest confirmed offer at [now]: with a price, not sold out and fresh (see [isFresh]).
 * Ties go to the lowest id.
 */
fun lowestOffer(offers: List<OfferDto>, now: Long): OfferDto? =
    offers.filter { it.state == OfferState.CONFIRMED && it.available != false && effectiveCents(it) != null && isFresh(it, now) }
        .minWithOrNull(compareBy<OfferDto>({ effectiveCents(it)!! }, { it.id }))
