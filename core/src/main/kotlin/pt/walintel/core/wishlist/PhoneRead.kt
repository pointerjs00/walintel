package pt.walintel.core.wishlist

/** A phone read counts as fresh for this long after its last good read. */
const val PHONE_FRESH_MS: Long = 3L * 24 * 60 * 60 * 1000

fun PhoneReadRequest.toProductInfo(): ProductInfo =
    ProductInfo(name, brand, null, priceCents, null, currency, available, gtin, mpn)

/** Null when there is no usable price (missing or not positive). */
fun ProductInfo.toPhoneReadRequest(finalUrl: String): PhoneReadRequest? {
    val cents = priceCents?.takeIf { it > 0 } ?: return null
    return PhoneReadRequest(finalUrl, cents, currency, available, name, brand, gtin, mpn)
}

/** Whether the "Atualizar" button applies: confirmed offers read on the phone, typed by hand, or failing. */
fun needsPhone(offer: OfferDto): Boolean =
    offer.state == OfferState.CONFIRMED &&
        (offer.mode == ReadMode.PHONE || offer.mode == ReadMode.MANUAL || offer.lastError != null)

/** Whether [offer] is waiting for a phone read ("por confirmar") at [now]. */
fun phoneReadDue(offer: OfferDto, product: ProductDto, now: Long): Boolean {
    if (product.status != ProductStatus.WANT || !needsPhone(offer)) return false
    val last = offer.lastSuccessAt
    return when (offer.mode) {
        ReadMode.MANUAL -> false
        ReadMode.PHONE -> last == null || now - last > PHONE_FRESH_MS
        ReadMode.HTTP, ReadMode.BROWSER -> last == null || now - last > FRESH_MS
    }
}
