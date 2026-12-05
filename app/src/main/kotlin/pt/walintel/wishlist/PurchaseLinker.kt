package pt.walintel.wishlist

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import pt.walintel.analysis.toMovement
import pt.walintel.core.wishlist.OfferState
import pt.walintel.core.wishlist.PURCHASE_DAYS_AFTER
import pt.walintel.core.wishlist.PURCHASE_DAYS_BEFORE
import pt.walintel.core.wishlist.effectiveCents
import pt.walintel.core.wishlist.findPurchase
import pt.walintel.core.wishlist.lowestOffer
import pt.walintel.data.db.PurchaseLinkEntity
import pt.walintel.data.db.TransactionEntity
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.ui.wishlist.toDto
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A product marked as bought is looked for among the debits for this long after it was marked
 * (the statement with its debit may be imported weeks later).
 */
private val LINK_WINDOW_MS = Duration.ofDays(90).toMillis()

/**
 * Links each product bought in the last 90 days to the bank debit that paid for it. Everything
 * happens on the phone: the bank movements never go to the server. Run after an import and after
 * a wishlist sync (the product may have been marked as bought on another phone).
 */
@Singleton
class PurchaseLinker @Inject constructor(
    private val db: WalIntelDatabase,
    private val clock: Clock,
) {
    /**
     * For each `BOUGHT` product marked at most 90 days ago and still without a link: the debit that
     * [findPurchase] finds for the price of its cheapest confirmed offer (else the cheapest known)
     * and that store. A debit already linked to another product is never taken; an existing link
     * is never changed.
     */
    suspend fun run() {
        val wishlist = db.wishlistDao()
        val transactions = db.transactionDao()
        val now = clock.millis()
        val linked = wishlist.purchaseLinks()
        val taken = linked.mapTo(HashSet()) { it.transactionId }
        val done = linked.mapTo(HashSet()) { it.productId }
        for (product in wishlist.boughtProducts()) {
            if (product.id in done || now - product.statusChangedAt > LINK_WINDOW_MS) continue
            val offers = wishlist.offersOf(product.id).map { it.toDto() }
            val offer = lowestOffer(offers, now)
                ?: offers.filter { it.state != OfferState.REJECTED && effectiveCents(it) != null }
                    .minWithOrNull(compareBy({ effectiveCents(it)!! }, { it.id }))
                ?: continue
            val boughtOn = Instant.ofEpochMilli(product.statusChangedAt).atZone(clock.zone).toLocalDate()
            // The bank's own amount (not the user's share): that is what the store charged.
            val debits = transactions.between(boughtOn.minusDays(PURCHASE_DAYS_BEFORE), boughtOn.plusDays(PURCHASE_DAYS_AFTER))
                .filter { it.amountCents < 0 && it.id !in taken }
                .map { it.toMovement(emptyMap()).let { m -> m.copy(amountCents = m.fullAmountCents) } }
            val found = findPurchase(debits, offer.store, offer.url, effectiveCents(offer)!!, boughtOn) ?: continue
            wishlist.upsertPurchaseLink(PurchaseLinkEntity(product.id, found.id))
            taken += found.id
        }
    }

    /** The movement linked to [productId], as it is now; null without a link. */
    fun observe(productId: Long): Flow<TransactionEntity?> = db.wishlistDao().observePurchaseLinks().map { links ->
        links.firstOrNull { it.productId == productId }?.let { db.transactionDao().get(it.transactionId) }
    }
}
