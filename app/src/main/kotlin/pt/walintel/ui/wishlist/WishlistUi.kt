package pt.walintel.ui.wishlist

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import pt.walintel.R
import pt.walintel.core.wishlist.ProductStatus
import pt.walintel.core.wishlist.SearchResultDto
import pt.walintel.core.wishlist.effectiveCents
import pt.walintel.core.wishlist.lowestOffer
import pt.walintel.data.db.toDto
import pt.walintel.wishlist.ApiError
import pt.walintel.wishlist.WishlistState
import java.time.Duration

/** A price that changed within this long ago still counts as news (the ↓ on a product). */
private val DROP_WINDOW_MS = Duration.ofDays(7).toMillis()

/** What went wrong reaching the server, as the screens say it. */
data class WishlistProblem(val kind: Kind, val text: String? = null) {
    /** [SLOW]: a search or a store link took too long; only that request failed. */
    enum class Kind { UNREACHABLE, WRONG_CODE, UPDATE_SERVER, UPDATE_APP, SLOW, OTHER }
}

/** One product as a card of a list: its cheapest confirmed offer, if any. */
@Immutable
data class ProductCard(
    val id: Long,
    val name: String,
    val imageUrl: String?,
    val status: ProductStatus,
    val priceCents: Long?,
    val store: String?,
    /** The cheapest offer's price fell, within the last 7 days. */
    val dropped: Boolean,
    /** Offers found so far (confirmed or not), for the placeholder screen. */
    val offerCount: Int,
    /** The server is still looking for it in other stores. */
    val discovering: Boolean = false,
)

@Immutable
data class ListCard(
    val id: Long,
    val name: String,
    val icon: String,
    val color: Int,
    /** Every product of the list, wanted ones first. */
    val products: List<ProductCard>,
) {
    private val wanted get() = products.filter { it.status == ProductStatus.WANT }

    /** Some product of the list is still being looked for in other stores. */
    val discovering: Boolean get() = products.any { it.discovering }

    /** Products still wanted. */
    val wantCount: Int get() = wanted.size

    /** The cheapest price of each wanted product that has a confirmed priced offer, added up. */
    val totalCents: Long get() = wanted.sumOf { it.priceCents ?: 0L }
}

@Immutable
data class WishlistUiState(
    val loaded: Boolean = false,
    val configured: Boolean = false,
    val lists: List<ListCard> = emptyList(),
    val syncedAt: Long? = null,
    val now: Long = 0L,
    /** The last problem reaching the server; the copy shown is still the last good one. */
    val problem: WishlistProblem? = null,
    /** The answer to the last write that failed, to show once. */
    val notice: WishlistProblem? = null,
    /** A pull-to-refresh is syncing. */
    val refreshing: Boolean = false,
    /** The offers waiting for a phone read («preços por confirmar»), for the tab's notice. */
    val phoneDueIds: List<Long> = emptyList(),
)

/** The offers of the state as the core's DTO, so `lowestOffer` decides the cheapest. */
/** The screens' state from the phone's copy; [now] is epoch millis. */
fun buildWishlistUi(state: WishlistState, now: Long): WishlistUiState {
    val offersByProduct = state.offers.groupBy { it.productId }.mapValues { (_, v) -> v.map { it.toDto() } }
    val cardsByList = state.products
        .sortedWith(compareBy({ it.status != ProductStatus.WANT }, { -it.createdAt }, { it.id }))
        .groupBy { it.listId }
        .mapValues { (_, products) ->
            products.map { product ->
                val offers = offersByProduct[product.id].orEmpty()
                val lowest = lowestOffer(offers, now)
                val price = lowest?.priceCents
                val previous = lowest?.previousPriceCents
                val changedAt = lowest?.priceChangedAt
                ProductCard(
                    id = product.id,
                    name = product.name,
                    imageUrl = product.imageUrl,
                    status = product.status,
                    // What it costs: the price plus the shipping the store says (as in the notices).
                    priceCents = lowest?.let(::effectiveCents),
                    store = lowest?.store,
                    dropped = price != null && previous != null && previous > price &&
                        changedAt != null && changedAt >= now - DROP_WINDOW_MS,
                    offerCount = offers.size,
                    discovering = product.discovery == pt.walintel.core.wishlist.DiscoveryState.RUNNING,
                )
            }
        }
    return WishlistUiState(
        loaded = true,
        configured = state.configured,
        lists = state.lists.sortedWith(compareBy({ it.position }, { it.id })).map {
            ListCard(it.id, it.name, it.icon, it.color, cardsByList[it.id].orEmpty())
        },
        syncedAt = state.syncedAt,
        now = now,
        problem = (state.problem as? ApiError)?.toProblem(),
    )
}

