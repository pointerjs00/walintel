package pt.walintel.core.analysis

import java.math.BigDecimal
import java.math.RoundingMode

/** First day of the month from which a month-end projection is meaningful. */
const val PROJECTION_FROM_DAY = 5

/**
 * Month-end spend if the daily rate so far holds: `spent / day × daysInMonth`, rounded to the euro
 * (a multiple of 100 cents, HALF_UP). Null before [PROJECTION_FROM_DAY].
 */
fun monthEndProjection(spentCents: Long, day: Int, daysInMonth: Int): Long? {
    if (day < PROJECTION_FROM_DAY) return null
    val cents = BigDecimal(spentCents).multiply(BigDecimal(daysInMonth)).divide(BigDecimal(day), 10, RoundingMode.HALF_UP)
    return cents.divide(BigDecimal(100), 0, RoundingMode.HALF_UP).toLong() * 100
}

/** What can be spent per remaining day to stay within [limitCents]; null when already over or no days left. */
fun perDayLeft(limitCents: Long, spentCents: Long, daysLeft: Int): Long? {
    if (spentCents >= limitCents || daysLeft <= 0) return null
    return divideHalfUp(limitCents - spentCents, daysLeft.toLong())
}
