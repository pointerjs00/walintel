package pt.walintel.core.wishlist

import kotlinx.serialization.Serializable

const val API_VERSION = 3

@Serializable enum class ProductStatus { WANT, BOUGHT, GAVE_UP }
@Serializable enum class OfferState { CONFIRMED, PROPOSED, REJECTED }
@Serializable enum class OfferSource { ORIGIN, KUANTOKUSTA, ADAPTER, MANUAL }
@Serializable enum class ReadMode { HTTP, BROWSER, MANUAL, PHONE }
@Serializable enum class DiscoveryState { RUNNING, DONE, FAILED }
@Serializable enum class EventType { PRICE_DROP, BELOW_TARGET, BACK_IN_STOCK, STORE_FAILING, OFFER_PROPOSED }

@Serializable data class InfoDto(val version: String, val apiVersion: Int)

@Serializable
data class ListDto(val id: Long, val name: String, val icon: String, val color: Int, val position: Int)

@Serializable
data class ProductDto(
    val id: Long,
    val listId: Long,
    val name: String,
    val brand: String?,
    val ean: String?,
    val mpn: String?,
    val imageUrl: String?,
    val notes: String?,
    val priority: Int,
    val targetPriceCents: Long?,
    val status: ProductStatus,
    val statusChangedAt: Long,
    val createdAt: Long,
    val discovery: DiscoveryState,
)

@Serializable
data class OfferDto(
    val id: Long,
    val productId: Long,
    val url: String,
    val store: String,
    val priceCents: Long?,
    val previousPriceCents: Long?,
    val shippingCents: Long?,
    val currency: String,
    val available: Boolean?,
    val variant: String?,
    val state: OfferState,
    val source: OfferSource,
    val mode: ReadMode,
    val lastReadAt: Long?,
    val lastSuccessAt: Long?,
    val lastError: String?,
    /** When the price last changed (not when it was last read): what a ↓ is measured from. */
    val priceChangedAt: Long? = null,
)

@Serializable
data class WishlistDto(val lists: List<ListDto>, val products: List<ProductDto>, val offers: List<OfferDto>)

/** [day] is an ISO date (yyyy-MM-dd). */
@Serializable data class PricePointDto(val day: String, val lowestCents: Long)

@Serializable data class HistoryDto(val points: List<PricePointDto>, val min90Cents: Long?)

@Serializable
data class EventDto(
    val id: Long,
    val at: Long,
    val type: EventType,
    val productId: Long?,
    val offerId: Long?,
    val store: String?,
    val priceCents: Long?,
)

@Serializable
data class StoreHealthDto(val store: String, val reads7d: Int, val ok7d: Int, val failingSince: Long?)

@Serializable
data class SearchResultDto(val title: String, val imageUrl: String?, val priceCents: Long?, val url: String)

@Serializable data class NewListRequest(val name: String, val icon: String, val color: Int)

@Serializable
data class UpdateListRequest(
    val name: String? = null,
    val icon: String? = null,
    val color: Int? = null,
    val position: Int? = null,
)

@Serializable data class AddProductRequest(val listId: Long, val url: String)

@Serializable
data class UpdateProductRequest(
    val name: String? = null,
    val listId: Long? = null,
    val notes: String? = null,
    val priority: Int? = null,
    val targetPriceCents: Long? = null,
    val clearTarget: Boolean = false,
    val status: ProductStatus? = null,
)

@Serializable data class AddOfferRequest(val url: String)

@Serializable data class ManualPriceRequest(val priceCents: Long)

/** A price read on the phone from the store page the user sees; [finalUrl] is where the page ended up. */
@Serializable
data class PhoneReadRequest(
    val finalUrl: String,
    val priceCents: Long,
    val currency: String? = null,
    val available: Boolean? = null,
    val name: String? = null,
    val brand: String? = null,
    val gtin: String? = null,
    val mpn: String? = null,
)
