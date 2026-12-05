package pt.walintel.core.wishlist

import pt.walintel.core.analysis.Movement
import pt.walintel.core.text.normalize
import java.net.URI
import java.time.LocalDate
import kotlin.math.abs

private val NON_ALNUM = Regex("[^A-Z0-9]")

/** How many days before the day a product was marked as bought its debit may be. */
const val PURCHASE_DAYS_BEFORE = 7L

/** How many days after the day a product was marked as bought its debit may be. */
const val PURCHASE_DAYS_AFTER = 14L

private fun key(s: String) = normalize(s).replace(NON_ALNUM, "")

/** Second-level label of the host (pcdiga from www.pcdiga.com), as an alphanumeric uppercase key. */
private fun domainStem(url: String?): String? {
    val host = url?.let { runCatching { URI(it.trim()).host }.getOrNull() }?.lowercase() ?: return null
    val labels = host.removePrefix("www.").split('.').filter { it.isNotEmpty() }
    if (labels.isEmpty()) return null
    val label = if (labels.size >= 2) labels[labels.size - 2] else labels.first()
    return key(label)
}

/**
 * Finds the debit most likely to be the purchase of [priceCents] at [store], from 7 days before
 * [boughtOn] (the product is often marked as bought after paying) to 14 days after it: the closest
 * amount, then the earliest day. The merchant must contain the full store key or the domain stem
 * of [storeUrl] (each at least 4 characters).
 */
fun findPurchase(
    debits: List<Movement>,
    store: String,
    storeUrl: String?,
    priceCents: Long,
    boughtOn: LocalDate,
): Movement? {
    val needles = listOfNotNull(key(store), domainStem(storeUrl)).filter { it.length >= 4 }.distinct()
    if (needles.isEmpty()) return null
    val first = boughtOn.minusDays(PURCHASE_DAYS_BEFORE)
    val last = boughtOn.plusDays(PURCHASE_DAYS_AFTER)
    val low = priceCents * 9 / 10.0
    val high = priceCents * 11 / 10.0
    return debits
        .filter { it.amountCents < 0 }
        .filter { it.date >= first && it.date <= last }
        .filter { m -> key(m.merchant).let { k -> needles.any { k.contains(it) } } }
        .filter { abs(it.amountCents) >= low && abs(it.amountCents) <= high }
        .minWithOrNull(compareBy<Movement>({ abs(abs(it.amountCents) - priceCents) }, { it.date }))
}
