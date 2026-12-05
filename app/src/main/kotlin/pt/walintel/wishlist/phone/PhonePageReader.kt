package pt.walintel.wishlist.phone

import pt.walintel.core.wishlist.PhoneReadRequest
import pt.walintel.core.wishlist.extractProduct
import pt.walintel.core.wishlist.isChallengePage
import pt.walintel.core.wishlist.toPhoneReadRequest

/** What one snapshot of the page the user is looking at says. */
sealed interface PageRead {
    /** A store verification page: the user has to solve it. */
    data object Challenge : PageRead

    /** No usable price (yet): missing, zero, or the page could not be parsed. */
    data object NoPrice : PageRead

    data class Read(val request: PhoneReadRequest) : PageRead
}

object PhonePageReader {
    /** Price first: a page with a readable price is never a challenge; out of stock is a [PageRead.Read]. */
    fun read(html: String, url: String): PageRead {
        val request = try {
            extractProduct(html, url).toPhoneReadRequest(url)
        } catch (e: Exception) {
            null
        }
        if (request != null) return PageRead.Read(request)
        return if (isChallengePage(html)) PageRead.Challenge else PageRead.NoPrice
    }
}
