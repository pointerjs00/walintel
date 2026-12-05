package pt.walintel.core.wishlist

import kotlin.math.ceil

private const val WEEKS_PER_MONTH = 4.345

fun weeksToSave(priceCents: Long, avgSavedPerMonthCents: Long): Int? {
    if (avgSavedPerMonthCents <= 0) return null
    return ceil(priceCents / (avgSavedPerMonthCents / WEEKS_PER_MONTH)).toInt()
}

fun visitsEquivalent(priceCents: Long, avgVisitCents: Long): Double? {
    if (avgVisitCents <= 0) return null
    return priceCents.toDouble() / avgVisitCents
}
