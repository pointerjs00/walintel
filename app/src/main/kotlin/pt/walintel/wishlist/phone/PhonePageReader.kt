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
    /** Challenge first; an out-of-stock page with a price is a [PageRead.Read] (`available = false`). */
    fun read(html: String, url: String): PageRead {
        if (isChallengePage(html)) return PageRead.Challenge
        val request = try {
            extractProduct(html, url).toPhoneReadRequest(url)
        } catch (e: Exception) {
            null
        }
        return request?.let { PageRead.Read(it) } ?: PageRead.NoPrice
    }
}
