package pt.walintel.platform

import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import pt.walintel.data.ServerConfig
import pt.walintel.wishlist.WishlistNotifier
import pt.walintel.wishlist.parseServerLink
import javax.inject.Inject
import javax.inject.Singleton

/** What the wishlist is asked to do by something outside the app. */
sealed interface IncomingLink {
    /** A product link shared to the app («Partilhar»): opens the add sheet with it. */
    data class SharedUrl(val url: String) : IncomingLink

    /** The server's pairing link: opens the server settings filled in (nothing is saved yet). */
    data class Pairing(val config: ServerConfig) : IncomingLink

    /** A notification's tap: opens that product. */
    data class Product(val productId: Long) : IncomingLink

    /** The «store failing» notification's tap: opens the server settings. */
    data object OpenServer : IncomingLink

    /** The «prices to confirm» notification's tap: opens «Atualizar preços» for every offer due. */
    data object PhoneRead : IncomingLink

    /** A `walintel://` link that does not parse (or has no `https://` address): «Ligação inválida». */
    data object InvalidPairing : IncomingLink
}

/**
 * Bus between the platform entry points (share, pairing link, notifications) and the wishlist,
 * the same shape as [IncomingFiles]: at most one link waiting, a newer one replaces it, and only
 * [take] (which atomically empties the slot) consumes it, so it is acted on once and only after
 * the app is unlocked (the code that takes it lives inside the lock gate).
 */
@Singleton
class IncomingLinks @Inject constructor() {
    private val pending = MutableStateFlow<IncomingLink?>(null)

    /** The link waiting to be taken, or null. Observe only; act on what [take] returns. */
    val links: StateFlow<IncomingLink?> = pending.asStateFlow()

    fun offer(link: IncomingLink) {
        pending.value = link
    }

    fun take(): IncomingLink? = pending.getAndUpdate { null }
}

/** The wishlist request this intent carries, or null (anything else, or input that does not parse). */
fun Intent.toIncomingLink(): IncomingLink? {
    if (hasExtra(WishlistNotifier.EXTRA_OPEN_SERVER)) return IncomingLink.OpenServer
    if (hasExtra(WishlistNotifier.EXTRA_PHONE_READ)) return IncomingLink.PhoneRead
    if (hasExtra(WishlistNotifier.EXTRA_PRODUCT_ID)) {
        val id = getLongExtra(WishlistNotifier.EXTRA_PRODUCT_ID, -1L)
        if (id >= 0) return IncomingLink.Product(id)
    }
    return when (action) {
        Intent.ACTION_SEND -> getStringExtra(Intent.EXTRA_TEXT)?.let(::firstUrlIn)?.let(IncomingLink::SharedUrl)
        Intent.ACTION_VIEW -> dataString?.let(::viewLink)
        else -> null
    }
}

/** The pairing link, or [IncomingLink.InvalidPairing] for any other `walintel://` link; null otherwise. */
internal fun viewLink(uri: String): IncomingLink? = parseServerLink(uri)?.let(IncomingLink::Pairing)
    ?: IncomingLink.InvalidPairing.takeIf { uri.trim().startsWith("walintel:", ignoreCase = true) }

private val UrlPattern = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)

/** The first `http(s)://` address in [text], without the punctuation that ends a sentence around it. */
fun firstUrlIn(text: String): String? =
    UrlPattern.find(text)?.value?.trimEnd('!', '.', ',', ';', ':', '?', ')', ']', '"', '\'', '»')?.takeIf { it.length > 8 }