fun ApiError.toProblem(): WishlistProblem? = when (this) {
    is ApiError.NotConfigured -> null
    is ApiError.Unauthorized -> WishlistProblem(WishlistProblem.Kind.WRONG_CODE)
    is ApiError.Incompatible ->
        if (serverApiVersion != null && serverApiVersion > pt.walintel.core.wishlist.API_VERSION) {
            WishlistProblem(WishlistProblem.Kind.UPDATE_APP)
        } else {
            WishlistProblem(WishlistProblem.Kind.UPDATE_SERVER)
        }
    is ApiError.Http -> WishlistProblem(WishlistProblem.Kind.OTHER, message)
    is ApiError.Unreachable -> WishlistProblem(WishlistProblem.Kind.UNREACHABLE)
    is ApiError.Slow -> WishlistProblem(WishlistProblem.Kind.SLOW)
}

@Composable
internal fun problemText(problem: WishlistProblem): String = when (problem.kind) {
    WishlistProblem.Kind.UNREACHABLE -> stringResource(R.string.wishlist_server_unreachable)
    WishlistProblem.Kind.WRONG_CODE -> stringResource(R.string.wishlist_server_wrong_code)
    WishlistProblem.Kind.UPDATE_SERVER -> stringResource(R.string.wishlist_server_incompatible_server)
    WishlistProblem.Kind.UPDATE_APP -> stringResource(R.string.wishlist_server_incompatible_app)
    WishlistProblem.Kind.SLOW -> stringResource(R.string.wishlist_server_slow)
    WishlistProblem.Kind.OTHER -> problem.text.orEmpty()
}

/** «2 produtos · 189,98 €», or just the count when no wanted product has a price. */
@Composable
internal fun listSummary(list: ListCard): String {
    val count = list.wantCount
    return if (list.totalCents > 0) {
        pluralStringResource(
            R.plurals.wishlist_products_total, count, count, pt.walintel.core.format.formatEuros(list.totalCents),
        )
    } else {
        pluralStringResource(R.plurals.wishlist_products_only, count, count)
    }
}

/** «5 min», «2 h», «3 dias»: how long ago [then] was, for «Atualizado há …». */
@Composable
internal fun elapsedText(then: Long, now: Long): String {
    val minutes = Duration.ofMillis((now - then).coerceAtLeast(0)).toMinutes().toInt()
    return when {
        minutes < 1 -> stringResource(R.string.wishlist_elapsed_now)
        minutes < 60 -> stringResource(R.string.wishlist_elapsed_minutes, minutes)
        minutes < 24 * 60 -> stringResource(R.string.wishlist_elapsed_hours, minutes / 60)
        else -> (minutes / (24 * 60)).let { pluralStringResource(R.plurals.wishlist_elapsed_days, it, it) }
    }
}

/** What the screens can do; the real ones go through the repository (see [WishlistViewModel]). */
@Immutable
class WishlistActions(
    val refresh: () -> Unit = {},
    /** Pull-to-refresh: a sync that shows [WishlistUiState.refreshing] while it runs. */
    val pullRefresh: () -> Unit = {},
    val search: suspend (String) -> Result<List<SearchResultDto>> = { Result.success(emptyList()) },
    /** With no [listId] (there is no list yet) the first list is made, then the product goes in it. */
    val addProduct: suspend (listId: Long?, url: String) -> Result<Unit> = { _, _ -> Result.success(Unit) },
    val createList: (name: String, icon: String, color: Int) -> Unit = { _, _, _ -> },
    val updateList: (id: Long, name: String, icon: String, color: Int) -> Unit = { _, _, _, _ -> },
    val deleteList: (id: Long, onDeleted: () -> Unit) -> Unit = { _, _ -> },
    val noticeShown: () -> Unit = {},
    /** Where a shared link of an offer already stored goes, or null when the link is a new product. */
    val sharedLink: suspend (url: String) -> SharedLink? = { null },
)

/** A shared link of an offer already in the wishlist. */
sealed interface SharedLink {
    /** The offer needs the phone ([pt.walintel.core.wishlist.needsPhone]): «Atualizar preços» for it. */
    data class PhoneRead(val offerId: Long) : SharedLink

    /** The server reads it well: its product's page (it is not turned into a phone offer). */
    data class Product(val productId: Long) : SharedLink
}

/** How the wishlist screens move; the shell builds it. */
@Immutable
class WishlistNavigation(
    val onBack: () -> Unit = {},
    val openList: (listId: Long) -> Unit = {},
    val openProduct: (productId: Long) -> Unit = {},
    val openServerSettings: () -> Unit = {},
    /** «Atualizar preços» for these offers (empty: every one due). */
    val openPhoneRead: (offerIds: List<Long>) -> Unit = {},
    /** A link shared to the app, waiting to be offered to the add sheet; consumed once. */
    val pendingAdd: () -> String? = { null },
    val onPendingAddHandled: () -> Unit = {},
)
